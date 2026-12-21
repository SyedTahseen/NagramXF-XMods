package tw.nekomimi.nekogram.xmods;

import com.radolyn.ayugram.database.AyuData;
import com.radolyn.ayugram.database.dao.SpyDao;
import com.radolyn.ayugram.utils.AyuQueues;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class XSpyModeHelper {

    public static final int CATEGORY_PRIVATE = 1;
    public static final int CATEGORY_BOT = 2;
    public static final int CATEGORY_GROUP = 3;
    public static final int CATEGORY_CHANNEL = 4;
    public static final int CATEGORY_UNKNOWN = 5;

    private XSpyModeHelper() {
    }

    public static final class CategoryStats {
        public int privateCount;
        public int botCount;
        public int groupCount;
        public int channelCount;
        public int unknownCount;
        public int lastSeenCount;

        public int getTotalReadCount() {
            return privateCount + botCount + groupCount + channelCount + unknownCount;
        }

        public int getCountForCategory(int category) {
            return switch (category) {
                case CATEGORY_PRIVATE -> privateCount;
                case CATEGORY_BOT -> botCount;
                case CATEGORY_GROUP -> groupCount;
                case CATEGORY_CHANNEL -> channelCount;
                case CATEGORY_UNKNOWN -> unknownCount;
                default -> 0;
            };
        }
    }

    public interface StatsCallback {
        void onResult(CategoryStats stats);
    }

    public interface ClearCallback {
        void onDone(int clearedCount);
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
                SpyDao dao = AyuData.getSpyDao();
                if (dao != null) {
                    Set<Long> dialogIds = collectDialogIds(dao, selfUserId);
                    for (Long dialogId : dialogIds) {
                        int count = dao.getReadCountForDialog(selfUserId, dialogId)
                                + dao.getContentsReadCountForDialog(selfUserId, dialogId);
                        if (count <= 0) {
                            continue;
                        }
                        int cat = classifyDialog(account, dialogId, true);
                        switch (cat) {
                            case CATEGORY_PRIVATE -> stats.privateCount += count;
                            case CATEGORY_BOT -> stats.botCount += count;
                            case CATEGORY_GROUP -> stats.groupCount += count;
                            case CATEGORY_CHANNEL -> stats.channelCount += count;
                            default -> stats.unknownCount += count;
                        }
                    }
                    stats.lastSeenCount = dao.getLastSeenCount();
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
            try {
                SpyDao dao = AyuData.getSpyDao();
                if (dao != null) {
                    Set<Long> dialogIds = collectDialogIds(dao, selfUserId);
                    for (Long dialogId : dialogIds) {
                        if (classifyDialog(account, dialogId, true) != category) {
                            continue;
                        }
                        int count = dao.getReadCountForDialog(selfUserId, dialogId)
                                + dao.getContentsReadCountForDialog(selfUserId, dialogId);
                        dao.deleteForDialog(selfUserId, dialogId);
                        dao.deleteContentsForDialog(selfUserId, dialogId);
                        removed += count;
                    }
                }
            } catch (Throwable e) {
                FileLog.e("XMods Spy clearCategoryAsync", e);
            }
            final int totalRemoved = removed;
            if (callback != null) {
                AndroidUtilities.runOnUIThread(() -> callback.onDone(totalRemoved));
            }
        });
    }

    public static void clearLastSeenAsync(ClearCallback callback) {
        AyuQueues.spyQueue.postRunnable(() -> {
            int removed = 0;
            try {
                SpyDao dao = AyuData.getSpyDao();
                if (dao != null) {
                    removed = dao.getLastSeenCount();
                    dao.deleteAllLastSeen();
                }
            } catch (Throwable e) {
                FileLog.e("XMods Spy clearLastSeenAsync", e);
            }
            final int totalRemoved = removed;
            if (callback != null) {
                AndroidUtilities.runOnUIThread(() -> callback.onDone(totalRemoved));
            }
        });
    }

    public static void clearAllSpyDataAsync(ClearCallback callback) {
        AyuQueues.spyQueue.postRunnable(() -> {
            int removed = 0;
            try {
                SpyDao dao = AyuData.getSpyDao();
                if (dao != null) {
                    removed = dao.getReadCount() + dao.getContentsReadCount() + dao.getLastSeenCount();
                    dao.deleteAll();
                    dao.deleteAllContents();
                    dao.deleteAllLastSeen();
                }
            } catch (Throwable e) {
                FileLog.e("XMods Spy clearAllSpyDataAsync", e);
            }
            final int totalRemoved = removed;
            if (callback != null) {
                AndroidUtilities.runOnUIThread(() -> callback.onDone(totalRemoved));
            }
        });
    }

    private static Set<Long> collectDialogIds(SpyDao dao, long selfUserId) {
        Set<Long> dialogIds = new HashSet<>();
        List<Long> readIds = dao.getReadDialogIds(selfUserId);
        if (readIds != null) {
            dialogIds.addAll(readIds);
        }
        List<Long> contentsIds = dao.getContentsReadDialogIds(selfUserId);
        if (contentsIds != null) {
            dialogIds.addAll(contentsIds);
        }
        return dialogIds;
    }
}
