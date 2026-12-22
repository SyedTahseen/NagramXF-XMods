package tw.nekomimi.nekogram.xmods;

import android.content.Context;
import android.text.TextUtils;
import android.view.View;
import android.widget.TextView;

import com.radolyn.ayugram.database.AyuData;
import com.radolyn.ayugram.database.dao.DeletedDialogDao;
import com.radolyn.ayugram.database.entities.DeletedDialog;
import com.radolyn.ayugram.messages.AyuMessagesController;
import com.radolyn.ayugram.messages.DeletedDialogService;
import com.radolyn.ayugram.utils.AyuQueues;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class XDeletedDialogsHelper {

    private static final ConcurrentHashMap<Integer, Set<Long>> DELETED_BY_ACCOUNT = new ConcurrentHashMap<>();
    private static final Set<Long> CONFIRMED_FORWARD_ONCE = ConcurrentHashMap.newKeySet();

    private XDeletedDialogsHelper() {
    }

    public static final class SelfAccountInfo {
        public final long userId;
        public final int accountSlot;
        public final String displayName;
        public final String username;
        public final boolean isLoggedIn;
        public int count;

        public SelfAccountInfo(long userId, int accountSlot, String displayName, String username, boolean isLoggedIn, int count) {
            this.userId = userId;
            this.accountSlot = accountSlot;
            this.displayName = displayName;
            this.username = username;
            this.isLoggedIn = isLoggedIn;
            this.count = count;
        }

        public String getShortLabel() {
            if (!isLoggedIn) {
                return "ID: " + userId + " (" + LocaleController.getString(R.string.XModsAccountLoggedOut) + ")";
            }
            if (!TextUtils.isEmpty(username)) {
                return displayName + " (@" + username + ")";
            }
            return displayName;
        }
    }

    public static final class DeletedDialogEntry {
        public final long selfUserId;
        public final int accountSlot;
        public final String selfLabel;
        public final long dialogId;
        public final String title;
        public final String username;
        public final String typeLabel;
        public final int entityCreateDate;
        public final int lastMessageDate;
        public final boolean isResolved;

        public DeletedDialogEntry(
                long selfUserId,
                int accountSlot,
                String selfLabel,
                long dialogId,
                String title,
                String username,
                String typeLabel,
                int entityCreateDate,
                int lastMessageDate,
                boolean isResolved
        ) {
            this.selfUserId = selfUserId;
            this.accountSlot = accountSlot;
            this.selfLabel = selfLabel;
            this.dialogId = dialogId;
            this.title = title;
            this.username = username;
            this.typeLabel = typeLabel;
            this.entityCreateDate = entityCreateDate;
            this.lastMessageDate = lastMessageDate;
            this.isResolved = isResolved;
        }
    }

    public static final class DeletedDialogSnapshot {
        public final ArrayList<DeletedDialogEntry> entries = new ArrayList<>();
        public final ArrayList<SelfAccountInfo> accounts = new ArrayList<>();
        public int totalCount;
        public int accountsWithDataCount;
    }

    public interface SnapshotCallback {
        void onResult(DeletedDialogSnapshot snapshot);
    }

    public interface ClearCallback {
        void onDone(int clearedCount);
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

    public static void clearAccountMemory(int account) {
        Set<Long> set = DELETED_BY_ACCOUNT.get(account);
        if (set != null) {
            set.clear();
        }
    }

    public static void clearAll() {
        DELETED_BY_ACCOUNT.clear();
        CONFIRMED_FORWARD_ONCE.clear();
    }

    public static int findAccountSlot(long selfUserId) {
        if (selfUserId == 0) {
            return -1;
        }
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            UserConfig uc = UserConfig.getInstance(a);
            if (uc.isClientActivated() && uc.getClientUserId() == selfUserId) {
                return a;
            }
        }
        return -1;
    }

    public static SelfAccountInfo resolveSelfAccount(long selfUserId, int count) {
        int slot = findAccountSlot(selfUserId);
        if (slot >= 0) {
            UserConfig uc = UserConfig.getInstance(slot);
            TLRPC.User me = uc.getCurrentUser();
            String name = me != null ? UserObject.getUserName(me) : null;
            if (TextUtils.isEmpty(name)) {
                name = "Account " + (slot + 1);
            }
            String username = me != null ? UserObject.getPublicUsername(me) : null;
            return new SelfAccountInfo(selfUserId, slot, name, username, true, count);
        }
        return new SelfAccountInfo(selfUserId, -1, "ID: " + selfUserId, null, false, count);
    }

    private static String getTypeLabel(int accountSlot, long dialogId, boolean resolved, boolean isBot, boolean isChannel) {
        if (DialogObject.isEncryptedDialog(dialogId)) {
            return LocaleController.getString(R.string.XModsDeletedTypeSecret);
        }
        if (DialogObject.isUserDialog(dialogId)) {
            if (!resolved) {
                return LocaleController.getString(R.string.XModsDeletedTypeUser);
            }
            return isBot
                    ? LocaleController.getString(R.string.XModsDeletedTypeBot)
                    : LocaleController.getString(R.string.XModsDeletedTypePrivate);
        }
        if (DialogObject.isChatDialog(dialogId)) {
            if (!resolved) {
                return LocaleController.getString(R.string.XModsDeletedTypeChat);
            }
            return isChannel
                    ? LocaleController.getString(R.string.XModsDeletedTypeChannel)
                    : LocaleController.getString(R.string.XModsDeletedTypeGroup);
        }
        return LocaleController.getString(R.string.XModsDeletedTypeUnknown);
    }

    private static DeletedDialogEntry buildEntry(DeletedDialog row, SelfAccountInfo selfInfo, int fallbackAccount) {
        int lookupAccount = selfInfo.accountSlot >= 0 ? selfInfo.accountSlot : fallbackAccount;
        long dialogId = row.dialogId;
        String title = null;
        String username = null;
        boolean resolved = false;
        boolean isBot = false;
        boolean isChannel = false;

        if (lookupAccount >= 0) {
            MessagesController mc = MessagesController.getInstance(lookupAccount);
            MessagesStorage storage = MessagesStorage.getInstance(lookupAccount);
            if (DialogObject.isUserDialog(dialogId)) {
                TLRPC.User user = mc.getUser(dialogId);
                if (user == null && storage != null) {
                    try {
                        user = storage.getUser(dialogId);
                    } catch (Throwable ignored) {
                    }
                }
                if (user != null) {
                    resolved = true;
                    isBot = user.bot;
                    title = UserObject.getUserName(user);
                    username = UserObject.getPublicUsername(user);
                }
            } else if (DialogObject.isChatDialog(dialogId)) {
                long chatId = -dialogId;
                TLRPC.Chat chat = mc.getChat(chatId);
                if (chat == null && storage != null) {
                    try {
                        chat = storage.getChat(chatId);
                    } catch (Throwable ignored) {
                    }
                }
                if (chat != null) {
                    resolved = true;
                    isChannel = ChatObject.isChannelAndNotMegaGroup(chat);
                    title = chat.title;
                    username = ChatObject.getPublicUsername(chat);
                }
            } else if (DialogObject.isEncryptedDialog(dialogId)) {
                int encId = DialogObject.getEncryptedChatId(dialogId);
                TLRPC.EncryptedChat enc = mc.getEncryptedChat(encId);
                if (enc != null) {
                    TLRPC.User user = mc.getUser(enc.user_id);
                    if (user == null && storage != null) {
                        try {
                            user = storage.getUser(enc.user_id);
                        } catch (Throwable ignored) {
                        }
                    }
                    if (user != null) {
                        resolved = true;
                        title = UserObject.getUserName(user);
                        username = UserObject.getPublicUsername(user);
                    }
                }
            }
        }

        if (TextUtils.isEmpty(title)) {
            if (DialogObject.isUserDialog(dialogId)) {
                title = LocaleController.formatString(R.string.XModsDeletedFallbackUser, dialogId);
            } else if (DialogObject.isChatDialog(dialogId)) {
                title = LocaleController.formatString(R.string.XModsDeletedFallbackChat, Math.abs(dialogId));
            } else {
                title = String.valueOf(dialogId);
            }
        }

        String typeLabel = getTypeLabel(selfInfo.accountSlot, dialogId, resolved, isBot, isChannel);
        return new DeletedDialogEntry(
                row.userId,
                selfInfo.accountSlot,
                selfInfo.getShortLabel(),
                dialogId,
                title,
                username,
                typeLabel,
                row.entityCreateDate,
                row.lastMessageDate,
                resolved
        );
    }

    public static void loadDeletedDialogsSnapshotAsync(int fallbackAccount, long filterSelfUserId, SnapshotCallback callback) {
        AyuQueues.spyQueue.postRunnable(() -> {
            DeletedDialogSnapshot snapshot = new DeletedDialogSnapshot();
            try {
                DeletedDialogDao dao = AyuData.getDeletedDialogDao();
                List<DeletedDialog> allRows = dao != null ? dao.getAllAnyUser() : Collections.emptyList();
                if (allRows == null) {
                    allRows = Collections.emptyList();
                }

                Map<Long, Integer> countsBySelf = new LinkedHashMap<>();
                for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                    UserConfig uc = UserConfig.getInstance(a);
                    if (uc.isClientActivated() && uc.getClientUserId() != 0) {
                        countsBySelf.put(uc.getClientUserId(), 0);
                    }
                }
                for (DeletedDialog row : allRows) {
                    if (row == null) continue;
                    countsBySelf.put(row.userId, countsBySelf.getOrDefault(row.userId, 0) + 1);
                }

                Map<Long, SelfAccountInfo> selfInfoMap = new LinkedHashMap<>();
                for (Map.Entry<Long, Integer> entry : countsBySelf.entrySet()) {
                    SelfAccountInfo info = resolveSelfAccount(entry.getKey(), entry.getValue());
                    selfInfoMap.put(entry.getKey(), info);
                    snapshot.accounts.add(info);
                    if (info.count > 0) {
                        snapshot.accountsWithDataCount++;
                        snapshot.totalCount += info.count;
                    }
                }

                Collections.sort(snapshot.accounts, (a, b) -> {
                    if (a.count != b.count) return Integer.compare(b.count, a.count);
                    if (a.isLoggedIn != b.isLoggedIn) return a.isLoggedIn ? -1 : 1;
                    return Integer.compare(a.accountSlot, b.accountSlot);
                });

                for (DeletedDialog row : allRows) {
                    if (row == null) continue;
                    if (filterSelfUserId != 0 && row.userId != filterSelfUserId) continue;
                    SelfAccountInfo selfInfo = selfInfoMap.get(row.userId);
                    if (selfInfo == null) {
                        selfInfo = resolveSelfAccount(row.userId, 0);
                        selfInfoMap.put(row.userId, selfInfo);
                    }
                    snapshot.entries.add(buildEntry(row, selfInfo, fallbackAccount));
                }
            } catch (Throwable e) {
                FileLog.e("XMods DeletedDialogs loadSnapshot", e);
            }
            if (callback != null) {
                AndroidUtilities.runOnUIThread(() -> callback.onResult(snapshot));
            }
        });
    }

    public static void removeDeletedDialogEntryAsync(DeletedDialogEntry entry, Runnable onDone) {
        if (entry == null) {
            return;
        }
        AyuQueues.spyQueue.postRunnable(() -> {
            try {
                if (entry.accountSlot >= 0) {
                    AyuMessagesController.getInstance().getDeletedDialogService().deleteDialogRecord(entry.accountSlot, entry.selfUserId, entry.dialogId);
                } else {
                    DeletedDialogDao dao = AyuData.getDeletedDialogDao();
                    if (dao != null) {
                        dao.delete(entry.selfUserId, entry.dialogId);
                    }
                }
            } catch (Throwable e) {
                FileLog.e("XMods DeletedDialogs removeEntry", e);
            }
            AndroidUtilities.runOnUIThread(() -> {
                if (entry.accountSlot >= 0) {
                    NotificationCenter.getInstance(entry.accountSlot).postNotificationName(NotificationCenter.dialogsNeedReload);
                }
                if (onDone != null) {
                    onDone.run();
                }
            });
        });
    }

    public static void clearDeletedDialogsForUserAsync(long selfUserId, ClearCallback callback) {
        AyuQueues.spyQueue.postRunnable(() -> {
            int removed = 0;
            ArrayList<Integer> affectedSlots = new ArrayList<>();
            try {
                DeletedDialogDao dao = AyuData.getDeletedDialogDao();
                DeletedDialogService service = AyuMessagesController.getInstance().getDeletedDialogService();
                if (selfUserId == 0) {
                    if (dao != null) {
                        removed = dao.getDeletedCount();
                        dao.deleteAll();
                    }
                    clearAll();
                    for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                        if (UserConfig.getInstance(a).isClientActivated()) {
                            affectedSlots.add(a);
                        }
                    }
                } else {
                    if (dao != null) {
                        List<DeletedDialog> list = dao.getAll(selfUserId);
                        int slot = findAccountSlot(selfUserId);
                        if (list != null) {
                            removed = list.size();
                            for (DeletedDialog d : list) {
                                if (d != null && slot >= 0) {
                                    service.removeLastMessages(slot, d.dialogId, 0);
                                }
                            }
                        }
                        dao.deleteByUser(selfUserId);
                        if (slot >= 0) {
                            clearAccountMemory(slot);
                            affectedSlots.add(slot);
                        }
                    }
                }
            } catch (Throwable e) {
                FileLog.e("XMods DeletedDialogs clearForUser", e);
            }
            final int totalRemoved = removed;
            AndroidUtilities.runOnUIThread(() -> {
                for (int i = 0; i < affectedSlots.size(); i++) {
                    NotificationCenter.getInstance(affectedSlots.get(i)).postNotificationName(NotificationCenter.dialogsNeedReload);
                }
                if (callback != null) {
                    callback.onDone(totalRemoved);
                }
            });
        });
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
