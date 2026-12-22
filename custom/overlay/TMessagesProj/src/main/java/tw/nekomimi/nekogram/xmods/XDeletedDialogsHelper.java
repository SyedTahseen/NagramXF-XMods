package tw.nekomimi.nekogram.xmods;

import android.content.Context;
import android.view.View;
import android.widget.TextView;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class XDeletedDialogsHelper {

    private static final ConcurrentHashMap<Integer, Set<Long>> DELETED_BY_ACCOUNT = new ConcurrentHashMap<>();
    private static final Set<Long> CONFIRMED_FORWARD_ONCE = ConcurrentHashMap.newKeySet();

    private XDeletedDialogsHelper() {
    }

    private static Set<Long> setForAccount(int account) {
        return DELETED_BY_ACCOUNT.computeIfAbsent(account, k -> ConcurrentHashMap.newKeySet());
    }

    public static void markDeleted(int account, long dialogId) {
        setForAccount(account).add(dialogId);
    }

    public static void unmarkDeleted(int account, long dialogId) {
        Set<Long> set = DELETED_BY_ACCOUNT.get(account);
        if (set != null) {
            set.remove(dialogId);
        }
    }

    public static void unmarkDeletedBatch(int account, List<Long> dialogIds) {
        if (dialogIds == null || dialogIds.isEmpty()) {
            return;
        }
        Set<Long> set = DELETED_BY_ACCOUNT.get(account);
        if (set == null) {
            return;
        }
        for (int i = 0; i < dialogIds.size(); i++) {
            set.remove(dialogIds.get(i));
        }
    }

    public static void unmarkDeletedByUserId(long userId, List<Long> dialogIds) {
        if (dialogIds == null || dialogIds.isEmpty() || userId == 0) {
            return;
        }
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).clientUserId == userId) {
                unmarkDeletedBatch(a, dialogIds);
            }
        }
    }

    public static void clearAll() {
        DELETED_BY_ACCOUNT.clear();
        CONFIRMED_FORWARD_ONCE.clear();
    }

    public static boolean isDeletedDialog(int account, long dialogId) {
        Set<Long> set = DELETED_BY_ACCOUNT.get(account);
        return set != null && set.contains(dialogId);
    }

    public static boolean shouldHideLastMessage(int account, long dialogId) {
        XModsConfig.ensureLoaded();
        return XModsConfig.deletedDialogsHideLastMsg.Bool() && isDeletedDialog(account, dialogId);
    }

    public static boolean shouldDim(int account, long dialogId) {
        XModsConfig.ensureLoaded();
        return XModsConfig.deletedDialogsDimRow.Bool() && isDeletedDialog(account, dialogId);
    }

    public static String getDeletedLabel() {
        return LocaleController.getString(R.string.XModsDeletedChatLabel);
    }

    public static ArrayList<TLRPC.Dialog> filterIfNeeded(int account, ArrayList<TLRPC.Dialog> source, boolean isForward) {
        if (!isForward || source == null || source.isEmpty()) {
            return source;
        }
        XModsConfig.ensureLoaded();
        if (!XModsConfig.deletedDialogsHideInForward.Bool()) {
            return source;
        }
        Set<Long> deleted = DELETED_BY_ACCOUNT.get(account);
        if (deleted == null || deleted.isEmpty()) {
            return source;
        }
        ArrayList<TLRPC.Dialog> filtered = null;
        for (int i = 0; i < source.size(); i++) {
            TLRPC.Dialog d = source.get(i);
            if (d != null && deleted.contains(d.id)) {
                if (filtered == null) {
                    filtered = new ArrayList<>(source.size());
                    for (int j = 0; j < i; j++) {
                        filtered.add(source.get(j));
                    }
                }
            } else if (filtered != null) {
                filtered.add(d);
            }
        }
        return filtered != null ? filtered : source;
    }

    public static boolean shouldConfirmForward(int account, long dialogId) {
        XModsConfig.ensureLoaded();
        if (!XModsConfig.deletedDialogsConfirmForward.Bool()) {
            return false;
        }
        if (!isDeletedDialog(account, dialogId)) {
            return false;
        }
        if (CONFIRMED_FORWARD_ONCE.remove(dialogId)) {
            return false;
        }
        return true;
    }

    public static void markForwardConfirmed(long dialogId) {
        CONFIRMED_FORWARD_ONCE.add(dialogId);
    }

    public static void showConfirmForwardDialog(BaseFragment fragment, Runnable onProceed) {
        if (fragment == null) {
            return;
        }
        Context context = fragment.getParentActivity();
        if (context == null || context.isRestricted()) {
            return;
        }
        if (fragment.getParentActivity() == null || fragment.getParentActivity().isFinishing()) {
            return;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(context, fragment.getResourceProvider());
        builder.setTitle(LocaleController.getString(R.string.XModsDeletedForwardWarnTitle));
        builder.setMessage(LocaleController.getString(R.string.XModsDeletedForwardWarnMessage));
        builder.setPositiveButton(LocaleController.getString(R.string.Forward), (d, w) -> {
            if (onProceed != null) {
                onProceed.run();
            }
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        AlertDialog dialog = builder.create();
        fragment.showDialog(dialog);
        View positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (positive instanceof TextView tv) {
            tv.setTextColor(Theme.getColor(Theme.key_text_RedRegular, fragment.getResourceProvider()));
        }
    }
}
