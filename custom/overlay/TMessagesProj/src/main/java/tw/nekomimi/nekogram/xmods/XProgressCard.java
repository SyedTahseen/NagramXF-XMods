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

/** Small floating card for slow preparation only. Once the message is in the chat, its bubble shows the progress. */
final class XProgressCard implements NotificationCenter.NotificationCenterDelegate {

    private static final long SHOW_DELAY_MS = 700L;
    private static final long TIMEOUT_MS = 10 * 60 * 1000L;

    private final int account;
    private String source;
    private View card;
    private boolean active = true;
    private Runnable reveal;
    private final Runnable timeout = this::dismiss;

    private XProgressCard(int account) {
        this.account = account;
    }

    static XProgressCard show(BaseFragment fragment, int account, int title) {
        XProgressCard result = new XProgressCard(account);
        NotificationCenter.getInstance(account).addObserver(result, NotificationCenter.didReceiveNewMessages);
        result.reveal = () -> result.attach(fragment, title);
        AndroidUtilities.runOnUIThread(result.reveal, SHOW_DELAY_MS);
        AndroidUtilities.runOnUIThread(result.timeout, TIMEOUT_MS);
        return result;
    }

    void watchSource(String path) {
        source = path;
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
        TextView label = new TextView(activity);
        label.setTextSize(13);
        label.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        label.setTypeface(AndroidUtilities.bold());
        label.setText(getString(title));
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(-2, -2);
        textParams.leftMargin = dp(10);
        header.addView(label, textParams);
        box.addView(header);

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
        if (!active || accountNumber != account || id != NotificationCenter.didReceiveNewMessages) return;
        for (MessageObject message : (ArrayList<MessageObject>) args[1]) {
            if (message.isOut() && source != null && message.videoEditedInfo != null
                    && source.equals(message.videoEditedInfo.originalPath)) {
                dismiss();
                return;
            }
        }
    }

    void dismiss() {
        if (!active) return;
        active = false;
        AndroidUtilities.cancelRunOnUIThread(timeout);
        AndroidUtilities.cancelRunOnUIThread(reveal);
        NotificationCenter.getInstance(account).removeObserver(this, NotificationCenter.didReceiveNewMessages);
        View view = card;
        card = null;
        if (view != null) {
            view.animate().alpha(0f).setDuration(220).withEndAction(() -> AndroidUtilities.removeFromParent(view)).start();
        }
    }
}
