package tw.nekomimi.nekogram.xmods;

import android.text.TextUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessageChatArguments;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.DialogsActivity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import tw.nekomimi.nekogram.NekoConfig;

public class XDelayForwardHelper {

    public static final int OPTION_DELAY_FORWARD = 19901;

    private static final Set<DialogsActivity> PENDING_PICKERS = Collections.newSetFromMap(new WeakHashMap<>());

    public static void markPending(DialogsActivity picker) {
        if (picker != null) {
            PENDING_PICKERS.add(picker);
        }
    }

    public static boolean consumePending(DialogsActivity picker) {
        return picker != null && PENDING_PICKERS.remove(picker);
    }

    public static void scheduleForward(
            ChatActivity chatActivity,
            int currentAccount,
            ArrayList<MessageObject> messages,
            ArrayList<MessagesStorage.TopicKey> dids,
            CharSequence comment,
            boolean noForwardQuote,
            boolean noForwardCaption,
            boolean notify,
            int scheduleDate,
            int scheduleRepeatPeriod,
            long monoForumPeerId,
            SendMessageChatArguments sendChatArgs
    ) {
        if (chatActivity == null || messages == null || messages.isEmpty() || dids == null || dids.isEmpty()) {
            return;
        }
        final int delaySec = XModsConfig.getDelayForwardSeconds();
        final long delayMs = delaySec * 1000L;
        final int total = dids.size();
        final ArrayList<MessageObject> copyMessages = new ArrayList<>(messages);
        final ArrayList<MessagesStorage.TopicKey> copyDids = new ArrayList<>(dids);
        final String commentStr = comment != null ? comment.toString() : null;

        BulletinFactory.of(chatActivity).createSimpleBulletin(
                R.raw.forward,
                LocaleController.formatString(R.string.XModsDelayForwardScheduled, total, delaySec)
        ).show();

        for (int i = 0; i < total; i++) {
            final int index = i;
            final MessagesStorage.TopicKey topicKey = copyDids.get(i);
            AndroidUtilities.runOnUIThread(() -> {
                try {
                    long did = topicKey.dialogId;
                    MessageObject replyToTopMsg = null;
                    if (topicKey.topicId != 0) {
                        TLRPC.TL_forumTopic topic = MessagesController.getInstance(currentAccount)
                                .getTopicsController()
                                .findTopic(-did, topicKey.topicId);
                        if (topic != null && topic.top_message != 0) {
                            TLRPC.TL_message stub = new TLRPC.TL_message();
                            stub.id = (int) topicKey.topicId;
                            stub.dialog_id = did;
                            replyToTopMsg = new MessageObject(currentAccount, stub, false, false);
                        }
                    }

                    SendMessagesHelper helper = SendMessagesHelper.getInstance(currentAccount);
                    if (!TextUtils.isEmpty(commentStr) && !NekoConfig.sendCommentAfterForward.Bool()) {
                        SendMessagesHelper.SendMessageParams p = SendMessagesHelper.SendMessageParams.of(
                                commentStr, did, null, replyToTopMsg, null, true, null, null, null,
                                notify, scheduleDate, scheduleRepeatPeriod, null, false
                        );
                        p.sendMessageChatArguments = sendChatArgs;
                        p.monoForumPeer = monoForumPeerId;
                        helper.sendMessage(p);
                    }

                    helper.sendMessage(
                            copyMessages,
                            did,
                            noForwardQuote,
                            noForwardCaption,
                            notify,
                            scheduleDate,
                            scheduleRepeatPeriod,
                            replyToTopMsg,
                            -1,
                            0L,
                            monoForumPeerId,
                            null
                    );

                    if (!TextUtils.isEmpty(commentStr) && NekoConfig.sendCommentAfterForward.Bool()) {
                        SendMessagesHelper.SendMessageParams p = SendMessagesHelper.SendMessageParams.of(
                                commentStr, did, null, replyToTopMsg, null, true, null, null, null,
                                notify, scheduleDate, scheduleRepeatPeriod, null, false
                        );
                        p.sendMessageChatArguments = sendChatArgs;
                        p.monoForumPeer = monoForumPeerId;
                        helper.sendMessage(p);
                    }

                    if (index == total - 1 && chatActivity.getParentActivity() != null && !chatActivity.getParentActivity().isFinishing()) {
                        BulletinFactory.of(chatActivity).createSimpleBulletin(
                                R.raw.forward,
                                LocaleController.formatString(R.string.XModsDelayForwardDone, total)
                        ).show();
                    }
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }, i * delayMs);
        }
    }

}
