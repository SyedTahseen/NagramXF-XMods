package tw.nekomimi.nekogram.xmods;

import android.widget.Toast;
import org.telegram.messenger.ChatObject;
import com.radolyn.ayugram.controllers.AyuGhostController;
import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.media.MediaMetadataRetriever;
import android.text.TextUtils;

import org.telegram.messenger.AccountInstance;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessageChatArguments;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.VideoEditedInfo;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.utils.settings.SharedSettings;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.ChatActivityEnterView;
import org.telegram.ui.Components.ChatAttachAlert;
import org.telegram.ui.Components.ChatAttachAlertAudioLayout;
import org.telegram.ui.Components.ChatAttachAlertDocumentLayout;
import org.telegram.ui.Components.ChatAttachAlertPhotoLayout;
import org.telegram.ui.Components.ChatAttachAlertPhotoLayoutPreview;
import org.telegram.ui.Components.EditTextEmoji;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.MessageSendPreview;
import org.telegram.ui.PhotoViewer;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class XMediaTransformer {

    public static final long ROUND_CHUNK_MS = 59950L;
    public static final int SELF_DESTRUCT_TTL = Integer.MAX_VALUE;
    private static final long ROUND_MAX_BYTES = 16 * 1024 * 1024;
    private static final int ROUND_TARGET_BITRATE = 4_000_000;
    private static final long CHUNK_STAGGER_MS = 700L;

    private static final int MENU_ROUND = 19910;
    private static final int MENU_ROUND_ONCE = 19911;

    private static final ExecutorService OPEN_QUEUE = Executors.newSingleThreadExecutor();

    private static boolean pendingPhotoViewerRound;
    private static boolean pendingPhotoViewerOnce;
    private static long pendingPhotoViewerTs;

    /** One video or audio file picked by the user. */
    private static final class Item {
        String path;
        MessageObject message;
        VideoEditedInfo edits;
        MediaController.CropState crop;

        Item(String path) {
            this.path = path;
        }
    }

    /** Where to send, captured when the user picks the menu item. */
    private static final class Target {
        ChatActivity chat;
        int account;
        /** The gallery sheet the video preview was opened from. */
        ChatAttachAlert viewerAlert;
        long dialogId;
        MessageObject reply;
        MessageObject top;
        ChatActivity.ReplyQuote quote;
        SendMessageChatArguments chatArgs;
        long monoForumPeer;
        long effectId;
        boolean notify = true;
        int scheduleDate;
        int scheduleRepeatPeriod;
        int queuedParts;

        static Target of(ChatActivity chat, int account, long effectId) {
            Target target = new Target();
            target.chat = chat;
            target.account = account;
            target.dialogId = chat.getDialogId();
            target.top = chat.getThreadMessage();
            target.reply = chat.getReplyMessage() != null ? chat.getReplyMessage() : target.top;
            target.quote = chat.getReplyQuote();
            target.chatArgs = chat.getMessageChatSendParams();
            target.monoForumPeer = chat.getSendMonoForumPeerId();
            target.effectId = effectId;
            target.notify = !AyuGhostController.getInstance(account).isSendWithoutSound();
            return target;
        }

        void clearReplyPanel() {
            if (reply != null && reply != top) {
                chat.hideFieldPanel(false);
            }
        }
    }

    public static void addPhotoViewerOptions(ItemOptions options, boolean isCurrentVideo, ChatActivity chat) {
        if (options == null || !isCurrentVideo || chat == null || !XModsConfig.mediaTransformerEnabled.Bool()
                || chat.getChatMode() == ChatActivity.MODE_SCHEDULED) {
            return;
        }
        options.add(R.drawable.menu_videocall, LocaleController.getString(R.string.XModsMTSendAsRound), () -> triggerViewer(false));
        if (canSelfDestruct(chat)) {
            options.add(R.drawable.msg_secret, LocaleController.getString(R.string.XModsMTSendAsRoundBurn), () -> triggerViewer(true));
        }
    }

    private static void triggerViewer(boolean once) {
        pendingPhotoViewerRound = true;
        pendingPhotoViewerOnce = once;
        pendingPhotoViewerTs = System.currentTimeMillis();
        PhotoViewer.getInstance().xTriggerSend();
    }

    /** Items in the three dot menu shown while videos are selected in the gallery. */
    public static void addHeaderItems(ActionBarMenuItem menu) {
        menu.addSubItem(MENU_ROUND, R.drawable.menu_videocall, LocaleController.getString(R.string.XModsMTSendAsRound));
        menu.addSubItem(MENU_ROUND_ONCE, R.drawable.msg_secret, LocaleController.getString(R.string.XModsMTSendAsRoundBurn));
        hideHeaderItems(menu);
    }

    public static void hideHeaderItems(ActionBarMenuItem menu) {
        menu.hideSubItem(MENU_ROUND);
        menu.hideSubItem(MENU_ROUND_ONCE);
    }

    public static void updateHeaderItems(ActionBarMenuItem menu, HashMap<Object, Object> selected, BaseFragment fragment) {
        boolean video = false;
        for (Object value : selected.values()) {
            if (value instanceof MediaController.PhotoEntry entry && entry.isVideo) {
                video = true;
                break;
            }
        }
        if (video && fragment instanceof ChatActivity chat && XModsConfig.mediaTransformerEnabled.Bool()
                && chat.getChatMode() != ChatActivity.MODE_SCHEDULED) {
            menu.showSubItem(MENU_ROUND);
            if (canSelfDestruct(chat)) {
                menu.showSubItem(MENU_ROUND_ONCE);
            } else {
                menu.hideSubItem(MENU_ROUND_ONCE);
            }
        } else {
            hideHeaderItems(menu);
        }
    }

    public static boolean onHeaderItem(int id, ChatAttachAlert alert, ChatAttachAlertPhotoLayout photoLayout) {
        if (id != MENU_ROUND && id != MENU_ROUND_ONCE) {
            return false;
        }
        if (alert.getBaseFragment() instanceof ChatActivity chat) {
            ArrayList<Item> items = videoItems(photoLayout);
            if (!items.isEmpty()) {
                launch(chat, chat.getCurrentAccount(), items, true, id == MENU_ROUND_ONCE, 0L);
            }
        }
        return true;
    }

    private static ArrayList<Item> videoItems(ChatAttachAlertPhotoLayout photoLayout) {
        ArrayList<Item> items = new ArrayList<>();
        for (MediaController.PhotoEntry entry : collectSelectedVideos(photoLayout)) {
            Item item = new Item(entry.path);
            item.edits = entry.editedInfo;
            item.crop = entry.editedInfo != null && entry.editedInfo.cropState != null ? entry.editedInfo.cropState : entry.cropState;
            items.add(item);
        }
        return items;
    }

    public static boolean handlePhotoViewerSend(
            PhotoViewer viewer,
            java.util.List<?> imagesArrLocals,
            int currentIndex,
            VideoEditedInfo videoEditedInfo,
            ChatActivity parentChatActivity,
            int currentAccount,
            boolean notify,
            int scheduleDate,
            int scheduleRepeatPeriod
    ) {
        boolean round = pendingPhotoViewerRound && System.currentTimeMillis() - pendingPhotoViewerTs <= 10_000L;
        boolean once = pendingPhotoViewerOnce;
        pendingPhotoViewerRound = false;
        if (!round || !XModsConfig.mediaTransformerEnabled.Bool() || parentChatActivity == null
                || imagesArrLocals == null || currentIndex < 0 || currentIndex >= imagesArrLocals.size()) {
            return false;
        }
        Item item = new Item(null);
        if (videoEditedInfo != null && !TextUtils.isEmpty(videoEditedInfo.originalPath)) {
            item.path = videoEditedInfo.originalPath;
        } else if (imagesArrLocals.get(currentIndex) instanceof MediaController.PhotoEntry entry) {
            item.path = entry.path;
        }
        if (TextUtils.isEmpty(item.path)) {
            return false;
        }
        if (!sendAllowed(parentChatActivity, true)) {
            return true;
        }
        item.edits = videoEditedInfo;
        item.crop = videoEditedInfo != null ? videoEditedInfo.cropState : null;
        Target target = Target.of(parentChatActivity, currentAccount, 0L);
        target.notify = notify;
        target.scheduleDate = scheduleDate;
        target.scheduleRepeatPeriod = scheduleRepeatPeriod;
        target.viewerAlert = viewer.getParentAlert();
        // The viewer stays open underneath, so Cancel returns to it
        viewer.xPause();
        openRound(target, item, true, once);
        return true;
    }

    public static void populateAttachAlertOptions(
            ChatAttachAlert alert,
            ChatActivity chatActivity,
            int currentAccount,
            long dialogId,
            ItemOptions options,
            MessageSendPreview messageSendPreview,
            ChatAttachAlert.AttachAlertLayout currentAttachLayout,
            ChatAttachAlertPhotoLayout photoLayout,
            ChatAttachAlertPhotoLayoutPreview photoPreviewLayout,
            ChatAttachAlertAudioLayout audioLayout,
            ChatAttachAlertDocumentLayout documentLayout,
            ArrayList<MessageObject> previewMessages,
            ChatActivityEnterView.SendButton writeButton,
            EditTextEmoji commentTextView,
            long effectId,
            boolean invertMedia
    ) {
        if (alert == null || chatActivity == null || options == null || !XModsConfig.mediaTransformerEnabled.Bool()
                || chatActivity.getChatMode() == ChatActivity.MODE_SCHEDULED) {
            return;
        }
        ArrayList<Item> items = new ArrayList<>();
        boolean video = true;
        if (currentAttachLayout == photoLayout || currentAttachLayout == photoPreviewLayout) {
            items.addAll(videoItems(photoLayout));
        } else if (audioLayout != null && currentAttachLayout == audioLayout) {
            video = false;
            for (MessageObject message : audioLayout.getSelected()) {
                Item item = new Item(resolveLocalAudioPath(currentAccount, message));
                item.message = message;
                items.add(item);
            }
        } else if (documentLayout != null && currentAttachLayout == documentLayout) {
            for (String path : documentLayout.selectedFilesOrder) {
                if (isVideoPath(path)) {
                    items.add(new Item(path));
                }
            }
            if (items.isEmpty()) {
                video = false;
                for (String path : documentLayout.selectedFilesOrder) {
                    if (isAudioPath(path)) {
                        items.add(new Item(path));
                    }
                }
            }
        }
        if (items.isEmpty()) {
            return;
        }
        final boolean isVideo = video;
        final int icon = isVideo ? R.drawable.menu_videocall : R.drawable.msg_voice_unmuted;
        options.add(icon, LocaleController.getString(isVideo ? R.string.XModsMTSendAsRound : R.string.XModsMTSendAsVoice), () -> {
            dismissAlertAndPreview(alert, options, messageSendPreview);
            launch(chatActivity, currentAccount, items, isVideo, false, effectId);
        });
        if (canSelfDestruct(chatActivity)) {
            options.add(R.drawable.msg_secret, LocaleController.getString(isVideo ? R.string.XModsMTSendAsRoundBurn : R.string.XModsMTSendAsVoiceBurn), () -> {
                dismissAlertAndPreview(alert, options, messageSendPreview);
                launch(chatActivity, currentAccount, items, isVideo, true, effectId);
            });
        }
    }

    private static void launch(
            ChatActivity chatActivity,
            int currentAccount,
            ArrayList<Item> items,
            boolean video,
            boolean once,
            long effectId
    ) {
        if (!sendAllowed(chatActivity, video)) {
            return;
        }
        Target target = Target.of(chatActivity, currentAccount, effectId);
        boolean edit = items.size() == 1;
        if (!edit) {
            closeHosts(target);
        }
        for (Item item : items) {
            if (video) {
                openRound(target, item, edit, once);
            } else if (!TextUtils.isEmpty(item.path) && new File(item.path).exists()) {
                openVoice(target, item.path, edit, once);
            } else if (item.message != null && item.message.getDocument() != null) {
                downloadVoice(target, item.message, edit, once);
            } else {
                showError(chatActivity, R.string.XModsMTVoiceError);
            }
        }
    }

    /** Closes the viewer and the gallery sheet once something is really being sent. */
    private static void closeHosts(Target target) {
        if (PhotoViewer.hasInstance() && PhotoViewer.getInstance().isVisible()) {
            PhotoViewer.getInstance().closePhoto(false, false);
        }
        closeSheet(target.viewerAlert);
        if (target.chat.chatAttachAlert != target.viewerAlert) {
            closeSheet(target.chat.chatAttachAlert);
        }
    }

    private static void closeSheet(ChatAttachAlert alert) {
        if (alert == null || !alert.isShowing()) {
            return;
        }
        alert.sent = true;
        ChatAttachAlertPhotoLayout photos = alert.getPhotoLayout();
        if (photos != null) {
            // An open camera would swallow the dismiss call and leave the sheet on screen
            photos.closeCamera(false);
            photos.getSelectedPhotos().clear();
            photos.getSelectedPhotosOrder().clear();
        }
        alert.dismiss(true);
        // If the normal close was ignored or never finished, remove the sheet outright
        AndroidUtilities.runOnUIThread(() -> {
            if (alert.isShowing()) {
                alert.dismissForHostRecreation();
            }
        }, 800);
    }

    /** Same limits as the chat's own record button: group rights and the recipient's privacy setting. */
    private static boolean sendAllowed(ChatActivity chat, boolean video) {
        TLRPC.Chat group = chat.getCurrentChat();
        CharSequence error = null;
        if (group != null && !(video ? ChatObject.canSendRoundVideo(group) : ChatObject.canSendVoice(group))) {
            error = LocaleController.getString(video ? R.string.GlobalAttachRoundRestricted : R.string.GlobalAttachVoiceRestricted);
        } else if (chat.getCurrentUserInfo() != null && chat.getCurrentUserInfo().voice_messages_forbidden && chat.getCurrentUser() != null) {
            error = AndroidUtilities.replaceTags(LocaleController.formatString(R.string.VoiceMessagesRestrictedByPrivacy, chat.getCurrentUser().first_name));
        }
        if (error == null) {
            return true;
        }
        // A toast stays visible above the viewer and the gallery sheet
        if (chat.getParentActivity() != null) {
            Toast.makeText(chat.getParentActivity(), error.toString(), Toast.LENGTH_LONG).show();
        }
        return false;
    }

    private static boolean canSelfDestruct(ChatActivity chatActivity) {
        TLRPC.User user = chatActivity.getCurrentUser();
        return user != null && !user.bot && !user.self && DialogObject.isUserDialog(chatActivity.getDialogId());
    }

    private static void openRound(Target target, Item item, boolean edit, boolean once) {
        // Own queue: the shared background queue can be busy with gallery work
        OPEN_QUEUE.execute(() -> {
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            try {
                retriever.setDataSource(item.path);
                int rawWidth = parseIntSafe(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH), 0);
                int rawHeight = parseIntSafe(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT), 0);
                int rotation = parseIntSafe(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION), 0);
                long duration = parseIntSafe(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION), 0);
                if (rawWidth <= 0 || rawHeight <= 0 || duration <= 0) {
                    showError(target.chat, R.string.XModsMTRoundError);
                    return;
                }
                XMediaEditor.Source source = new XMediaEditor.Source();
                source.path = item.path;
                source.video = true;
                boolean swap = rotation == 90 || rotation == 270;
                source.width = swap ? rawHeight : rawWidth;
                source.height = swap ? rawWidth : rawHeight;
                source.durationMs = duration;
                source.crop = item.crop;
                if (item.edits != null) {
                    source.startMs = item.edits.startTime > 0 ? item.edits.startTime / 1000L : -1;
                    source.endMs = item.edits.endTime > 0 ? Math.min(duration, item.edits.endTime / 1000L) : -1;
                    source.muted = item.edits.muted || item.edits.volume <= 0f;
                }
                source.once = once;
                source.allowOnce = canSelfDestruct(target.chat);
                if (edit) {
                    source.frame = retriever.getFrameAtTime(Math.max(0, source.startMs) * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                }
                AndroidUtilities.runOnUIThread(() -> {
                    XMediaEditor.Callback send = result -> {
                        closeHosts(target);
                        sendRound(target, item, source, rawWidth, rawHeight, rotation, result);
                    };
                    Activity activity = target.chat.getParentActivity();
                    if (edit && activity != null && !activity.isFinishing()) {
                        new XMediaEditor(activity, source, send).show();
                    } else if (!edit) {
                        send.send(defaults(source, once));
                    }
                });
            } catch (Exception e) {
                FileLog.e(e);
                showError(target.chat, R.string.XModsMTRoundError);
            } finally {
                try {
                    retriever.release();
                } catch (Exception ignored) {}
            }
        });
    }

    /** Result for items sent without the editor: keep their gallery edits, otherwise center crop. */
    private static XMediaEditor.Result defaults(XMediaEditor.Source source, boolean once) {
        XMediaEditor.Result result = new XMediaEditor.Result();
        result.startMs = Math.max(0, source.startMs);
        result.endMs = source.endMs > 0 ? source.endMs : source.durationMs;
        result.once = once;
        result.size = XModsConfig.getRoundSize();
        result.muted = source.muted;
        if (source.video) {
            if (source.crop != null) {
                result.crop = source.crop.clone();
            } else {
                float side = Math.min(source.width, source.height);
                result.crop = new MediaController.CropState();
                result.crop.cropPw = side / source.width;
                result.crop.cropPh = side / source.height;
            }
        }
        return result;
    }

    static int chunkCount(long lengthMs) {
        // A tail shorter than one second is dropped instead of becoming its own note.
        return (int) Math.max(1, (lengthMs - 1000 + ROUND_CHUNK_MS) / ROUND_CHUNK_MS);
    }

    private static void sendRound(Target target, Item item, XMediaEditor.Source source,
                                  int rawWidth, int rawHeight, int rotation, XMediaEditor.Result result) {
        final int size = result.size;
        final int ttl = result.once && canSelfDestruct(target.chat) ? SELF_DESTRUCT_TTL : 0;
        result.crop.transformWidth = size;
        result.crop.transformHeight = size;
        final int count = chunkCount(result.endMs - result.startMs);
        target.clearReplyPanel();
        XProgressCard card = XProgressCard.show(target.chat, target.account, R.string.XModsMTPreparingRound);
        card.watchSource(item.path);
        Utilities.globalQueue.postRunnable(() -> {
            for (int i = 0; i < count; i++) {
                long start = result.startMs + i * ROUND_CHUNK_MS;
                long end = Math.min(result.endMs, start + ROUND_CHUNK_MS);
                long length = end - start;

                VideoEditedInfo info = new VideoEditedInfo();
                if (item.edits != null) {
                    info.filterState = item.edits.filterState;
                    info.paintPath = item.edits.paintPath;
                    info.blurPath = item.edits.blurPath;
                    info.mediaEntities = item.edits.mediaEntities;
                }
                info.originalPath = item.path;
                info.originalWidth = rawWidth;
                info.originalHeight = rawHeight;
                info.rotationValue = rotation;
                info.originalDuration = source.durationMs * 1000L;
                info.startTime = start * 1000L;
                info.endTime = end * 1000L;
                info.estimatedDuration = length;
                info.resultWidth = size;
                info.resultHeight = size;
                info.framerate = 30;
                float scale = size / 480f;
                long bitrate = Math.max((long) (SharedSettings.roundVideoVideoBitrate.get() * scale * scale),
                        (long) ROUND_TARGET_BITRATE * size * size / (640 * 640));
                long cap = ROUND_MAX_BYTES * 8000L / Math.max(1000L, length) - 64_000L;
                info.bitrate = info.originalBitrate = (int) Math.max(200_000L, Math.min(bitrate, cap));
                info.estimatedSize = Math.max(1L, (info.bitrate + 64_000L) / 8 * length / 1000);
                info.roundVideo = true;
                info.xRoundMask = true;
                info.volume = result.muted ? 0f : 1f;
                info.cropState = result.crop;
                info.thumb = createThumb(item.path, start, source, result.crop);

                // prepareSendingVideo works on its own thread, so stagger parts to keep their order.
                AndroidUtilities.runOnUIThread(() -> SendMessagesHelper.prepareSendingVideo(
                        AccountInstance.getInstance(target.account), item.path, info, null, null,
                        target.dialogId, target.reply, target.top, null, target.quote, null, ttl, null,
                        target.notify, target.scheduleDate, target.scheduleRepeatPeriod, false, false, null,
                        target.chatArgs, target.effectId, 0L, target.monoForumPeer, null
                ), target.queuedParts++ * CHUNK_STAGGER_MS);
            }
        });
    }

    /** Cropped first frame, so the placeholder matches the note. Null falls back to the stock thumbnail. */
    private static Bitmap createThumb(String path, long timeMs, XMediaEditor.Source source, MediaController.CropState crop) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(path);
            Bitmap frame = retriever.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (frame == null) {
                return null;
            }
            boolean sideways = crop.transformRotation % 180 != 0;
            float width = sideways ? source.height : source.width;
            float height = sideways ? source.width : source.height;
            float side = Math.min(crop.cropPw * width, crop.cropPh * height) / Math.max(1f, crop.cropScale);
            Bitmap thumb = Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888);
            new Canvas(thumb).drawBitmap(frame, XMediaEditor.cropMatrix(frame.getWidth(), frame.getHeight(), width, height,
                    side, 0.5f - crop.cropPx, 0.5f - crop.cropPy, crop.transformRotation, crop.mirrored, 320),
                    new Paint(Paint.FILTER_BITMAP_FLAG));
            frame.recycle();
            return thumb;
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        } finally {
            try {
                retriever.release();
            } catch (Exception ignored) {}
        }
    }

    private static void openVoice(Target target, String path, boolean edit, boolean once) {
        Utilities.globalQueue.postRunnable(() -> {
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            try {
                retriever.setDataSource(path);
                long duration = parseIntSafe(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION), 0);
                if (duration <= 0) {
                    showError(target.chat, R.string.XModsMTVoiceError);
                    return;
                }
                XMediaEditor.Source source = new XMediaEditor.Source();
                source.path = path;
                source.durationMs = duration;
                source.once = once;
                source.allowOnce = canSelfDestruct(target.chat);
                AndroidUtilities.runOnUIThread(() -> {
                    XMediaEditor.Callback send = result -> {
                        closeHosts(target);
                        sendVoice(target, path, result);
                    };
                    Activity activity = target.chat.getParentActivity();
                    if (edit && activity != null && !activity.isFinishing()) {
                        new XMediaEditor(activity, source, send).show();
                    } else if (!edit) {
                        send.send(defaults(source, once));
                    }
                });
            } catch (Exception e) {
                FileLog.e(e);
                showError(target.chat, R.string.XModsMTVoiceError);
            } finally {
                try {
                    retriever.release();
                } catch (Exception ignored) {}
            }
        });
    }

    private static void sendVoice(Target target, String sourcePath, XMediaEditor.Result result) {
        MediaController mc = MediaController.getInstance();
        if (mc.isRecordingAudio()) {
            showError(target.chat, R.string.XModsMTVoiceError);
            return;
        }
        XProgressCard card = XProgressCard.show(target.chat, target.account, R.string.XModsMTCreatingVoice);
        final boolean once = result.once && canSelfDestruct(target.chat);
        target.clearReplyPanel();

        mc.xEncodeOnRecordQueue(XModsConfig.getVoiceBitrate(), () -> {
            File audioDir = FileLoader.getDirectory(FileLoader.MEDIA_DIR_AUDIO);
            audioDir.mkdirs();

            TLRPC.TL_document voice = new TLRPC.TL_document();
            voice.file_reference = new byte[0];
            voice.dc_id = Integer.MIN_VALUE;
            voice.id = SharedConfig.getLastLocalId();
            voice.user_id = UserConfig.getInstance(target.account).getClientUserId();
            voice.mime_type = "audio/ogg";
            SharedConfig.saveConfig();

            File output = new File(audioDir, System.currentTimeMillis() + "_" + FileLoader.getAttachFileName(voice));
            double duration = XAudioTools.toOpus(mc, sourcePath, output, result.startMs * 1000L, result.endMs * 1000L);
            if (duration <= 0 || output.length() == 0) {
                output.delete();
                AndroidUtilities.runOnUIThread(card::dismiss);
                showError(target.chat, R.string.XModsMTVoiceError);
                return;
            }
            voice.date = ConnectionsManager.getInstance(target.account).getCurrentTime();
            voice.size = output.length();
            TLRPC.TL_documentAttributeAudio attribute = new TLRPC.TL_documentAttributeAudio();
            attribute.voice = true;
            attribute.duration = duration;
            attribute.waveform = MediaController.getWaveform(output.getAbsolutePath());
            if (attribute.waveform != null) {
                attribute.flags |= 4;
            }
            voice.attributes.add(attribute);

            AndroidUtilities.runOnUIThread(() -> {
                SendMessagesHelper.SendMessageParams params = SendMessagesHelper.SendMessageParams.of(
                        voice, null, output.getAbsolutePath(), target.dialogId, target.reply, target.top,
                        null, null, null, null, target.notify, target.scheduleDate,
                        target.scheduleRepeatPeriod, once ? SELF_DESTRUCT_TTL : 0, null, null, false);
                params.replyQuote = target.quote;
                params.sendMessageChatArguments = target.chatArgs;
                params.monoForumPeer = target.monoForumPeer;
                params.effect_id = target.effectId;
                SendMessagesHelper.getInstance(target.account).sendMessage(params);
                card.dismiss();
            });
        });
    }

    private static void dismissAlertAndPreview(ChatAttachAlert alert, ItemOptions options, MessageSendPreview preview) {
        try {
            if (options != null) options.dismiss();
        } catch (Exception ignored) {}
        try {
            if (preview != null) preview.dismissInstant();
        } catch (Exception ignored) {}
    }

    private static void downloadVoice(Target target, MessageObject msg, boolean edit, boolean once) {
        final BaseFragment fragment = target.chat;
        final int currentAccount = target.account;
        BulletinFactory.of(fragment).createSimpleBulletin(
                R.raw.info,
                LocaleController.getString(R.string.XModsMTDownloadingVoice)
        ).show();

        final TLRPC.Document doc = msg.getDocument();
        final String attachName = FileLoader.getAttachFileName(doc);
        final FileLoader fl = FileLoader.getInstance(currentAccount);
        final NotificationCenter nc = NotificationCenter.getInstance(currentAccount);
        final boolean[] finished = new boolean[]{false};

        final NotificationCenter.NotificationCenterDelegate[] delegateHolder = new NotificationCenter.NotificationCenterDelegate[1];
        delegateHolder[0] = (id, account, args) -> {
            if (finished[0] || args == null || args.length == 0) {
                return;
            }
            String fileName = String.valueOf(args[0]);
            if (!attachName.equals(fileName)) {
                return;
            }
            if (id == NotificationCenter.fileLoaded) {
                finished[0] = true;
                nc.removeObserver(delegateHolder[0], NotificationCenter.fileLoaded);
                nc.removeObserver(delegateHolder[0], NotificationCenter.fileLoadFailed);
                File path = fl.getPathToMessage(msg.messageOwner);
                if (path != null && path.exists()) {
                    openVoice(target, path.getAbsolutePath(), edit, once);
                } else {
                    showError(fragment, R.string.XModsMTVoiceError);
                }
            } else if (id == NotificationCenter.fileLoadFailed) {
                finished[0] = true;
                nc.removeObserver(delegateHolder[0], NotificationCenter.fileLoaded);
                nc.removeObserver(delegateHolder[0], NotificationCenter.fileLoadFailed);
                showError(fragment, R.string.XModsMTVoiceError);
            }
        };

        nc.addObserver(delegateHolder[0], NotificationCenter.fileLoaded);
        nc.addObserver(delegateHolder[0], NotificationCenter.fileLoadFailed);
        fl.loadFile(doc, msg, FileLoader.PRIORITY_HIGH, 0);

        AndroidUtilities.runOnUIThread(() -> {
            if (!finished[0]) {
                finished[0] = true;
                nc.removeObserver(delegateHolder[0], NotificationCenter.fileLoaded);
                nc.removeObserver(delegateHolder[0], NotificationCenter.fileLoadFailed);
                showError(fragment, R.string.XModsMTDownloadTimeout);
            }
        }, 120_000L);
    }

    private static ArrayList<MediaController.PhotoEntry> collectSelectedVideos(ChatAttachAlertPhotoLayout photoLayout) {
        ArrayList<MediaController.PhotoEntry> result = new ArrayList<>();
        if (photoLayout == null) {
            return result;
        }
        HashMap<Object, Object> selected = photoLayout.getSelectedPhotos();
        ArrayList<Object> order = photoLayout.getSelectedPhotosOrder();
        if (selected == null || order == null || selected.isEmpty()) {
            return result;
        }
        for (int i = 0; i < order.size(); i++) {
            Object item = selected.get(order.get(i));
            if (item instanceof MediaController.PhotoEntry entry && entry.isVideo && !TextUtils.isEmpty(entry.path)) {
                result.add(entry);
            }
        }
        return result;
    }

    private static String resolveLocalAudioPath(int currentAccount, MessageObject msg) {
        if (msg == null || msg.messageOwner == null) {
            return null;
        }
        if (!TextUtils.isEmpty(msg.messageOwner.attachPath)) {
            File f = new File(msg.messageOwner.attachPath);
            if (f.exists()) {
                return f.getAbsolutePath();
            }
        }
        File f = FileLoader.getInstance(currentAccount).getPathToMessage(msg.messageOwner);
        if (f != null && f.exists()) {
            return f.getAbsolutePath();
        }
        return null;
    }

    private static boolean isVideoPath(String path) {
        if (TextUtils.isEmpty(path)) return false;
        String lower = path.toLowerCase(Locale.ROOT);
        return lower.endsWith(".mp4") || lower.endsWith(".mov") || lower.endsWith(".mkv")
                || lower.endsWith(".webm") || lower.endsWith(".3gp") || lower.endsWith(".m4v");
    }

    private static boolean isAudioPath(String path) {
        if (TextUtils.isEmpty(path)) return false;
        String lower = path.toLowerCase(Locale.ROOT);
        return lower.endsWith(".mp3") || lower.endsWith(".m4a") || lower.endsWith(".aac")
                || lower.endsWith(".ogg") || lower.endsWith(".opus") || lower.endsWith(".wav")
                || lower.endsWith(".flac");
    }

    private static void showError(BaseFragment fragment, int msgRes) {
        AndroidUtilities.runOnUIThread(() -> {
            if (fragment != null && fragment.getParentActivity() != null && !fragment.getParentActivity().isFinishing()) {
                BulletinFactory.of(fragment).createErrorBulletin(LocaleController.getString(msgRes)).show();
            }
        });
    }

    private static int parseIntSafe(String s, int def) {
        if (TextUtils.isEmpty(s)) return def;
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception ignored) {
            return def;
        }
    }
}
