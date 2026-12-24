package tw.nekomimi.nekogram.xmods;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;

/** Small floating card with a spinner and progress bar while a note is prepared and uploaded. Drag to move. */
final class XProgressCard implements NotificationCenter.NotificationCenterDelegate {

    private static final long TIMEOUT_MS = 10 * 60 * 1000L;

    private final int account;
    private int remaining;
    private String source;
    private final HashSet<String> uploads = new HashSet<>();
    private final HashSet<Integer> messageIds = new HashSet<>();
    private final HashMap<String, Float> progress = new HashMap<>();
    private View card;
    private TextView label;
    private ProgressBar bar;
    private boolean active = true;
    private final Runnable timeout = this::dismiss;

    private static final int[] EVENTS = {
            NotificationCenter.didReceiveNewMessages, NotificationCenter.fileUploadProgressChanged,
            NotificationCenter.fileUploaded, NotificationCenter.fileUploadFailed, NotificationCenter.filePreparingFailed,
            NotificationCenter.messagesDeleted, NotificationCenter.messageSendError
    };

    private XProgressCard(int account, int count) {
        this.account = account;
        this.remaining = count;
    }

    static XProgressCard show(BaseFragment fragment, int account, int title, int count) {
        XProgressCard result = new XProgressCard(account, count);
        NotificationCenter center = NotificationCenter.getInstance(account);
        for (int event : EVENTS) {
            center.addObserver(result, event);
        }
        AndroidUtilities.runOnUIThread(result.timeout, TIMEOUT_MS);
        result.attach(fragment, title);
        return result;
    }

    void watchSource(String path) {
        source = path;
    }

    void watchUpload(String path) {
        uploads.add(path);
    }

    @SuppressLint("ClickableViewAccessibility")
    private void attach(BaseFragment fragment, int title) {
        Activity activity = fragment.getParentActivity();
        if (activity == null) return;
        ViewGroup content = activity.findViewById(android.R.id.content);
        if (content == null) return;

        int accent = Theme.getColor(Theme.key_featuredStickers_addButton);
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(12), dp(16), dp(12));
        GradientDrawable background = new GradientDrawable();
        background.setColor(Theme.getColor(Theme.key_dialogBackground));
        background.setCornerRadius(dp(20));
        box.setBackground(background);
        box.setElevation(dp(8));

        LinearLayout header = new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ProgressBar spinner = new ProgressBar(activity, null, android.R.attr.progressBarStyleSmall);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(accent));
        header.addView(spinner, new LinearLayout.LayoutParams(dp(18), dp(18)));
        label = new TextView(activity);
        label.setTextSize(13);
        label.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        label.setTypeface(AndroidUtilities.bold());
        label.setText(getString(title));
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(-2, -2);
        textParams.leftMargin = dp(10);
        header.addView(label, textParams);
        box.addView(header);

        bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setIndeterminate(true);
        bar.setProgressTintList(ColorStateList.valueOf(accent));
        bar.setIndeterminateTintList(ColorStateList.valueOf(accent));
        LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(dp(210), dp(4));
        barParams.topMargin = dp(10);
        box.addView(bar, barParams);

        final float[] touch = new float[4];
        box.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                touch[0] = event.getRawX();
                touch[1] = event.getRawY();
                touch[2] = v.getTranslationX();
                touch[3] = v.getTranslationY();
            } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                v.setTranslationX(touch[2] + event.getRawX() - touch[0]);
                v.setTranslationY(touch[3] + event.getRawY() - touch[1]);
            }
            return true;
        });

        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        params.topMargin = AndroidUtilities.statusBarHeight + dp(64);
        content.addView(box, params);
        box.setAlpha(0f);
        box.animate().alpha(1f).setDuration(240).start();
        card = box;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void didReceivedNotification(int id, int accountNumber, Object... args) {
        if (!active || accountNumber != account) return;
        if (id == NotificationCenter.didReceiveNewMessages) {
            // Learn the converted file of each note, which is what gets uploaded
            for (MessageObject message : (ArrayList<MessageObject>) args[1]) {
                String file = message.messageOwner.attachPath;
                if (!message.isOut() || file == null) continue;
                if (source != null && message.videoEditedInfo != null && source.equals(message.videoEditedInfo.originalPath)) {
                    uploads.add(file);
                }
                if (uploads.contains(file)) {
                    messageIds.add(message.getId());
                }
            }
        } else if (id == NotificationCenter.messagesDeleted) {
            // The person cancelled the send
            for (Object messageId : (ArrayList<?>) args[0]) {
                if (messageIds.contains(messageId)) {
                    dismiss();
                    break;
                }
            }
        } else if (id == NotificationCenter.messageSendError) {
            if (messageIds.contains(args[0])) {
                dismiss();
            }
        } else if (id == NotificationCenter.filePreparingFailed) {
            if (args[0] instanceof MessageObject message && message.messageOwner != null
                    && uploads.contains(message.messageOwner.attachPath)) {
                dismiss();
            }
        } else if (args[0] instanceof String path && uploads.contains(path)) {
            if (id == NotificationCenter.fileUploadProgressChanged) {
                long loaded = (Long) args[1];
                long total = (Long) args[2];
                if (total > 0) {
                    progress.put(path, Math.min(1f, loaded / (float) total));
                    update();
                }
            } else if (id == NotificationCenter.fileUploaded) {
                uploads.remove(path);
                progress.remove(path);
                if (--remaining <= 0) dismiss();
            } else if (id == NotificationCenter.fileUploadFailed) {
                dismiss();
            }
        }
    }

    private void update() {
        if (bar == null) return;
        float sum = 0;
        for (float value : progress.values()) {
            sum += value;
        }
        int percent = Math.round(100 * sum / Math.max(1, progress.size()));
        bar.setIndeterminate(false);
        bar.setProgress(percent);
        label.setText(getString(org.telegram.messenger.R.string.XModsMTUploading) + " " + percent + "%");
    }

    void dismiss() {
        if (!active) return;
        active = false;
        AndroidUtilities.cancelRunOnUIThread(timeout);
        NotificationCenter center = NotificationCenter.getInstance(account);
        for (int event : EVENTS) {
            center.removeObserver(this, event);
        }
        View view = card;
        card = null;
        if (view != null) {
            view.animate().alpha(0f).setDuration(220).withEndAction(() -> AndroidUtilities.removeFromParent(view)).start();
        }
    }
}
