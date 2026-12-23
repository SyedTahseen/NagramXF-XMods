package tw.nekomimi.nekogram.xmods;

import android.content.Context;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_phone;
import org.telegram.tgnet.tl.TL_update;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.LaunchActivity;

import java.util.ArrayList;

public class XNoCallsHelper {

    public static boolean hideCallIcons() {
        return XModsConfig.noCallsHideIcons.Bool() && (XModsConfig.noCallsBlockPrivate.Bool() || XModsConfig.noCallsBlockGroup.Bool());
    }

    public static boolean hidePrivateCallIcons() {
        return XModsConfig.noCallsHideIcons.Bool() && XModsConfig.noCallsBlockPrivate.Bool() && !XModsConfig.noCallsAllowOutgoing.Bool();
    }

    public static boolean hideGroupCallIcons() {
        return XModsConfig.noCallsHideIcons.Bool() && XModsConfig.noCallsBlockGroup.Bool();
    }

    public static boolean shouldBlockOutgoingPrivateCall(Context context) {
        if (XModsConfig.noCallsBlockPrivate.Bool() && !XModsConfig.noCallsAllowOutgoing.Bool()) {
            showBlockedBulletin(true);
            return true;
        }
        return false;
    }

    public static boolean shouldBlockGroupCall(Context context) {
        if (XModsConfig.noCallsBlockGroup.Bool()) {
            showBlockedBulletin(false);
            return true;
        }
        return false;
    }

    public static boolean shouldCancelRequest(TLObject request) {
        if (request == null) {
            return false;
        }
        if (XModsConfig.noCallsBlockPrivate.Bool()) {
            if (request instanceof TL_phone.acceptCall
                    || request instanceof TL_phone.receivedCall) {
                return true;
            }
            if (request instanceof TL_phone.requestCall
                    || request instanceof TL_phone.confirmCall
                    || request instanceof TL_phone.discardCall
                    || request instanceof TL_phone.setCallRating
                    || request instanceof TL_phone.saveCallDebug
                    || request instanceof TL_phone.saveCallLog
                    || request instanceof TL_phone.sendSignalingData
                    || request instanceof TL_phone.getCallConfig) {
                if (!XModsConfig.noCallsAllowOutgoing.Bool()) {
                    if (request instanceof TL_phone.requestCall) {
                        showBlockedBulletin(true);
                    }
                    return true;
                }
                return false;
            }
        }
        if (XModsConfig.noCallsBlockGroup.Bool()) {
            if (request instanceof TL_phone.createGroupCall
                    || request instanceof TL_phone.joinGroupCall
                    || request instanceof TL_phone.joinGroupCallPresentation
                    || request instanceof TL_phone.leaveGroupCallPresentation
                    || request instanceof TL_phone.createConferenceCall
                    || request instanceof TL_phone.getGroupCall
                    || request instanceof TL_phone.getGroupCallJoinAs
                    || request instanceof TL_phone.getGroupParticipants
                    || request instanceof TL_phone.getGroupCallStreamChannels
                    || request instanceof TL_phone.getGroupCallStreamRtmpUrl
                    || request instanceof TL_phone.startScheduledGroupCall
                    || request instanceof TL_phone.toggleGroupCallStartSubscription
                    || request instanceof TL_phone.exportGroupCallInvite
                    || request instanceof TL_phone.checkGroupCall
                    || request instanceof TL_phone.inviteConferenceCallParticipant
                    || request instanceof TL_phone.deleteConferenceCallParticipants) {
                if (request instanceof TL_phone.createGroupCall
                        || request instanceof TL_phone.joinGroupCall
                        || request instanceof TL_phone.createConferenceCall) {
                    showBlockedBulletin(false);
                }
                return true;
            }
        }
        return false;
    }

    public static boolean shouldDropUpdate(TLRPC.Update update) {
        if (update == null) {
            return false;
        }
        if (XModsConfig.noCallsBlockPrivate.Bool()) {
            if (XModsConfig.noCallsAllowOutgoing.Bool()) {
                if (update instanceof TL_update.TL_updatePhoneCall call && call.phone_call instanceof TL_phone.phoneCallRequested) {
                    return true;
                }
            } else if (update instanceof TL_update.TL_updatePhoneCall
                    || update instanceof TL_update.TL_updatePhoneCallSignalingData) {
                return true;
            }
        }
        if (XModsConfig.noCallsBlockGroup.Bool()) {
            if (update instanceof TL_update.TL_updateGroupCall
                    || update instanceof TL_update.TL_updateGroupCallConnection
                    || update instanceof TL_update.TL_updateGroupCallParticipants
                    || update instanceof TL_update.TL_updateGroupCallChainBlocks
                    || update instanceof TL_update.TL_updateGroupCallMessage
                    || update instanceof TL_update.TL_updateGroupCallEncryptedMessage) {
                return true;
            }
        }
        return false;
    }

    public static void sanitizeResponse(TLObject response) {
        if (!hideCallIcons() || response == null) {
            return;
        }
        if (response instanceof TLRPC.TL_users_userFull userFullResp) {
            stripUserFull(userFullResp.full_user);
            stripChatList(userFullResp.chats);
        } else if (response instanceof TLRPC.TL_messages_chatFull chatFullResp) {
            stripChatFull(chatFullResp.full_chat);
            stripChatList(chatFullResp.chats);
        } else if (response instanceof TLRPC.UserFull userFull) {
            stripUserFull(userFull);
        } else if (response instanceof TLRPC.ChatFull chatFull) {
            stripChatFull(chatFull);
        } else if (response instanceof TLRPC.Chat chat) {
            stripChat(chat);
        }
    }

    public static void stripUserFull(TLRPC.UserFull userFull) {
        if (userFull != null && hidePrivateCallIcons()) {
            userFull.phone_calls_available = false;
            userFull.video_calls_available = false;
        }
    }

    public static void stripChat(TLRPC.Chat chat) {
        if (chat != null && hideGroupCallIcons()) {
            chat.call_active = false;
            chat.call_not_empty = false;
        }
    }

    public static void stripChatFull(TLRPC.ChatFull chatFull) {
        if (chatFull != null && hideGroupCallIcons()) {
            chatFull.call = null;
            chatFull.groupcall_default_join_as = null;
        }
    }

    private static void stripChatList(ArrayList<TLRPC.Chat> chats) {
        if (chats != null && hideGroupCallIcons()) {
            for (int i = 0; i < chats.size(); i++) {
                stripChat(chats.get(i));
            }
        }
    }

    private static void showBlockedBulletin(boolean privateCall) {
        if (!XModsConfig.noCallsShowBulletin.Bool()) {
            return;
        }
        AndroidUtilities.runOnUIThread(() -> {
            BaseFragment last = LaunchActivity.getLastFragment();
            if (last != null) {
                String msg = LocaleController.getString(privateCall ? R.string.XModsCallBlockedPrivate : R.string.XModsCallBlockedGroup);
                BulletinFactory.of(last).createSimpleBulletin(R.raw.info, msg).show();
            }
        });
    }
}
