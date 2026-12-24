package tw.nekomimi.nekogram.xmods;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.io.File;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/** Full screen editor with live preview for one video note or voice message. */
final class XMediaEditor {

    static final class Result {
        long startMs;
        long endMs;
        boolean once;
        boolean muted;
        /** Square region in the displayed (rotated and mirrored) frame; null for audio. */
        MediaController.CropState crop;
    }

    interface Callback {
        void send(Result result);
    }

    static final class Source {
        String path;
        boolean video;
        /** Displayed size, after the file's rotation metadata. */
        int width;
        int height;
        long durationMs;
        long startMs = -1;
        long endMs = -1;
        boolean muted;
        MediaController.CropState crop;
    }

    private final Source source;
    private final Callback callback;
    private final boolean canOnce;
    private final Activity activity;
    private final Result result = new Result();
    private final AtomicBoolean closed = new AtomicBoolean();

    private Dialog dialog;
    private TextureView texture;
    private Surface surface;
    private MediaPlayer player;
    private boolean prepared;
    private boolean playing = true;
    private XRangeBar range;
    private TextView time;
    private TextView play;
    private int viewport;

    // Crop, expressed in the displayed frame.
    private float centerX = 0.5f;
    private float centerY = 0.5f;
    private float zoom = 1f;
    private int turn;
    private boolean mirrored;
    private float lastX;
    private float lastY;

    XMediaEditor(Activity activity, Source source, boolean canOnce, Callback callback) {
        this.activity = activity;
        this.source = source;
        this.canOnce = canOnce;
        this.callback = callback;
        result.muted = source.muted;
        MediaController.CropState crop = source.crop;
        if (crop != null && source.video) {
            turn = ((crop.transformRotation % 360) + 360) % 360;
            mirrored = crop.mirrored;
            centerX = 0.5f - crop.cropPx;
            centerY = 0.5f - crop.cropPy;
            float side = Math.min(crop.cropPw * turnedWidth(), crop.cropPh * turnedHeight()) / Math.max(1f, crop.cropScale);
            if (side > 0) {
                zoom = Math.max(1f, Math.min(4f, Math.min(source.width, source.height) / side));
            }
        }
        clamp();
    }

    private float turnedWidth() {
        return turn % 180 == 0 ? source.width : source.height;
    }

    private float turnedHeight() {
        return turn % 180 == 0 ? source.height : source.width;
    }

    private float side() {
        return Math.min(source.width, source.height) / zoom;
    }

    private void clamp() {
        if (!source.video) {
            return;
        }
        float halfX = side() / 2f / turnedWidth();
        float halfY = side() / 2f / turnedHeight();
        centerX = Math.max(halfX, Math.min(1f - halfX, centerX));
        centerY = Math.max(halfY, Math.min(1f - halfY, centerY));
    }

    void show() {
        dialog = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar);
        int accent = Theme.getColor(Theme.key_featuredStickers_addButton);
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xff000000);
        root.setFitsSystemWindows(true);
        root.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView close = button("✕", v -> dialog.dismiss());
        root.addView(close, LayoutHelper.createLinear(48, 44, Gravity.LEFT, 8, 4, 0, 0));

        FrameLayout stage = new FrameLayout(activity);
        root.addView(stage, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f));
        if (source.video) {
            viewport = Math.min(AndroidUtilities.displaySize.x - dp(24), (int) (AndroidUtilities.displaySize.y * 0.55f));
            FrameLayout preview = new FrameLayout(activity);
            texture = new TextureView(activity);
            texture.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                @Override
                public void onSurfaceTextureAvailable(@NonNull SurfaceTexture st, int w, int h) {
                    surface = new Surface(st);
                    viewport = w;
                    applyTransform();
                    preparePlayer();
                }

                @Override
                public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture st, int w, int h) {
                    viewport = w;
                    applyTransform();
                }

                @Override
                public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture st) {
                    releasePlayer();
                    return true;
                }

                @Override
                public void onSurfaceTextureUpdated(@NonNull SurfaceTexture st) {
                }
            });
            preview.addView(texture, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
            preview.addView(circleOverlay(), LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
            stage.addView(preview, new FrameLayout.LayoutParams(viewport, viewport, Gravity.CENTER));
        } else {
            TextView name = label(new File(source.path).getName(), 18);
            stage.addView(name, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER, 24, 0, 24, 0));
        }

        long max = source.durationMs;
        range = new XRangeBar(activity, max, Math.max(0, source.startMs), source.endMs > 0 ? source.endMs : max, accent, (start, end, seek) -> {
            seek(seek);
            updateTime();
        });
        time = label("", 14);
        root.addView(time, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 16, 8, 16, 4));
        root.addView(range, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 60, 4, 0, 4, 8));

        LinearLayout tools = new LinearLayout(activity);
        tools.setGravity(Gravity.CENTER);
        if (source.video) {
            addTool(tools, button(getString(R.string.XModsMTRotate), v -> {
                turn = (turn + 90) % 360;
                float x = centerX;
                centerX = 1f - centerY;
                centerY = x;
                clamp();
                applyTransform();
            }));
            addTool(tools, button(getString(R.string.XModsMTFlip), v -> {
                // Mirroring is applied before rotation, so negate the turn to flip the screen horizontally.
                mirrored = !mirrored;
                turn = (360 - turn) % 360;
                centerX = 1f - centerX;
                applyTransform();
            }));
            TextView mute = button(getString(R.string.XModsMTMute), v -> {
                result.muted = !result.muted;
                mark((TextView) v, result.muted);
                applyVolume();
            });
            mark(mute, result.muted);
            addTool(tools, mute);
        }
        if (canOnce) {
            TextView once = button(getString(R.string.XModsMTOnce), v -> {
                result.once = !result.once;
                mark((TextView) v, result.once);
            });
            mark(once, false);
            addTool(tools, once);
        }
        root.addView(tools, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44));

        LinearLayout bottom = new LinearLayout(activity);
        play = button("❚❚", v -> togglePlay());
        bottom.addView(play, LayoutHelper.createLinear(72, 48));
        TextView send = button(getString(R.string.Send), v -> confirm());
        send.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(24), accent, accent));
        bottom.addView(send, LayoutHelper.createLinear(0, 48, 1f));
        root.addView(bottom, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16, 8, 16, 16));

        dialog.setContentView(root);
        dialog.setOnDismissListener(d -> {
            closed.set(true);
            AndroidUtilities.cancelRunOnUIThread(tick);
            releasePlayer();
        });
        dialog.show();
        updateTime();
        tick.run();

        if (!source.video) {
            preparePlayer();
            XRangeBar bar = range;
            new Thread(() -> {
                float[] peaks = XAudioTools.peaks(source.path, source.durationMs * 1000L, 90, closed);
                AndroidUtilities.runOnUIThread(() -> bar.setPeaks(peaks));
            }).start();
        }
    }

    private void confirm() {
        result.startMs = range.start;
        result.endMs = range.end;
        if (source.video) {
            MediaController.CropState crop = new MediaController.CropState();
            crop.cropPw = side() / turnedWidth();
            crop.cropPh = side() / turnedHeight();
            crop.cropPx = 0.5f - centerX;
            crop.cropPy = 0.5f - centerY;
            crop.cropScale = 1f;
            crop.transformRotation = turn;
            crop.mirrored = mirrored;
            result.crop = crop;
        }
        dialog.dismiss();
        callback.send(result);
    }

    private void applyTransform() {
        if (texture == null || viewport <= 0) {
            return;
        }
        Matrix m = cropMatrix(viewport, viewport, turnedWidth(), turnedHeight(), side(),
                centerX, centerY, turn, mirrored, viewport);
        texture.setTransform(m);
        texture.invalidate();
    }

    /** Maps content of the given size onto a square of size out that shows the selected region. */
    static Matrix cropMatrix(float contentWidth, float contentHeight, float turnedWidth, float turnedHeight,
                             float side, float centerX, float centerY, int turn, boolean mirrored, float out) {
        Matrix m = new Matrix();
        m.postScale(1f / contentWidth, 1f / contentHeight);
        if (mirrored) {
            m.postScale(-1f, 1f, 0.5f, 0.5f);
        }
        m.postRotate(turn, 0.5f, 0.5f);
        m.postScale(turnedWidth, turnedHeight);
        m.postTranslate(side / 2f - centerX * turnedWidth, side / 2f - centerY * turnedHeight);
        m.postScale(out / side, out / side);
        return m;
    }

    @SuppressLint("ClickableViewAccessibility")
    private View circleOverlay() {
        final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
        shade.setColor(0xb0000000);
        final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(dp(2));
        ring.setColor(0xffffffff);
        final ScaleGestureDetector scale = new ScaleGestureDetector(activity, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(@NonNull ScaleGestureDetector detector) {
                zoom = Math.max(1f, Math.min(4f, zoom * detector.getScaleFactor()));
                clamp();
                applyTransform();
                return true;
            }
        });
        View view = new View(activity) {
            private final Path path = new Path();

            @Override
            protected void onDraw(@NonNull Canvas canvas) {
                float half = getWidth() / 2f;
                path.reset();
                path.addRect(0, 0, getWidth(), getHeight(), Path.Direction.CW);
                path.addCircle(half, half, half, Path.Direction.CCW);
                canvas.drawPath(path, shade);
                canvas.drawCircle(half, half, half - dp(1), ring);
            }
        };
        view.setOnTouchListener((v, event) -> {
            scale.onTouchEvent(event);
            // Average over the pointers so lifting one finger does not make the image jump.
            int skip = event.getActionMasked() == MotionEvent.ACTION_POINTER_UP ? event.getActionIndex() : -1;
            float x = 0, y = 0;
            int count = 0;
            for (int i = 0; i < event.getPointerCount(); i++) {
                if (i != skip) {
                    x += event.getX(i);
                    y += event.getY(i);
                    count++;
                }
            }
            x /= count;
            y /= count;
            if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                centerX -= (x - lastX) / v.getWidth() * side() / turnedWidth();
                centerY -= (y - lastY) / v.getHeight() * side() / turnedHeight();
                clamp();
                applyTransform();
            }
            lastX = x;
            lastY = y;
            return true;
        });
        return view;
    }

    private void preparePlayer() {
        releasePlayer();
        try {
            player = new MediaPlayer();
            player.setDataSource(source.path);
            if (source.video) {
                player.setSurface(surface);
            }
            player.setOnPreparedListener(mp -> {
                prepared = true;
                applyVolume();
                seek(range.start);
                if (playing) {
                    mp.start();
                }
            });
            player.setOnCompletionListener(mp -> {
                seek(range.start);
                if (playing) {
                    mp.start();
                }
            });
            player.prepareAsync();
        } catch (Exception e) {
            FileLog.e(e);
            releasePlayer();
        }
    }

    private void releasePlayer() {
        prepared = false;
        if (player != null) {
            player.release();
            player = null;
        }
    }

    private void applyVolume() {
        if (prepared) {
            float volume = result.muted ? 0f : 1f;
            player.setVolume(volume, volume);
        }
    }

    private void seek(long ms) {
        if (!prepared) {
            return;
        }
        if (Build.VERSION.SDK_INT >= 26) {
            player.seekTo(ms, MediaPlayer.SEEK_CLOSEST);
        } else {
            player.seekTo((int) ms);
        }
    }

    private void togglePlay() {
        playing = !playing;
        play.setText(playing ? "❚❚" : "▶");
        if (prepared) {
            if (playing) {
                player.start();
            } else {
                player.pause();
            }
        }
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (closed.get()) {
                return;
            }
            if (prepared) {
                long position = player.getCurrentPosition();
                if (playing && position >= range.end) {
                    seek(range.start);
                }
                range.setPosition(position);
            }
            AndroidUtilities.runOnUIThread(this, 50);
        }
    };

    private void updateTime() {
        long length = range.end - range.start;
        String text = format(range.start) + " – " + format(range.end) + "  (" + format(length) + ")";
        if (source.video && length > XMediaTransformer.ROUND_CHUNK_MS) {
            int parts = XMediaTransformer.chunkCount(length);
            text += "\n" + org.telegram.messenger.LocaleController.formatString(R.string.XModsMTSplittingRound, parts);
        }
        time.setText(text);
    }

    private static String format(long ms) {
        return String.format(Locale.US, "%d:%02d.%d", ms / 60000, ms / 1000 % 60, ms / 100 % 10);
    }

    private TextView label(String text, int size) {
        TextView view = new TextView(activity);
        view.setText(text);
        view.setTextColor(0xffffffff);
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        view.setGravity(Gravity.CENTER);
        return view;
    }

    private TextView button(String text, View.OnClickListener listener) {
        TextView view = label(text, 15);
        view.setTypeface(AndroidUtilities.bold());
        view.setPadding(dp(12), 0, dp(12), 0);
        view.setBackground(Theme.createSelectorDrawable(0x30ffffff, 2));
        view.setOnClickListener(listener);
        return view;
    }

    private static void addTool(LinearLayout row, TextView view) {
        row.addView(view, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 40));
    }

    private static void mark(TextView view, boolean selected) {
        view.setTextColor(selected ? Theme.getColor(Theme.key_featuredStickers_addButton) : 0xffffffff);
    }
}
