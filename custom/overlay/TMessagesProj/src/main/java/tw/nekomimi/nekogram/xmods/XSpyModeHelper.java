package tw.nekomimi.nekogram.xmods;

import com.radolyn.ayugram.database.AyuData;
import com.radolyn.ayugram.database.dao.DeletedDialogDao;
import com.radolyn.ayugram.database.dao.DeletedMessageDao;
import com.radolyn.ayugram.database.dao.EditedMessageDao;
import com.radolyn.ayugram.database.dao.SpyDao;
import com.radolyn.ayugram.database.entities.DeletedDialog;
import com.radolyn.ayugram.messages.AyuMessagesController;
import com.radolyn.ayugram.messages.DeletedDialogService;
import com.radolyn.ayugram.utils.AyuQueues;
import com.radolyn.ayugram.utils.LastSeenHelper;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class XSpyModeHelper {

    public static final int CATEGORY_PRIVATE = 1;
    public static final int CATEGORY_BOT = 2;
    public static final int CATEGORY_GROUP = 3;
    public static final int CATEGORY_CHANNEL = 4;
    public static final int CATEGORY_UNKNOWN = 5;

    private XSpyModeHelper() {
    }

    public static final class CategoryBreakdown {
        public int readCount;
        public int deletedMsgsCount;
        public int editedMsgsCount;
        public int deletedDialogsCount;
        public int lastSeenCount;

        public int total() {
            return readCount + deletedMsgsCount + editedMsgsCount + deletedDialogsCount + lastSeenCount;
        }
    }

    public static final class CategoryStats {
        public final CategoryBreakdown priv = new CategoryBreakdown();
        public final CategoryBreakdown bots = new CategoryBreakdown();
        public final CategoryBreakdown groups = new CategoryBreakdown();
        public final CategoryBreakdown channels = new CategoryBreakdown();
        public final CategoryBreakdown unknown = new CategoryBreakdown();
        public int lastSeenTotal;

        public CategoryBreakdown getForCategory(int category) {
            return switch (category) {
                case CATEGORY_PRIVATE -> priv;
                case CATEGORY_BOT -> bots;
                case CATEGORY_GROUP -> groups;
                case CATEGORY_CHANNEL -> channels;
                case CATEGORY_UNKNOWN -> unknown;
                default -> new CategoryBreakdown();
            };
        }

        public int getTotalAll() {
            return priv.total() + bots.total() + groups.total() + channels.total() + unknown.total();
        }
    }

    public static final class AccountSpyStats {
        public final XDeletedDialogsHelper.SelfAccountInfo account;
        public int readCount;
        public int deletedMsgsCount;
        public int editedMsgsCount;
        public int deletedDialogsCount;

        public AccountSpyStats(XDeletedDialogsHelper.SelfAccountInfo account) {
            this.account = account;
        }

        public int total() {
            return readCount + deletedMsgsCount + editedMsgsCount + deletedDialogsCount;
        }
    }

    public static final class AccountBreakdownResult {
        public final ArrayList<AccountSpyStats> accounts = new ArrayList<>();
        public int lastSeenSharedTotal;
        public int accountsWithDataCount;
    }

    public interface StatsCallback {
        void onResult(CategoryStats stats);
    }

    public interface ClearCallback {
        void onDone(int clearedCount);
    }

    public interface AccountBreakdownCallback {
        void onResult(AccountBreakdownResult result);
    }

    public static int classifyDialog(int account, long dialogId, boolean fallbackToStorage) {
        MessagesController mc = MessagesController.getInstance(account);
        MessagesStorage storage = fallbackToStorage ? MessagesStorage.getInstance(account) : null;

        if (DialogObject.isEncryptedDialog(dialogId)) {
            return CATEGORY_PRIVATE;
        }
        if (DialogObject.isUserDialog(dialogId)) {
            TLRPC.User user = mc.getUser(dialogId);
            if (user == null && storage != null) {
                try {
                    user = storage.getUser(dialogId);
                } catch (Throwable ignored) {
                }
            }
            if (user == null) {
                return CATEGORY_UNKNOWN;
            }
            return user.bot ? CATEGORY_BOT : CATEGORY_PRIVATE;
        }
        if (DialogObject.isChatDialog(dialogId)) {
            long chatId = -dialogId;
            TLRPC.Chat chat = mc.getChat(chatId);
            if (chat == null && storage != null) {
                try {
                    chat = storage.getChat(chatId);
                } catch (Throwable ignored) {
                }
            }
            if (chat == null) {
                return CATEGORY_UNKNOWN;
            }
            return ChatObject.isChannelAndNotMegaGroup(chat) ? CATEGORY_CHANNEL : CATEGORY_GROUP;
        }
        return CATEGORY_UNKNOWN;
    }

    public static boolean shouldTrackDialog(int account, long dialogId) {
        XModsConfig.ensureLoaded();
        int category = classifyDialog(account, dialogId, false);
        return switch (category) {
            case CATEGORY_PRIVATE -> XModsConfig.spyPrivateChats.Bool();
            case CATEGORY_BOT -> XModsConfig.spyBots.Bool();
            case CATEGORY_GROUP -> XModsConfig.spyGroups.Bool();
            case CATEGORY_CHANNEL -> XModsConfig.spyChannels.Bool();
            default -> {
                if (DialogObject.isUserDialog(dialogId)) {
                    yield XModsConfig.spyPrivateChats.Bool();
                } else if (DialogObject.isChatDialog(dialogId)) {
                    yield XModsConfig.spyGroups.Bool() || XModsConfig.spyChannels.Bool();
                }
                yield true;
            }
        };
    }

    public static void loadStatsAsync(int account, StatsCallback callback) {
        long selfUserId = UserConfig.getInstance(account).getClientUserId();
        AyuQueues.spyQueue.postRunnable(() -> {
            CategoryStats stats = new CategoryStats();
            try {
                SpyDao spyDao = AyuData.getSpyDao();
                DeletedMessageDao deletedDao = AyuData.getDeletedMessageDao();
                EditedMessageDao editedDao = AyuData.getEditedMessageDao();
                DeletedDialogDao dialogDao = AyuData.getDeletedDialogDao();

                Set<Long> dialogIds = new HashSet<>();
                if (spyDao != null) {
                    addAll(dialogIds, spyDao.getReadDialogIds(selfUserId));
                    addAll(dialogIds, spyDao.getContentsReadDialogIds(selfUserId));
                }
                if (deletedDao != null) {
                    addAll(dialogIds, deletedDao.getDialogIds(selfUserId));
                }
                if (editedDao != null) {
                    addAll(dialogIds, editedDao.getDialogIds(selfUserId));
                }
                Set<Long> deletedDialogIds = new HashSet<>();
                if (dialogDao != null) {
                    List<DeletedDialog> allDialogs = dialogDao.getAll(selfUserId);
                    if (allDialogs != null) {
                        for (DeletedDialog d : allDialogs) {
                            if (d != null) {
                                deletedDialogIds.add(d.dialogId);
                                dialogIds.add(d.dialogId);
                            }
                        }
                    }
                }

                for (Long dialogId : dialogIds) {
                    if (dialogId == null) continue;
                    int cat = classifyDialog(account, dialogId, true);
                    CategoryBreakdown bucket = stats.getForCategory(cat);
                    if (spyDao != null) {
                        bucket.readCount += spyDao.getReadCountForDialog(selfUserId, dialogId)
                                + spyDao.getContentsReadCountForDialog(selfUserId, dialogId);
                    }
                    if (deletedDao != null) {
                        bucket.deletedMsgsCount += deletedDao.countByDialog(selfUserId, dialogId);
                    }
                    if (editedDao != null) {
                        bucket.editedMsgsCount += editedDao.countByDialog(selfUserId, dialogId);
                    }
                    if (deletedDialogIds.contains(dialogId)) {
                        bucket.deletedDialogsCount += 1;
                    }
                }

                if (spyDao != null) {
                    List<Long> lastSeenUsers = spyDao.getLastSeenUserIds();
                    if (lastSeenUsers != null) {
                        stats.lastSeenTotal = lastSeenUsers.size();
                        for (Long uid : lastSeenUsers) {
                            if (uid == null) continue;
                            int cat = classifyDialog(account, uid, true);
                            stats.getForCategory(cat).lastSeenCount += 1;
                        }
                    }
                }
            } catch (Throwable e) {
                FileLog.e("XMods Spy loadStatsAsync", e);
            }
            if (callback != null) {
                AndroidUtilities.runOnUIThread(() -> callback.onResult(stats));
            }
        });
    }

    public static void clearCategoryAsync(int account, int category, ClearCallback callback) {
        long selfUserId = UserConfig.getInstance(account).getClientUserId();
        AyuQueues.spyQueue.postRunnable(() -> {
            int removed = 0;
            boolean touchedDialogs = false;
            try {
                SpyDao spyDao = AyuData.getSpyDao();
                DeletedMessageDao deletedDao = AyuData.getDeletedMessageDao();
                EditedMessageDao editedDao = AyuData.getEditedMessageDao();
                DeletedDialogDao dialogDao = AyuData.getDeletedDialogDao();
                DeletedDialogService dialogService = AyuMessagesController.getInstance().getDeletedDialogService();

                Set<Long> dialogIds = new HashSet<>();
                if (spyDao != null) {
                    addAll(dialogIds, spyDao.getReadDialogIds(selfUserId));
                    addAll(dialogIds, spyDao.getContentsReadDialogIds(selfUserId));
                }
                if (deletedDao != null) {
                    addAll(dialogIds, deletedDao.getDialogIds(selfUserId));
                }
                if (editedDao != null) {
                    addAll(dialogIds, editedDao.getDialogIds(selfUserId));
                }
                Set<Long> deletedDialogIds = new HashSet<>();
                if (dialogDao != null) {
                    List<DeletedDialog> allDialogs = dialogDao.getAll(selfUserId);
                    if (allDialogs != null) {
                        for (DeletedDialog d : allDialogs) {
                            if (d != null) {
                                deletedDialogIds.add(d.dialogId);
                                dialogIds.add(d.dialogId);
                            }
                        }
                    }
                }

                for (Long dialogId : dialogIds) {
                    if (dialogId == null || classifyDialog(account, dialogId, true) != category) {
                        continue;
                    }
                    if (spyDao != null) {
                        removed += spyDao.getReadCountForDialog(selfUserId, dialogId)
                                + spyDao.getContentsReadCountForDialog(selfUserId, dialogId);
                        spyDao.deleteForDialog(selfUserId, dialogId);
                        spyDao.deleteContentsForDialog(selfUserId, dialogId);
                    }
                    if (deletedDao != null) {
                        removed += deletedDao.countByDialog(selfUserId, dialogId);
                        deletedDao.delete(selfUserId, dialogId);
                        dialogService.removeLastMessages(account, dialogId, 0);
                        touchedDialogs = true;
                    }
                    if (editedDao != null) {
                        removed += editedDao.countByDialog(selfUserId, dialogId);
                        editedDao.delete(selfUserId, dialogId);
                    }
                    if (dialogDao != null && deletedDialogIds.contains(dialogId)) {
                        removed += 1;
                        dialogService.deleteDialogRecord(account, selfUserId, dialogId);
                        touchedDialogs = true;
                    }
                }

                if (spyDao != null) {
                    List<Long> lastSeenUsers = spyDao.getLastSeenUserIds();
                    if (lastSeenUsers != null && !lastSeenUsers.isEmpty()) {
                        ArrayList<Long> removedUsers = new ArrayList<>();
                        for (Long uid : lastSeenUsers) {
                            if (uid != null && classifyDialog(account, uid, true) == category) {
                                spyDao.deleteLastSeenForUser(uid);
                                removedUsers.add(uid);
                                removed += 1;
                            }
                        }
                        if (!removedUsers.isEmpty()) {
                            LastSeenHelper.xRemoveUsers(removedUsers);
                        }
                    }
                }
            } catch (Throwable e) {
                FileLog.e("XMods Spy clearCategoryAsync", e);
            }
            final int totalRemoved = removed;
            final boolean reloadDialogs = touchedDialogs;
            AndroidUtilities.runOnUIThread(() -> {
                if (reloadDialogs) {
                    NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.dialogsNeedReload);
                }
                if (callback != null) {
                    callback.onDone(totalRemoved);
                }
            });
        });
    }

    public static void clearLastSeenAsync(ClearCallback callback) {
        AyuQueues.spyQueue.postRunnable(() -> {
            int removed = 0;
            try {
                SpyDao spyDao = AyuData.getSpyDao();
                if (spyDao != null) {
                    removed = spyDao.getLastSeenCount();
                    spyDao.deleteAllLastSeen();
                }
                LastSeenHelper.xClearAll();
            } catch (Throwable e) {
                FileLog.e("XMods Spy clearLastSeenAsync", e);
            }
            final int totalRemoved = removed;
            if (callback != null) {
                AndroidUtilities.runOnUIThread(() -> callback.onDone(totalRemoved));
            }
        });
    }

    public static void clearAllSpyDataAsync(int account, ClearCallback callback) {
        AyuQueues.spyQueue.postRunnable(() -> {
            int removed = 0;
            try {
                SpyDao spyDao = AyuData.getSpyDao();
                DeletedMessageDao deletedDao = AyuData.getDeletedMessageDao();
                EditedMessageDao editedDao = AyuData.getEditedMessageDao();
                DeletedDialogDao dialogDao = AyuData.getDeletedDialogDao();
                if (spyDao != null) {
                    removed += spyDao.getReadCount() + spyDao.getContentsReadCount() + spyDao.getLastSeenCount();
                    spyDao.deleteAll();
                    spyDao.deleteAllContents();
                    spyDao.deleteAllLastSeen();
                }
                if (deletedDao != null) {
                    removed += deletedDao.getTotalCount();
                    deletedDao.deleteAll();
                }
                if (editedDao != null) {
                    removed += editedDao.getTotalCount();
                    editedDao.deleteAll();
                }
                if (dialogDao != null) {
                    removed += dialogDao.getDeletedCount();
                    dialogDao.deleteAll();
                }
                XDeletedDialogsHelper.clearAll();
                LastSeenHelper.xClearAll();
            } catch (Throwable e) {
                FileLog.e("XMods Spy clearAllSpyDataAsync", e);
            }
            final int totalRemoved = removed;
            AndroidUtilities.runOnUIThread(() -> {
                NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.dialogsNeedReload);
                if (callback != null) {
                    callback.onDone(totalRemoved);
                }
            });
        });
    }

    public static void loadAccountBreakdownAsync(AccountBreakdownCallback callback) {
        AyuQueues.spyQueue.postRunnable(() -> {
            AccountBreakdownResult result = new AccountBreakdownResult();
            try {
                SpyDao spyDao = AyuData.getSpyDao();
                DeletedMessageDao deletedDao = AyuData.getDeletedMessageDao();
                EditedMessageDao editedDao = AyuData.getEditedMessageDao();
                DeletedDialogDao dialogDao = AyuData.getDeletedDialogDao();

                Map<Long, AccountSpyStats> map = new LinkedHashMap<>();
                for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                    UserConfig uc = UserConfig.getInstance(a);
                    if (uc.isClientActivated() && uc.getClientUserId() != 0) {
                        long uid = uc.getClientUserId();
                        map.computeIfAbsent(uid, k -> new AccountSpyStats(XDeletedDialogsHelper.resolveSelfAccount(k, 0)));
                    }
                }

                Set<Long> allSelfIds = new HashSet<>(map.keySet());
                if (spyDao != null) {
                    addAll(allSelfIds, spyDao.getReadUserIds());
                    addAll(allSelfIds, spyDao.getContentsReadUserIds());
                    result.lastSeenSharedTotal = spyDao.getLastSeenCount();
                }
                if (deletedDao != null) {
                    addAll(allSelfIds, deletedDao.getDistinctUserIds());
                }
                if (editedDao != null) {
                    addAll(allSelfIds, editedDao.getDistinctUserIds());
                }
                if (dialogDao != null) {
                    addAll(allSelfIds, dialogDao.getDistinctUserIds());
                }

                for (Long uid : allSelfIds) {
                    if (uid == null || uid == 0) continue;
                    AccountSpyStats item = map.computeIfAbsent(uid, k -> new AccountSpyStats(XDeletedDialogsHelper.resolveSelfAccount(k, 0)));
                    if (spyDao != null) {
                        item.readCount = spyDao.getReadCountForUser(uid) + spyDao.getContentsReadCountForUser(uid);
                    }
                    if (deletedDao != null) {
                        item.deletedMsgsCount = deletedDao.getCountForUser(uid);
                    }
                    if (editedDao != null) {
                        item.editedMsgsCount = editedDao.getCountForUser(uid);
                    }
                    if (dialogDao != null) {
                        item.deletedDialogsCount = dialogDao.getDeletedCountForUser(uid);
                    }
                    item.account.count = item.total();
                    if (item.total() > 0) {
                        result.accountsWithDataCount++;
                    }
                }

                result.accounts.addAll(map.values());
                Collections.sort(result.accounts, (a, b) -> {
                    if (a.total() != b.total()) return Integer.compare(b.total(), a.total());
                    if (a.account.isLoggedIn != b.account.isLoggedIn) return a.account.isLoggedIn ? -1 : 1;
                    return Integer.compare(a.account.accountSlot, b.account.accountSlot);
                });
            } catch (Throwable e) {
                FileLog.e("XMods Spy loadAccountBreakdownAsync", e);
            }
            if (callback != null) {
                AndroidUtilities.runOnUIThread(() -> callback.onResult(result));
            }
        });
    }

    private static void addAll(Set<Long> target, List<Long> items) {
        if (items != null) {
            target.addAll(items);
        }
    }
}
