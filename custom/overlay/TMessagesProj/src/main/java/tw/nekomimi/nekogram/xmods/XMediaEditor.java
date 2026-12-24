package tw.nekomimi.nekogram.xmods;

import android.graphics.Bitmap;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.widget.ImageView;
import org.telegram.ui.Stories.recorder.CaptionContainerView;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ScrollView;
import androidx.core.graphics.ColorUtils;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Components.VideoTimelinePlayView;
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
        int size;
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
        boolean once;
        /** Telegram allows view once only in private chats with people. */
        boolean allowOnce;
        /** First frame, shown until the player draws. */
        Bitmap frame;
        MediaController.CropState crop;
    }

    private final Source source;
    private final Callback callback;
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
    private VideoTimelinePlayView timeline;
    private View canvasView;
    private final RectF box = new RectF();
    private long startMs;
    private long endMs;
    private boolean scrubbing;
    private TextView time;
    private TextView play;

    // Crop, expressed in the displayed frame.
    private float centerX = 0.5f;
    private float centerY = 0.5f;
    private float zoom = 1f;
    private int turn;
    private boolean mirrored;
    private float lastX;
    private float lastY;

    XMediaEditor(Activity activity, Source source, Callback callback) {
        this.activity = activity;
        this.source = source;
        this.callback = callback;
        result.muted = source.muted;
        result.once = source.once;
        result.size = XModsConfig.getRoundSize();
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
        dialog = new Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
        startMs = Math.max(0, source.startMs);
        endMs = source.endMs > 0 ? source.endMs : source.durationMs;
        if (source.video) {
            // A single video note is limited to one minute
            endMs = Math.min(endMs, startMs + XMediaTransformer.ROUND_CHUNK_MS);
            playing = false;
        }

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xff000000);
        root.setClickable(true);

        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER);
        TextView title = label(getString(source.video ? R.string.XModsMTVideoTitle : R.string.XModsMTVoiceTitle), 14);
        title.setPadding(dp(18), dp(14), dp(18), dp(10));
        column.addView(title, row(-1, -2, 0, 0));

        if (source.video) {
            int width = Math.max(dp(64), AndroidUtilities.displaySize.x - dp(16));
            int height = Math.max(dp(64), AndroidUtilities.displaySize.y - AndroidUtilities.statusBarHeight
                    - AndroidUtilities.navigationBarHeight - dp(354));
            column.addView(videoStage(width, height), row(width, height, 0, 0));
            TextView hint = label(getString(R.string.XModsMTDragHint), 13);
            hint.setTextColor(0xa0ffffff);
            column.addView(hint, row(-1, -2, 10, 4));
            column.addView(pills(), row(-1, 34, 4, 4));
            TextView quality = label(resolutionText(), 14);
            quality.setPadding(dp(18), dp(8), dp(18), dp(8));
            quality.setOnClickListener(v -> chooseResolution(quality));
            column.addView(quality, row(-1, -2, 0, 0));
        } else {
            TextView name = label(new File(source.path).getName(), 18);
            column.addView(name, row(-1, -2, 24, 24));
        }

        time = label("", 13);
        time.setTextColor(0xdcffffff);
        column.addView(time, row(-1, -2, 4, 4));

        if (source.video) {
            column.addView(videoTimeline(), row(-1, 48, 0, 8));
        } else {
            range = new XRangeBar(activity, source.durationMs, startMs, endMs, accent(), (start, end, seek) -> {
                startMs = start;
                endMs = end;
                seek(seek);
                updateTime();
            });
            column.addView(range, row(-1, 60, 0, 8));
            play = button(getString(R.string.XModsMTPlayPart), v -> togglePlay());
            play.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(20), 0xff2c2c2e, 0xff48484a));
            playing = false;
            column.addView(play, row(-2, 36, 6, 8));
        }

        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        scroll.setPadding(0, AndroidUtilities.statusBarHeight, 0, 0);
        scroll.addView(column, new FrameLayout.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        // Same arrangement as Telegram's recorder: cancel on the left, view once next to the round send button
        TextView onceHint = label("", 13);
        onceHint.setPadding(dp(14), dp(6), dp(14), dp(6));
        onceHint.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(10), 0xff1c1c1e, 0xff1c1c1e));
        onceHint.setVisibility(View.INVISIBLE);
        LinearLayout.LayoutParams hintParams = row(-2, -2, 0, 0);
        hintParams.leftMargin = hintParams.rightMargin = dp(12);
        root.addView(onceHint, hintParams);

        LinearLayout buttons = new LinearLayout(activity);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        buttons.setPadding(dp(12), dp(8), dp(12), Math.max(dp(12), AndroidUtilities.navigationBarHeight + dp(8)));
        TextView cancel = button(getString(R.string.Cancel), v -> dialog.dismiss());
        cancel.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(22), 0xff2c2c2e, 0xff48484a));
        cancel.setPadding(dp(20), 0, dp(20), 0);
        buttons.addView(cancel, new LinearLayout.LayoutParams(-2, dp(44)));
        buttons.addView(new View(activity), new LinearLayout.LayoutParams(0, 1, 1f));
        if (source.allowOnce) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(44), dp(44));
            params.rightMargin = dp(10);
            buttons.addView(onceButton(onceHint), params);
        }
        ImageView send = new ImageView(activity);
        send.setScaleType(ImageView.ScaleType.CENTER);
        send.setImageResource(R.drawable.attach_send);
        int blue = Theme.getColor(Theme.key_featuredStickers_addButton) | 0xff000000;
        send.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(26), blue, ColorUtils.blendARGB(blue, 0xff000000, 0.15f)));
        send.setContentDescription(getString(R.string.Send));
        send.setOnClickListener(v -> confirm());
        buttons.addView(send, new LinearLayout.LayoutParams(dp(52), dp(52)));
        root.addView(buttons, new LinearLayout.LayoutParams(-1, -2));

        dialog.setContentView(root);
        dialog.setCanceledOnTouchOutside(false);
        dialog.setOnDismissListener(d -> {
            closed.set(true);
            AndroidUtilities.cancelRunOnUIThread(tick);
            releasePlayer();
            if (timeline != null) {
                timeline.destroy();
            }
        });
        Window window = dialog.getWindow();
        if (window != null) {
            // Same layer as the full screen photo viewer, so the editor opens above it
            window.setType(WindowManager.LayoutParams.LAST_APPLICATION_WINDOW);
            window.setBackgroundDrawable(new ColorDrawable(0));
            window.setLayout(-1, -1);
        }
        root.setAlpha(0f);
        dialog.show();
        root.animate().alpha(1f).setDuration(180).start();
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

    private static int accent() {
        int color = Theme.getColor(Theme.key_featuredStickers_addButton) | 0xff000000;
        return AndroidUtilities.computePerceivedBrightness(color) < 0.6f ? ColorUtils.blendARGB(color, 0xffffffff, 0.35f) : color;
    }

    /** Width and height: -1 match, -2 wrap, values under 100 are dp, larger values are pixels. */
    private static LinearLayout.LayoutParams row(int width, int height, int top, int bottom) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                width > 0 && width < 100 ? dp(width) : width, height > 0 && height < 100 ? dp(height) : height);
        params.topMargin = dp(top);
        params.bottomMargin = dp(bottom);
        params.gravity = Gravity.CENTER_HORIZONTAL;
        return params;
    }

    /** Telegram's own animated "1" toggle from the voice recorder. */
    private View onceButton(TextView hint) {
        final CaptionContainerView.PeriodDrawable icon = new CaptionContainerView.PeriodDrawable();
        icon.onceMorph = true;
        icon.updateColors(0xffffffff, Theme.getColor(Theme.key_featuredStickers_addButton) | 0xff000000, 0xffffffff);
        icon.setValue(1, result.once, false);
        View view = new View(activity) {
            @Override
            protected void onDraw(@NonNull Canvas canvas) {
                icon.setBounds(0, 0, getWidth(), getHeight());
                icon.draw(canvas);
            }

            @Override
            protected boolean verifyDrawable(@NonNull Drawable who) {
                return who == icon || super.verifyDrawable(who);
            }
        };
        icon.setCallback(view);
        view.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(22), 0xff2c2c2e, 0xff48484a));
        view.setContentDescription(getString(R.string.XModsMTOnce));
        view.setSelected(result.once);
        final Runnable hide = () -> hint.setVisibility(View.INVISIBLE);
        view.setOnClickListener(v -> {
            result.once = !result.once;
            v.setSelected(result.once);
            icon.setValue(1, result.once, true);
            v.invalidate();
            AndroidUtilities.cancelRunOnUIThread(hide);
            if (result.once) {
                hint.setText(AndroidUtilities.replaceTags(getString(source.video
                        ? R.string.VideoSetOnceHintEnabled : R.string.VoiceSetOnceHintEnabled)));
                hint.setVisibility(View.VISIBLE);
                AndroidUtilities.runOnUIThread(hide, 3000);
            } else {
                hide.run();
            }
        });
        return view;
    }

    private View videoStage(int width, int height) {
        FrameLayout stage = new FrameLayout(activity);
        final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
        View still = new View(activity) {
            @Override
            protected void onDraw(@NonNull Canvas canvas) {
                Bitmap frame = source.frame;
                if (frame == null) return;
                Matrix m = orientation(frame.getWidth(), frame.getHeight(), box.width(), box.height());
                m.postTranslate(box.left, box.top);
                canvas.drawBitmap(frame, m, bitmapPaint);
            }
        };
        stage.addView(still, new FrameLayout.LayoutParams(width, height));

        texture = new TextureView(activity);
        texture.setOpaque(false);
        texture.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(@NonNull SurfaceTexture st, int w, int h) {
                surface = new Surface(st);
                applyTransform();
                preparePlayer();
            }

            @Override
            public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture st, int w, int h) {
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
        stage.addView(texture);
        canvasView = still;
        View overlay = circleOverlay();
        stage.addView(overlay, new FrameLayout.LayoutParams(width, height));

        int playSide = (int) (Math.min(width, height) * 0.2f);
        play = button("▶", v -> togglePlay());
        play.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        play.setPadding(0, 0, 0, 0);
        play.setBackground(Theme.createSimpleSelectorRoundRectDrawable(playSide / 2, 0x6e000000, 0x90000000));
        stage.addView(play, new FrameLayout.LayoutParams(playSide, playSide, Gravity.CENTER));

        layoutVideo(width, height);
        return stage;
    }

    private void layoutVideo(int width, int height) {
        float scale = Math.min(width / turnedWidth(), height / turnedHeight());
        float w = turnedWidth() * scale;
        float h = turnedHeight() * scale;
        box.set((width - w) / 2f, (height - h) / 2f, (width + w) / 2f, (height + h) / 2f);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams((int) w, (int) h);
        params.leftMargin = (int) box.left;
        params.topMargin = (int) box.top;
        texture.setLayoutParams(params);
        applyTransform();
        if (canvasView != null) canvasView.invalidate();
    }

    private Matrix orientation(float contentWidth, float contentHeight, float width, float height) {
        Matrix m = new Matrix();
        m.postScale(1f / contentWidth, 1f / contentHeight);
        if (mirrored) {
            m.postScale(-1f, 1f, 0.5f, 0.5f);
        }
        m.postRotate(turn, 0.5f, 0.5f);
        m.postScale(width, height);
        return m;
    }

    private View pills() {
        LinearLayout tools = new LinearLayout(activity);
        tools.setGravity(Gravity.CENTER);
        TextView rotate = pill(getString(R.string.XModsMTRotate));
        TextView mirror = pill(getString(R.string.XModsMTFlip));
        TextView sound = pill("");
        Runnable update = () -> {
            mark(rotate, turn != 0);
            mark(mirror, mirrored);
            mark(sound, result.muted);
            sound.setText(getString(result.muted ? R.string.XModsMTMuted : R.string.XModsMTSoundOn));
        };
        rotate.setOnClickListener(v -> {
            turn = (turn + 270) % 360;
            float x = centerX;
            centerX = centerY;
            centerY = 1f - x;
            orientationChanged();
            update.run();
        });
        mirror.setOnClickListener(v -> {
            // Mirroring is applied before rotation, so negate the turn to flip the screen horizontally.
            mirrored = !mirrored;
            turn = (360 - turn) % 360;
            centerX = 1f - centerX;
            orientationChanged();
            update.run();
        });
        sound.setOnClickListener(v -> {
            result.muted = !result.muted;
            applyVolume();
            update.run();
        });
        update.run();
        for (TextView view : new TextView[]{rotate, mirror, sound}) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, dp(34));
            params.leftMargin = params.rightMargin = dp(4);
            tools.addView(view, params);
        }
        return tools;
    }

    private TextView pill(String text) {
        TextView view = label(text, 14);
        view.setPadding(dp(14), 0, dp(14), 0);
        return view;
    }

    private void orientationChanged() {
        clamp();
        View parent = (View) texture.getParent();
        layoutVideo(parent.getWidth(), parent.getHeight());
        ((ViewGroup) parent).getChildAt(2).invalidate();
    }

    private String resolutionText() {
        return getString(R.string.XModsMTResolution) + ": " + result.size + " × " + result.size + "  ▾";
    }

    private void chooseResolution(TextView quality) {
        CharSequence[] items = new CharSequence[XModsConfig.ROUND_SIZES.length];
        for (int i = 0; i < items.length; i++) {
            items[i] = XModsConfig.ROUND_SIZES[i] + " × " + XModsConfig.ROUND_SIZES[i];
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(activity);
        builder.setTitle(getString(R.string.XModsMTResolution));
        builder.setItems(items, (d, which) -> {
            result.size = XModsConfig.ROUND_SIZES[which];
            XModsConfig.mtRoundSize.setConfigInt(which);
            quality.setText(resolutionText());
        });
        AlertDialog alert = builder.create();
        if (alert.getWindow() != null) {
            alert.getWindow().setType(WindowManager.LayoutParams.LAST_APPLICATION_WINDOW);
        }
        alert.show();
    }

    private View videoTimeline() {
        timeline = new VideoTimelinePlayView(activity);
        float total = Math.max(1f, source.durationMs);
        timeline.setVideoPath(source.path, 0, startMs / total, endMs / total, 0);
        timeline.setMaxProgressDiff(Math.min(1f, XMediaTransformer.ROUND_CHUNK_MS / total));
        timeline.setMinProgressDiff(Math.min(1f, 1000f / total));
        timeline.setDelegate(new VideoTimelinePlayView.VideoTimelineViewDelegate() {
            @Override
            public void onLeftProgressChanged(float progress) {
                startMs = (long) (progress * source.durationMs);
                seek(startMs);
                updateTime();
            }

            @Override
            public void onRightProgressChanged(float progress) {
                endMs = (long) (progress * source.durationMs);
                seek(Math.max(startMs, endMs - 100));
                updateTime();
            }

            @Override
            public void onPlayProgressChanged(float progress) {
                seek((long) (progress * source.durationMs));
            }

            @Override
            public void didStartDragging(int type) {
                scrubbing = true;
                if (prepared && player.isPlaying()) player.pause();
            }

            @Override
            public void didStopDragging(int type) {
                scrubbing = false;
                if (prepared && playing) player.start();
            }
        });
        return timeline;
    }

    private void confirm() {
        result.startMs = startMs;
        result.endMs = endMs;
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
        if (texture == null || box.isEmpty()) {
            return;
        }
        texture.setTransform(orientation(box.width(), box.height(), box.width(), box.height()));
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
        shade.setColor(0x99000000);
        final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(dp(2));
        ring.setColor(0xffffffff);
        final ScaleGestureDetector scale = new ScaleGestureDetector(activity, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(@NonNull ScaleGestureDetector detector) {
                // Spreading the fingers makes the circle bigger
                zoom = Math.max(1f, Math.min(4f, zoom / detector.getScaleFactor()));
                clamp();
                applyTransform();
                return true;
            }
        });
        View view = new View(activity) {
            private final Path path = new Path();

            @Override
            protected void onDraw(@NonNull Canvas canvas) {
                float radius = side() / 2f / turnedWidth() * box.width();
                float x = box.left + centerX * box.width();
                float y = box.top + centerY * box.height();
                path.reset();
                path.addRect(box, Path.Direction.CW);
                path.addCircle(x, y, radius, Path.Direction.CCW);
                canvas.drawPath(path, shade);
                canvas.drawCircle(x, y, radius - dp(1), ring);
            }
        };
        view.setOnTouchListener((v, event) -> {
            scale.onTouchEvent(event);
            // Average over the pointers so lifting one finger does not make the circle jump.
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
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                v.getParent().requestDisallowInterceptTouchEvent(true);
            } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                centerX += (x - lastX) / box.width();
                centerY += (y - lastY) / box.height();
                clamp();
                applyTransform();
            }
            v.invalidate();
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
                seek(startMs);
                if (playing) {
                    mp.start();
                }
            });
            player.setOnCompletionListener(mp -> {
                seek(startMs);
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
        if (source.video) {
            play.setText(playing ? "❚❚" : "▶");
            play.setAlpha(playing ? 0.45f : 1f);
        } else {
            play.setText(getString(playing ? R.string.XModsMTPause : R.string.XModsMTPlayPart));
        }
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
                // Stop sound when the app goes to the background, resume on return
                boolean focused = dialog.getWindow() != null && dialog.getWindow().getDecorView().hasWindowFocus();
                if (!focused && player.isPlaying()) {
                    player.pause();
                } else if (focused && playing && !scrubbing && !player.isPlaying()) {
                    player.start();
                }
                long position = player.getCurrentPosition();
                if (playing && !scrubbing && position >= endMs) {
                    seek(startMs);
                }
                if (timeline != null) {
                    if (playing && !scrubbing) timeline.setProgress(position / (float) Math.max(1, source.durationMs));
                } else if (range != null) {
                    range.setPosition(position);
                }
            }
            AndroidUtilities.runOnUIThread(this, 50);
        }
    };

    private void updateTime() {
        String text = format(startMs) + " — " + format(endMs) + "  ·  " + format(endMs - startMs);
        time.setText(source.video ? text + " / 1:00.0" : text + " / " + format(source.durationMs));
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

    private static void mark(TextView view, boolean selected) {
        int background = selected ? accent() : 0xff2c2c2e;
        view.setTextColor(selected && AndroidUtilities.computePerceivedBrightness(accent()) >= 0.72f ? 0xff141418 : 0xffffffff);
        view.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(17), background, background));
    }
}
