package tw.nekomimi.nekogram.xmods;

import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;

import java.util.HashSet;

import tw.nekomimi.nekogram.helpers.PasscodeHelper;

/**
 * Hides the other accounts from the account lists. Long press the theme button in the side menu to
 * toggle. User ids are stored, so a new login that reuses an account slot is not hidden by mistake.
 */
public final class XHideAccounts {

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

    /** Returns false when there is nothing to toggle, so the button keeps its usual long press. */
    public static boolean toggle() {
        XModsConfig.ensureLoaded();
        if (!XModsConfig.hideAccountsEnabled.Bool()) {
            return false;
        }
        HashSet<String> others = new HashSet<>();
        for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; account++) {
            if (account == UserConfig.selectedAccount || PasscodeHelper.isAccountHidden(account)) {
                continue;
            }
            if (UserConfig.getInstance(account).isClientActivated()) {
                others.add(String.valueOf(UserConfig.getInstance(account).getClientUserId()));
            }
        }
        if (others.isEmpty()) {
            return false;
        }
        HashSet<String> hidden = hiddenIds();
        boolean anyHidden = false;
        for (String id : others) {
            anyHidden |= hidden.contains(id);
        }
        XModsConfig.hiddenAccountIds.setConfigString(anyHidden ? "" : String.join(",", others));
        refresh();
        return true;
    }

    /** Rebuilds the side menu and other account lists. */
    public static void refresh() {
        NotificationCenter.getInstance(UserConfig.selectedAccount)
                .postNotificationName(NotificationCenter.mainUserInfoChanged);
    }
}
