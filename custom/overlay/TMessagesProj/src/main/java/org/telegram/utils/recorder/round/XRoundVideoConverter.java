package org.telegram.utils.recorder.round;

import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.Matrix;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Size;
import android.view.Surface;

import org.telegram.messenger.MediaController;
import org.telegram.utils.settings.SharedSettings;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;

import tw.nekomimi.nekogram.xmods.XMediaTransformer;

public final class XRoundVideoConverter {

    public static final int OUTPUT_SIZE = 480;
    public static final int FRAME_RATE = 30;

    private static final long FRAME_INTERVAL_US = 1_000_000L / FRAME_RATE;
    private static final long CODEC_TIMEOUT_US = 10_000;
    private static final long STALL_TIMEOUT_MS = 10_000;
    private static final int AUDIO_SAMPLE_RATE = 48_000;
    private static final int AUDIO_BIT_RATE = 64_000;
    private static final int EGL_RECORDABLE = 0x3142;

    private static final class Sample {
        final byte[] data;
        final long timeUs;
        final int flags;

        Sample(byte[] data, long timeUs, int flags) {
            this.data = data;
            this.timeUs = timeUs;
            this.flags = flags;
        }
    }

    private static final class Audio {
        MediaFormat format;
        final ArrayList<Sample> samples = new ArrayList<>();
    }

    private final Object frameLock = new Object();
    private boolean frameAvailable;

    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLContext context = EGL14.EGL_NO_CONTEXT;
    private EGLSurface eglSurface = EGL14.EGL_NO_SURFACE;

    private XRoundVideoConverter() {}

    public static void convert(String source, File output, long startMs, long endMs, MediaController.CropState crop) throws IOException {
        long startUs = startMs * 1000L;
        long endUs = endMs * 1000L;
        Audio audio = encodeAudio(source, startUs, endUs);
        boolean done = false;
        try {
            new XRoundVideoConverter().encodeVideo(source, output, startUs, endUs, crop, audio);
            done = true;
        } catch (IllegalStateException | IllegalArgumentException e) {
            throw new IOException("Round video conversion failed", e);
        } finally {
            if (!done) {
                output.delete();
            }
        }
    }

    private void encodeVideo(String source, File output, long startUs, long endUs, MediaController.CropState crop, Audio audio) throws IOException {
        int rotation = readRotation(source);
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec decoder = null;
        MediaCodec encoder = null;
        MediaMuxer muxer = null;
        Surface encoderSurface = null;
        Surface decoderSurface = null;
        SurfaceTexture surfaceTexture = null;
        HandlerThread frameThread = null;
        RoundVideoOverlayRenderer renderer = null;
        int textureId = 0;
        boolean muxerStarted = false;
        try {
            extractor.setDataSource(source);
            int track = findTrack(extractor, "video/");
            if (track < 0) {
                throw new IOException("No video track");
            }
            extractor.selectTrack(track);
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            MediaFormat inputFormat = extractor.getTrackFormat(track);
            int width = inputFormat.getInteger(MediaFormat.KEY_WIDTH);
            int height = inputFormat.getInteger(MediaFormat.KEY_HEIGHT);
            inputFormat.setInteger("rotation-degrees", 0);

            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
            encoder.configure(RoundVideoCodecRecorder.createVideoEncoderFormat(OUTPUT_SIZE, SharedSettings.roundVideoVideoBitrate.get(), FRAME_RATE),
                    null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            encoderSurface = encoder.createInputSurface();
            encoder.start();

            initEgl(encoderSurface);
            int[] textures = new int[1];
            GLES20.glGenTextures(1, textures, 0);
            textureId = textures[0];
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            renderer = new RoundVideoOverlayRenderer(OUTPUT_SIZE, new Size(OUTPUT_SIZE, OUTPUT_SIZE), OUTPUT_SIZE, true);

            frameThread = new HandlerThread("XRoundVideoFrames");
            frameThread.start();
            surfaceTexture = new SurfaceTexture(textureId);
            surfaceTexture.setOnFrameAvailableListener(t -> {
                synchronized (frameLock) {
                    frameAvailable = true;
                    frameLock.notifyAll();
                }
            }, new Handler(frameThread.getLooper()));
            decoderSurface = new Surface(surfaceTexture);

            decoder = MediaCodec.createDecoderByType(inputFormat.getString(MediaFormat.KEY_MIME));
            decoder.configure(inputFormat, decoderSurface, null, 0);
            decoder.start();

            muxer = new MediaMuxer(output.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);

            float[] cropMatrix = buildCropMatrix(width, height, rotation, crop);
            float[] surfaceMatrix = new float[16];
            float[] matrix = new float[16];
            MediaCodec.BufferInfo decoderInfo = new MediaCodec.BufferInfo();
            MediaCodec.BufferInfo encoderInfo = new MediaCodec.BufferInfo();
            boolean inputDone = false;
            boolean decoderDone = false;
            boolean encoderDone = false;
            int videoTrack = -1;
            int audioTrack = -1;
            int audioIndex = 0;
            int frames = 0;
            long nextFrameUs = startUs;
            long lastProgress = SystemClock.elapsedRealtime();

            while (!encoderDone) {
                boolean progress = false;
                if (!inputDone) {
                    int index = decoder.dequeueInputBuffer(CODEC_TIMEOUT_US);
                    if (index >= 0) {
                        ByteBuffer input = decoder.getInputBuffer(index);
                        int size = extractor.readSampleData(input, 0);
                        if (size < 0) {
                            decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            decoder.queueInputBuffer(index, 0, size, extractor.getSampleTime(), 0);
                            extractor.advance();
                        }
                        progress = true;
                    }
                }
                if (!decoderDone) {
                    int index = decoder.dequeueOutputBuffer(decoderInfo, CODEC_TIMEOUT_US);
                    if (index >= 0) {
                        long time = decoderInfo.presentationTimeUs;
                        boolean end = (decoderInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0 || time >= endUs;
                        boolean draw = decoderInfo.size > 0 && time >= startUs && time < endUs && time >= nextFrameUs - 2000;
                        decoder.releaseOutputBuffer(index, draw);
                        if (draw) {
                            awaitFrame();
                            surfaceTexture.updateTexImage();
                            surfaceTexture.getTransformMatrix(surfaceMatrix);
                            Matrix.multiplyMM(matrix, 0, surfaceMatrix, 0, cropMatrix, 0);
                            long outputNs = (time - startUs) * 1000L;
                            renderer.render(textureId, matrix, outputNs + 1_000_000_000L, OUTPUT_SIZE, OUTPUT_SIZE);
                            EGLExt.eglPresentationTimeANDROID(display, eglSurface, outputNs);
                            if (!EGL14.eglSwapBuffers(display, eglSurface)) {
                                throw new IOException("eglSwapBuffers failed");
                            }
                            frames++;
                            nextFrameUs = Math.max(nextFrameUs + FRAME_INTERVAL_US, time + FRAME_INTERVAL_US / 2);
                        }
                        if (end) {
                            if (frames == 0) {
                                throw new IOException("No frames in range");
                            }
                            decoderDone = true;
                            encoder.signalEndOfInputStream();
                        }
                        progress = true;
                    }
                }
                int index = encoder.dequeueOutputBuffer(encoderInfo, CODEC_TIMEOUT_US);
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    videoTrack = muxer.addTrack(encoder.getOutputFormat());
                    if (audio != null) {
                        audioTrack = muxer.addTrack(audio.format);
                    }
                    muxer.start();
                    muxerStarted = true;
                    progress = true;
                } else if (index >= 0) {
                    if (encoderInfo.size > 0 && (encoderInfo.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        if (!muxerStarted) {
                            throw new IOException("Encoder sent data before its format");
                        }
                        audioIndex = writeAudio(muxer, audioTrack, audio, audioIndex, encoderInfo.presentationTimeUs);
                        ByteBuffer data = encoder.getOutputBuffer(index);
                        data.position(encoderInfo.offset);
                        data.limit(encoderInfo.offset + encoderInfo.size);
                        muxer.writeSampleData(videoTrack, data, encoderInfo);
                    }
                    encoderDone = (encoderInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    encoder.releaseOutputBuffer(index, false);
                    progress = true;
                }
                if (progress) {
                    lastProgress = SystemClock.elapsedRealtime();
                } else if (SystemClock.elapsedRealtime() - lastProgress > STALL_TIMEOUT_MS) {
                    throw new IOException("Codec stalled");
                }
            }
            writeAudio(muxer, audioTrack, audio, audioIndex, Long.MAX_VALUE);
            muxer.stop();
            muxerStarted = false;
        } finally {
            release(decoder);
            if (renderer != null) {
                renderer.release();
            }
            if (textureId != 0) {
                GLES20.glDeleteTextures(1, new int[]{textureId}, 0);
            }
            releaseEgl();
            if (decoderSurface != null) {
                decoderSurface.release();
            }
            if (surfaceTexture != null) {
                surfaceTexture.release();
            }
            if (frameThread != null) {
                frameThread.quitSafely();
            }
            release(encoder);
            if (encoderSurface != null) {
                encoderSurface.release();
            }
            if (muxer != null) {
                try {
                    if (muxerStarted) {
                        muxer.stop();
                    }
                } catch (IllegalStateException ignored) {
                }
                muxer.release();
            }
            extractor.release();
        }
    }

    private static float[] buildCropMatrix(int width, int height, int rotation, MediaController.CropState crop) {
        boolean swap = rotation == 90 || rotation == 270;
        float displayWidth = swap ? height : width;
        float displayHeight = swap ? width : height;
        float side = Math.min(displayWidth, displayHeight);
        float centerX = 0.5f;
        float centerY = 0.5f;
        boolean mirrored = false;
        if (crop != null) {
            float scale = Math.max(1f, crop.cropScale);
            side = Math.min(crop.cropPw * displayWidth, crop.cropPh * displayHeight) / scale;
            centerX = 0.5f - crop.cropPx;
            centerY = 0.5f - crop.cropPy;
            mirrored = crop.mirrored;
        }
        float sizeX = side / displayWidth;
        float sizeY = side / displayHeight;
        centerX = Math.max(sizeX / 2f, Math.min(1f - sizeX / 2f, centerX));
        centerY = Math.max(sizeY / 2f, Math.min(1f - sizeY / 2f, centerY));

        float[] origin = mapToFrame(0f, 0f, centerX, centerY, sizeX, sizeY, rotation, mirrored);
        float[] right = mapToFrame(1f, 0f, centerX, centerY, sizeX, sizeY, rotation, mirrored);
        float[] top = mapToFrame(0f, 1f, centerX, centerY, sizeX, sizeY, rotation, mirrored);

        float[] matrix = new float[16];
        matrix[0] = right[0] - origin[0];
        matrix[1] = right[1] - origin[1];
        matrix[4] = top[0] - origin[0];
        matrix[5] = top[1] - origin[1];
        matrix[10] = 1f;
        matrix[12] = origin[0];
        matrix[13] = origin[1];
        matrix[15] = 1f;
        return matrix;
    }

    private static float[] mapToFrame(float a, float b, float centerX, float centerY, float sizeX, float sizeY, int rotation, boolean mirrored) {
        float x = centerX - 0.5f + (mirrored ? 0.5f - a : a - 0.5f) * sizeX;
        float y = 0.5f - centerY + (b - 0.5f) * sizeY;
        float frameX = x;
        float frameY = y;
        if (rotation == 90) {
            frameX = -y;
            frameY = x;
        } else if (rotation == 180) {
            frameX = -x;
            frameY = -y;
        } else if (rotation == 270) {
            frameX = y;
            frameY = -x;
        }
        return new float[]{frameX + 0.5f, frameY + 0.5f};
    }

    private static Audio encodeAudio(String source, long startUs, long endUs) throws IOException {
        byte[] pcm = decodeAudio(source, startUs, endUs);
        if (pcm == null || pcm.length == 0) {
            return null;
        }
        Audio audio = new Audio();
        MediaCodec encoder = null;
        try {
            MediaFormat format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, AUDIO_SAMPLE_RATE, 1);
            format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            format.setInteger(MediaFormat.KEY_BIT_RATE, AUDIO_BIT_RATE);
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            encoder.start();

            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            int offset = 0;
            boolean inputDone = false;
            long lastProgress = SystemClock.elapsedRealtime();
            while (true) {
                boolean progress = false;
                if (!inputDone) {
                    int index = encoder.dequeueInputBuffer(CODEC_TIMEOUT_US);
                    if (index >= 0) {
                        ByteBuffer input = encoder.getInputBuffer(index);
                        input.clear();
                        int size = Math.min(input.remaining(), pcm.length - offset) & ~1;
                        long time = offset / 2L * 1_000_000L / AUDIO_SAMPLE_RATE;
                        input.put(pcm, offset, size);
                        offset += size;
                        inputDone = size == 0;
                        encoder.queueInputBuffer(index, 0, size, time, inputDone ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
                        progress = true;
                    }
                }
                int index = encoder.dequeueOutputBuffer(info, CODEC_TIMEOUT_US);
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    audio.format = encoder.getOutputFormat();
                    progress = true;
                } else if (index >= 0) {
                    if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        ByteBuffer data = encoder.getOutputBuffer(index);
                        data.position(info.offset);
                        data.limit(info.offset + info.size);
                        byte[] bytes = new byte[info.size];
                        data.get(bytes);
                        audio.samples.add(new Sample(bytes, info.presentationTimeUs, info.flags & ~MediaCodec.BUFFER_FLAG_END_OF_STREAM));
                    }
                    boolean end = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    encoder.releaseOutputBuffer(index, false);
                    progress = true;
                    if (end) {
                        break;
                    }
                }
                if (progress) {
                    lastProgress = SystemClock.elapsedRealtime();
                } else if (SystemClock.elapsedRealtime() - lastProgress > STALL_TIMEOUT_MS) {
                    throw new IOException("Audio encoder stalled");
                }
            }
        } catch (IllegalStateException | IllegalArgumentException e) {
            throw new IOException("Audio encoding failed", e);
        } finally {
            release(encoder);
        }
        return audio.format != null ? audio : null;
    }

    private static byte[] decodeAudio(String source, long startUs, long endUs) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec decoder = null;
        try {
            extractor.setDataSource(source);
            int track = findTrack(extractor, "audio/");
            if (track < 0) {
                return null;
            }
            extractor.selectTrack(track);
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            MediaFormat format = extractor.getTrackFormat(track);
            decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
            decoder.configure(format, null, null, 0);
            decoder.start();

            int sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            int channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputDone = false;
            long lastProgress = SystemClock.elapsedRealtime();
            while (true) {
                boolean progress = false;
                if (!inputDone) {
                    int index = decoder.dequeueInputBuffer(CODEC_TIMEOUT_US);
                    if (index >= 0) {
                        ByteBuffer input = decoder.getInputBuffer(index);
                        int size = extractor.readSampleData(input, 0);
                        long time = extractor.getSampleTime();
                        if (size < 0 || time >= endUs) {
                            decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            decoder.queueInputBuffer(index, 0, size, time, 0);
                            extractor.advance();
                        }
                        progress = true;
                    }
                }
                int index = decoder.dequeueOutputBuffer(info, CODEC_TIMEOUT_US);
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat actual = decoder.getOutputFormat();
                    sampleRate = actual.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    channels = actual.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    progress = true;
                } else if (index >= 0) {
                    if (info.size > 0 && info.presentationTimeUs >= startUs && info.presentationTimeUs < endUs) {
                        ByteBuffer data = decoder.getOutputBuffer(index);
                        data.position(info.offset);
                        data.limit(info.offset + info.size);
                        short[] mono = XMediaTransformer.decodeToMono48k(data.slice().order(ByteOrder.nativeOrder()), info.size, sampleRate, channels);
                        for (short value : mono) {
                            out.write(value & 0xff);
                            out.write((value >> 8) & 0xff);
                        }
                    }
                    boolean end = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    decoder.releaseOutputBuffer(index, false);
                    progress = true;
                    if (end) {
                        break;
                    }
                }
                if (progress) {
                    lastProgress = SystemClock.elapsedRealtime();
                } else if (SystemClock.elapsedRealtime() - lastProgress > STALL_TIMEOUT_MS) {
                    throw new IOException("Audio decoder stalled");
                }
            }
            return out.toByteArray();
        } catch (IllegalStateException | IllegalArgumentException e) {
            throw new IOException("Audio decoding failed", e);
        } finally {
            release(decoder);
            extractor.release();
        }
    }

    private static int writeAudio(MediaMuxer muxer, int track, Audio audio, int from, long untilUs) {
        if (audio == null || track < 0) {
            return from;
        }
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        int i = from;
        while (i < audio.samples.size() && audio.samples.get(i).timeUs <= untilUs) {
            Sample sample = audio.samples.get(i++);
            info.set(0, sample.data.length, sample.timeUs, sample.flags);
            muxer.writeSampleData(track, ByteBuffer.wrap(sample.data), info);
        }
        return i;
    }

    private static int findTrack(MediaExtractor extractor, String prefix) {
        for (int i = 0; i < extractor.getTrackCount(); i++) {
            String mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith(prefix)) {
                return i;
            }
        }
        return -1;
    }

    private static int readRotation(String source) throws IOException {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(source);
            String value = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            return value == null ? 0 : (Integer.parseInt(value) % 360 + 360) % 360;
        } catch (IllegalArgumentException e) {
            throw new IOException("Unable to read video rotation", e);
        } finally {
            try {
                retriever.release();
            } catch (Exception ignored) {
            }
        }
    }

    private void awaitFrame() throws IOException {
        synchronized (frameLock) {
            long deadline = SystemClock.elapsedRealtime() + STALL_TIMEOUT_MS;
            while (!frameAvailable) {
                long remaining = deadline - SystemClock.elapsedRealtime();
                if (remaining <= 0) {
                    throw new IOException("Decoded frame did not arrive");
                }
                try {
                    frameLock.wait(remaining);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted", e);
                }
            }
            frameAvailable = false;
        }
    }

    private void initEgl(Surface surface) throws IOException {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] version = new int[2];
        if (display == EGL14.EGL_NO_DISPLAY || !EGL14.eglInitialize(display, version, 0, version, 1)) {
            throw new IOException("Unable to initialize EGL");
        }
        int[] attributes = {
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL_RECORDABLE, 1,
                EGL14.EGL_NONE
        };
        EGLConfig[] configs = new EGLConfig[1];
        int[] count = new int[1];
        if (!EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0) || count[0] == 0) {
            throw new IOException("Unable to choose EGL config");
        }
        context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
                new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
        eglSurface = EGL14.eglCreateWindowSurface(display, configs[0], surface, new int[]{EGL14.EGL_NONE}, 0);
        if (context == EGL14.EGL_NO_CONTEXT || eglSurface == EGL14.EGL_NO_SURFACE
                || !EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)) {
            throw new IOException("Unable to create EGL surface");
        }
    }

    private void releaseEgl() {
        if (display == EGL14.EGL_NO_DISPLAY) {
            return;
        }
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
        if (eglSurface != EGL14.EGL_NO_SURFACE) {
            EGL14.eglDestroySurface(display, eglSurface);
        }
        if (context != EGL14.EGL_NO_CONTEXT) {
            EGL14.eglDestroyContext(display, context);
        }
        EGL14.eglReleaseThread();
        display = EGL14.EGL_NO_DISPLAY;
    }

    private static void release(MediaCodec codec) {
        if (codec == null) {
            return;
        }
        try {
            codec.stop();
        } catch (IllegalStateException ignored) {
        }
        codec.release();
    }
}
