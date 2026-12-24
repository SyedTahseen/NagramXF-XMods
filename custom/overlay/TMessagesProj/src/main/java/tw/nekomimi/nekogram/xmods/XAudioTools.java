package tw.nekomimi.nekogram.xmods;

import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;

import org.telegram.messenger.FileLog;
import org.telegram.messenger.MediaController;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.atomic.AtomicBoolean;

final class XAudioTools {

    private static final int RATE = 48000;
    private static final int FRAME_BYTES = 1920;
    private static final long STALL_MS = 10_000;

    private interface Sink {
        void sample(short value, long timeUs);
    }

    private XAudioTools() {}

    /** Loudness per bin in 0..1, or null if the file cannot be decoded. */
    static float[] peaks(String path, long durationUs, int bins, AtomicBoolean canceled) {
        final double[] sum = new double[bins];
        final int[] count = new int[bins];
        if (durationUs <= 0 || !decode(path, 0, durationUs, canceled, (value, timeUs) -> {
            int bin = (int) Math.min(bins - 1, Math.max(0, timeUs * bins / durationUs));
            sum[bin] += (double) value * value;
            count[bin]++;
        })) {
            return null;
        }
        float[] result = new float[bins];
        float max = 1f;
        for (int i = 0; i < bins; i++) {
            result[i] = count[i] == 0 ? 0 : (float) Math.sqrt(sum[i] / count[i]);
            max = Math.max(max, result[i]);
        }
        for (int i = 0; i < bins; i++) {
            result[i] /= max;
        }
        return result;
    }

    /**
     * Encodes [startUs, endUs) as an Ogg Opus voice file. Runs on MediaController's record queue
     * because the native encoder is shared with the microphone recorder.
     *
     * @return duration in seconds, or -1 on failure
     */
    static double toOpus(MediaController mc, String path, File output, long startUs, long endUs) {
        if (mc.xStartRecord(output.getAbsolutePath(), RATE) == 0) {
            return -1;
        }
        final ByteBuffer frame = ByteBuffer.allocateDirect(FRAME_BYTES).order(ByteOrder.LITTLE_ENDIAN);
        final long[] written = {0};
        boolean ok = false;
        try {
            ok = decode(path, startUs, endUs, new AtomicBoolean(), (value, timeUs) -> {
                frame.putShort(value);
                written[0]++;
                if (!frame.hasRemaining()) {
                    mc.xWriteFrame(frame, FRAME_BYTES);
                    frame.clear();
                }
            });
            if (ok && frame.position() > 0) {
                while (frame.hasRemaining()) {
                    frame.put((byte) 0);
                }
                mc.xWriteFrame(frame, FRAME_BYTES);
            }
        } finally {
            mc.xStopRecord();
        }
        return ok && written[0] > 0 ? written[0] / (double) RATE : -1;
    }

    /** Decodes the first audio track as 48 kHz mono. */
    private static boolean decode(String path, long startUs, long endUs, AtomicBoolean canceled, Sink sink) {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec decoder = null;
        try {
            extractor.setDataSource(path);
            MediaFormat format = null;
            for (int i = 0; i < extractor.getTrackCount() && format == null; i++) {
                MediaFormat candidate = extractor.getTrackFormat(i);
                String mime = candidate.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    format = candidate;
                    extractor.selectTrack(i);
                }
            }
            if (format == null) {
                return false;
            }
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
            decoder.configure(format, null, null, 0);
            decoder.start();

            int rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            int channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            boolean floatPcm = false;
            // Linear resampler state, carried across buffers so that no samples drift.
            double position = 0;
            float previous = 0;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputDone = false;
            long lastProgress = System.currentTimeMillis();
            while (!canceled.get()) {
                if (!inputDone) {
                    int index = decoder.dequeueInputBuffer(10_000);
                    if (index >= 0) {
                        int size = extractor.readSampleData(decoder.getInputBuffer(index), 0);
                        long time = extractor.getSampleTime();
                        if (size < 0 || time >= endUs) {
                            decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            decoder.queueInputBuffer(index, 0, size, time, 0);
                            extractor.advance();
                        }
                        lastProgress = System.currentTimeMillis();
                    }
                }
                int index = decoder.dequeueOutputBuffer(info, 10_000);
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat actual = decoder.getOutputFormat();
                    rate = actual.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    channels = actual.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    floatPcm = actual.containsKey("pcm-encoding")
                            && actual.getInteger("pcm-encoding") == AudioFormat.ENCODING_PCM_FLOAT;
                } else if (index >= 0) {
                    ByteBuffer data = decoder.getOutputBuffer(index);
                    data.position(info.offset);
                    data.limit(info.offset + info.size);
                    data.order(ByteOrder.nativeOrder());
                    int frames = info.size / ((floatPcm ? 4 : 2) * channels);
                    double step = rate / (double) RATE;
                    for (int i = 0; i < frames; i++) {
                        float mono = 0;
                        for (int c = 0; c < channels; c++) {
                            mono += floatPcm ? data.getFloat() * 32767f : data.getShort();
                        }
                        mono /= channels;
                        long time = info.presentationTimeUs + i * 1_000_000L / rate;
                        while (position < 1) {
                            if (time >= startUs && time < endUs) {
                                float value = previous + (mono - previous) * (float) position;
                                sink.sample((short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, value)), time);
                            }
                            position += step;
                        }
                        position -= 1;
                        previous = mono;
                    }
                    decoder.releaseOutputBuffer(index, false);
                    lastProgress = System.currentTimeMillis();
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        return true;
                    }
                }
                if (System.currentTimeMillis() - lastProgress > STALL_MS) {
                    return false;
                }
            }
            return false;
        } catch (Exception e) {
            FileLog.e(e);
            return false;
        } finally {
            if (decoder != null) {
                try {
                    decoder.stop();
                } catch (Exception ignored) {
                }
                decoder.release();
            }
            extractor.release();
        }
    }
}
