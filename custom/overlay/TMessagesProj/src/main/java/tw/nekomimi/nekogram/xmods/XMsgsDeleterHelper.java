package tw.nekomimi.nekogram.xmods;

import android.content.Context;

import com.radolyn.ayugram.AyuState;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;

import java.util.ArrayList;

public class XMsgsDeleterHelper {

    public enum Category {
        ALL(R.string.XModsDelCatAll),
        ALL_MEDIA(R.string.XModsDelCatMedia),
        VOICE(R.string.XModsDelCatVoice),
        TEXT(R.string.XModsDelCatText),
        STICKER(R.string.XModsDelCatSticker),
        VIDEO_NOTE(R.string.XModsDelCatVideoNote),
        FILE(R.string.XModsDelCatFile),
        VIDEO_GIF(R.string.XModsDelCatVideoGif);

        public final int titleRes;

        Category(int titleRes) {
            this.titleRes = titleRes;
        }
    }

    public static void showCategoryDialog(
            BaseFragment fragment,
            int currentAccount,
            long dialogId,
            long mergeDialogId,
            int replyMessageId
    ) {
        if (fragment == null) {
            return;
        }
        Context context = fragment.getParentActivity();
        if (context == null) {
            return;
        }

        Category[] categories = Category.values();
        CharSequence[] labels = new CharSequence[categories.length];
        for (int i = 0; i < categories.length; i++) {
            labels[i] = LocaleController.getString(categories[i].titleRes);
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(context, fragment.getResourceProvider());
        builder.setTitle(LocaleController.getString(R.string.XModsDeleteSelectCategory));
        builder.setItems(labels, (dialog, which) -> {
            if (which >= 0 && which < categories.length) {
                showConfirmDialog(fragment, currentAccount, dialogId, mergeDialogId, replyMessageId, categories[which]);
            }
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        fragment.showDialog(builder.create());
    }

    private static void showConfirmDialog(
            BaseFragment fragment,
            int currentAccount,
            long dialogId,
            long mergeDialogId,
            int replyMessageId,
            Category category
    ) {
        Context context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        String categoryName = LocaleController.getString(category.titleRes);
        AlertDialog.Builder builder = new AlertDialog.Builder(context, fragment.getResourceProvider());
        builder.setTitle(LocaleController.getString(R.string.XModsDeleteConfirmTitle));
        builder.setMessage(LocaleController.formatString(R.string.XModsDeleteConfirmMessage, categoryName));
        builder.setPositiveButton(LocaleController.getString(R.string.XModsDeleteBtnYes), (d, w) ->
                startDelete(fragment, currentAccount, dialogId, mergeDialogId, replyMessageId, false, category));
        builder.setNeutralButton(LocaleController.getString(R.string.XModsDeleteBtnNoAyu), (d, w) ->
                startDelete(fragment, currentAccount, dialogId, mergeDialogId, replyMessageId, true, category));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        fragment.showDialog(builder.create());
    }

    private static void startDelete(
            BaseFragment fragment,
            int currentAccount,
            long dialogId,
            long mergeDialogId,
            int replyMessageId,
            boolean skipAyuSave,
            Category category
    ) {
        BulletinFactory.of(fragment).createSimpleBulletin(
                R.raw.info,
                LocaleController.getString(R.string.XModsDeleteSearching)
        ).show();

        int before = ConnectionsManager.getInstance(currentAccount).getCurrentTime();
        Utilities.globalQueue.postRunnable(() -> {
            ArrayList<Integer> matchedIds = new ArrayList<>();
            MessagesController mc = MessagesController.getInstance(currentAccount);
            TLRPC.InputPeer peer = mc.getInputPeer(dialogId);
            TLRPC.User me = UserConfig.getInstance(currentAccount).getCurrentUser();
            TLRPC.InputPeer fromId = me != null ? MessagesController.getInputPeer(me) : null;
            boolean isMonoForum = MessagesStorage.getInstance(currentAccount).isMonoForum(dialogId);
            searchRecursive(
                    fragment, currentAccount, dialogId, replyMessageId, mergeDialogId,
                    peer, fromId, isMonoForum, before, 0, skipAyuSave, category, matchedIds
            );
        });
    }

    private static void searchRecursive(
            BaseFragment fragment,
            int currentAccount,
            long dialogId,
            int replyMessageId,
            long mergeDialogId,
            TLRPC.InputPeer peer,
            TLRPC.InputPeer fromId,
            boolean isMonoForum,
            int before,
            int offsetId,
            boolean skipAyuSave,
            Category category,
            ArrayList<Integer> matchedIds
    ) {
        TLRPC.TL_messages_search req = new TLRPC.TL_messages_search();
        req.peer = peer;
        req.limit = 100;
        req.q = "";
        req.offset_id = offsetId;
        req.filter = new TLRPC.TL_inputMessagesFilterEmpty();
        if (!isMonoForum && fromId != null) {
            req.from_id = fromId;
            req.flags |= 1;
        }
        if (replyMessageId != 0) {
            req.top_msg_id = replyMessageId;
            req.flags |= 2;
        }
        req.hash = 0;

        ConnectionsManager.getInstance(currentAccount).sendRequest(req, (response, error) -> {
            if (error != null) {
                AndroidUtilities.runOnUIThread(() -> {
                    if (fragment.getParentActivity() != null && !fragment.getParentActivity().isFinishing()) {
                        BulletinFactory.of(fragment).createErrorBulletin(
                                LocaleController.formatString(R.string.XModsDeleteError, error.text)
                        ).show();
                    }
                });
                finishBatch(fragment, currentAccount, dialogId, replyMessageId, mergeDialogId, before, skipAyuSave, category, matchedIds);
                return;
            }
            if (!(response instanceof TLRPC.messages_Messages res) || res.messages == null || res.messages.isEmpty()) {
                finishBatch(fragment, currentAccount, dialogId, replyMessageId, mergeDialogId, before, skipAyuSave, category, matchedIds);
                return;
            }

            int minId = Integer.MAX_VALUE;
            for (int i = 0; i < res.messages.size(); i++) {
                TLRPC.Message msg = res.messages.get(i);
                if (msg == null) continue;
                if (msg.id < minId) {
                    minId = msg.id;
                }
                if (!msg.out || msg.post || msg.date >= before) {
                    continue;
                }
                if (matchesCategory(msg, category)) {
                    matchedIds.add(msg.id);
                }
            }

            if (minId == Integer.MAX_VALUE || minId == offsetId) {
                finishBatch(fragment, currentAccount, dialogId, replyMessageId, mergeDialogId, before, skipAyuSave, category, matchedIds);
                return;
            }

            searchRecursive(
                    fragment, currentAccount, dialogId, replyMessageId, mergeDialogId,
                    peer, fromId, isMonoForum, before, minId, skipAyuSave, category, matchedIds
            );
        }, ConnectionsManager.RequestFlagFailOnServerErrors);
    }

    private static void finishBatch(
            BaseFragment fragment,
            int currentAccount,
            long dialogId,
            int replyMessageId,
            long mergeDialogId,
            int before,
            boolean skipAyuSave,
            Category category,
            ArrayList<Integer> matchedIds
    ) {
        final int total = matchedIds.size();
        if (total > 0) {
            AndroidUtilities.runOnUIThread(() -> {
                MessagesController mc = MessagesController.getInstance(currentAccount);
                for (int i = 0; i < total; i += 100) {
                    ArrayList<Integer> chunk = new ArrayList<>(matchedIds.subList(i, Math.min(total, i + 100)));
                    if (skipAyuSave) {
                        for (int j = 0; j < chunk.size(); j++) {
                            AyuState.permitDeleteMessage(dialogId, chunk.get(j));
                        }
                    }
                    mc.deleteMessages(chunk, null, null, dialogId, replyMessageId, true, 0);
                }
                if (fragment.getParentActivity() != null && !fragment.getParentActivity().isFinishing()) {
                    BulletinFactory.of(fragment).createSimpleBulletin(
                            R.raw.ic_delete,
                            LocaleController.formatString(R.string.XModsDeleteDone, total)
                    ).show();
                }
            });
        } else if (mergeDialogId == 0) {
            AndroidUtilities.runOnUIThread(() -> {
                if (fragment.getParentActivity() != null && !fragment.getParentActivity().isFinishing()) {
                    BulletinFactory.of(fragment).createSimpleBulletin(
                            R.raw.info,
                            LocaleController.getString(R.string.XModsDeleteNoneFound)
                    ).show();
                }
            });
        }

        if (mergeDialogId != 0) {
            Utilities.globalQueue.postRunnable(() -> {
                ArrayList<Integer> mergedIds = new ArrayList<>();
                MessagesController mc = MessagesController.getInstance(currentAccount);
                TLRPC.InputPeer peer = mc.getInputPeer(mergeDialogId);
                TLRPC.User me = UserConfig.getInstance(currentAccount).getCurrentUser();
                TLRPC.InputPeer fromId = me != null ? MessagesController.getInputPeer(me) : null;
                boolean isMonoForum = MessagesStorage.getInstance(currentAccount).isMonoForum(mergeDialogId);
                searchRecursive(
                        fragment, currentAccount, mergeDialogId, 0, 0,
                        peer, fromId, isMonoForum, before, 0, skipAyuSave, category, mergedIds
                );
            });
        }
    }

    private static boolean matchesCategory(TLRPC.Message msg, Category category) {
        if (category == Category.ALL) {
            return true;
        }
        TLRPC.MessageMedia media = msg.media;
        boolean hasRealMedia = media != null && !(media instanceof TLRPC.TL_messageMediaEmpty);
        if (category == Category.TEXT) {
            return !hasRealMedia;
        }
        if (category == Category.ALL_MEDIA) {
            return hasRealMedia;
        }
        if (!hasRealMedia || media.document == null) {
            if (category == Category.VIDEO_GIF && media != null && media.video) {
                return true;
            }
            if (category == Category.VOICE && media != null && media.voice) {
                return true;
            }
            return false;
        }

        TLRPC.Document doc = media.document;
        boolean isVoice = false;
        boolean isSticker = false;
        boolean isVideoNote = false;
        boolean isVideo = false;
        boolean isGif = false;

        if (doc.attributes != null) {
            for (int i = 0; i < doc.attributes.size(); i++) {
                TLRPC.DocumentAttribute attr = doc.attributes.get(i);
                if (attr instanceof TLRPC.TL_documentAttributeAudio audio && audio.voice) {
                    isVoice = true;
                } else if (attr instanceof TLRPC.TL_documentAttributeSticker) {
                    isSticker = true;
                } else if (attr instanceof TLRPC.TL_documentAttributeVideo vid) {
                    if (vid.round_message) {
                        isVideoNote = true;
                    } else {
                        isVideo = true;
                    }
                } else if (attr instanceof TLRPC.TL_documentAttributeAnimated) {
                    isGif = true;
                }
            }
        }
        if (doc.mime_type != null) {
            String mime = doc.mime_type.toLowerCase();
            if (mime.contains("video")) {
                isVideo = true;
            }
            if (mime.contains("gif")) {
                isGif = true;
            }
        }

        return switch (category) {
            case VOICE -> isVoice || media.voice;
            case STICKER -> isSticker;
            case VIDEO_NOTE -> isVideoNote;
            case FILE -> !isVoice && !isSticker && !isVideoNote && !isVideo && !isGif;
            case VIDEO_GIF -> !isVideoNote && (isVideo || isGif || media.video);
            default -> false;
        };
    }
}
