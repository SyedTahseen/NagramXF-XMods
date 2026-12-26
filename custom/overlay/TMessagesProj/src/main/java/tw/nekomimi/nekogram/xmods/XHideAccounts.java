package tw.nekomimi.nekogram.xmods;

import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;

import java.util.HashSet;

import tw.nekomimi.nekogram.helpers.PasscodeHelper;

/**
 * Hides the other accounts from the account lists. Long press the theme button in the side menu to
 * toggle. User ids are stored, so a new login that reuses an account slot is not hidden by mistake.
 */
public final class XHideAccounts {

    private static final int HOLD_MS = 2000;

    private XHideAccounts() {
    }

    private static HashSet<String> hiddenIds() {
        HashSet<String> ids = new HashSet<>();
        for (String id : XModsConfig.hiddenAccountIds.String().split(",")) {
            if (!id.isEmpty()) {
                ids.add(id);
            }
        }
        return ids;
    }

    /** The account in use is never hidden. */
    public static boolean isHidden(int account) {
        XModsConfig.ensureLoaded();
        if (!XModsConfig.hideAccountsEnabled.Bool() || account == UserConfig.selectedAccount) {
            return false;
        }
        return hiddenIds().contains(String.valueOf(UserConfig.getInstance(account).getClientUserId()));
    }

    /**
     * Called by the system long press. Toggles only if the button is still held at {@link #HOLD_MS}.
     * Returns false when there is nothing to toggle, so the button keeps its usual long press.
     */
    public static boolean onThemeButtonLongPress(View button) {
        XModsConfig.ensureLoaded();
        if (!XModsConfig.hideAccountsEnabled.Bool() || otherAccountIds().isEmpty()) {
            return false;
        }
        Runnable task = () -> {
            button.setOnTouchListener(null);
            button.setHapticFeedbackEnabled(true);
            button.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            toggle();
        };
        button.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            boolean outside = event.getX() < 0 || event.getY() < 0 || event.getX() > v.getWidth() || event.getY() > v.getHeight();
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL || outside) {
                v.removeCallbacks(task);
                v.setOnTouchListener(null);
                v.post(() -> v.setHapticFeedbackEnabled(true));
            }
            return false;
        });
        // No vibration until the full hold time has passed
        button.setHapticFeedbackEnabled(false);
        button.postDelayed(task, Math.max(0, HOLD_MS - ViewConfiguration.getLongPressTimeout()));
        return true;
    }

    private static HashSet<String> otherAccountIds() {
        HashSet<String> others = new HashSet<>();
        for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; account++) {
            if (account == UserConfig.selectedAccount || PasscodeHelper.isAccountHidden(account)) {
                continue;
            }
            if (UserConfig.getInstance(account).isClientActivated()) {
                others.add(String.valueOf(UserConfig.getInstance(account).getClientUserId()));
            }
        }
        return others;
    }

    private static void toggle() {
        HashSet<String> others = otherAccountIds();
        if (others.isEmpty()) {
            return;
        }
        HashSet<String> hidden = hiddenIds();
        boolean anyHidden = false;
        for (String id : others) {
            anyHidden |= hidden.contains(id);
        }
        XModsConfig.hiddenAccountIds.setConfigString(anyHidden ? "" : String.join(",", others));
        refresh();
    }

    /** Rebuilds the side menu and other account lists. */
    public static void refresh() {
        NotificationCenter.getInstance(UserConfig.selectedAccount)
                .postNotificationName(NotificationCenter.mainUserInfoChanged);
    }
}
