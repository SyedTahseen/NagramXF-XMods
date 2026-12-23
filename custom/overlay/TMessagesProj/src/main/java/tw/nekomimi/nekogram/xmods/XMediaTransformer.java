package tw.nekomimi.nekogram.xmods;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.text.TextUtils;

import org.telegram.messenger.AccountInstance;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.VideoEditedInfo;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ChatActivity;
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
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

public class XMediaTransformer {

    public static final int ROUND_SIZE = 640;
    public static final long ROUND_CHUNK_MS = 59950L;
    public static final int SELF_DESTRUCT_TTL = Integer.MAX_VALUE;
    private static final int PCM_FRAME_BYTES = 1920;
    private static final int VOICE_SAMPLE_RATE = 48000;

    private static final int MODE_NONE = 0;
    private static final int MODE_ROUND = 1;
    private static final int MODE_ROUND_BURN = 2;

    private static int pendingPhotoViewerMode = MODE_NONE;
    private static long pendingPhotoViewerTs = 0L;

    private static final Map<String, Integer> PENDING_ROUND_TTLS = new ConcurrentHashMap<>();
    private static final Map<String, Integer> PENDING_VOICE_TTLS = new ConcurrentHashMap<>();

    public static void addPhotoViewerOptions(ItemOptions options, boolean isCurrentVideo) {
        if (options == null || !isCurrentVideo || !XModsConfig.mediaTransformerEnabled.Bool()) {
            return;
        }
        options.add(R.drawable.menu_videocall, LocaleController.getString(R.string.XModsMTSendAsRound), () -> {
            pendingPhotoViewerMode = MODE_ROUND;
            pendingPhotoViewerTs = System.currentTimeMillis();
            PhotoViewer.getInstance().xTriggerSend();
        });
        options.add(R.drawable.msg_secret, LocaleController.getString(R.string.XModsMTSendAsRoundBurn), () -> {
            pendingPhotoViewerMode = MODE_ROUND_BURN;
            pendingPhotoViewerTs = System.currentTimeMillis();
            PhotoViewer.getInstance().xTriggerSend();
        });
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
        int mode = pendingPhotoViewerMode;
        long age = System.currentTimeMillis() - pendingPhotoViewerTs;
        pendingPhotoViewerMode = MODE_NONE;
        pendingPhotoViewerTs = 0L;

        if (mode == MODE_NONE || age > 10000L || !XModsConfig.mediaTransformerEnabled.Bool()) {
            return false;
        }
        if (parentChatActivity == null || imagesArrLocals == null || currentIndex < 0 || currentIndex >= imagesArrLocals.size()) {
            return false;
        }
        Object obj = imagesArrLocals.get(currentIndex);
        String path = null;
        if (videoEditedInfo != null && !TextUtils.isEmpty(videoEditedInfo.originalPath)) {
            path = videoEditedInfo.originalPath;
        } else if (obj instanceof MediaController.PhotoEntry entry) {
            path = entry.path;
        }
        if (TextUtils.isEmpty(path)) {
            return false;
        }
        final boolean selfDestruct = (mode == MODE_ROUND_BURN);
        if (selfDestruct && !canSelfDestruct(parentChatActivity)) {
            showError(parentChatActivity, R.string.XModsMTRoundError);
            return true;
        }
        final long dialogId = parentChatActivity.getDialogId();
        final MessageObject replyToMsg = parentChatActivity.getThreadMessage();
        final long startMs = videoEditedInfo != null && videoEditedInfo.startTime > 0 ? videoEditedInfo.startTime / 1000L : -1L;
        final long endMs = videoEditedInfo != null && videoEditedInfo.endTime > 0 ? videoEditedInfo.endTime / 1000L : -1L;
        final MediaController.CropState existingCrop = videoEditedInfo != null ? videoEditedInfo.cropState : null;

        processVideoToRound(
                parentChatActivity,
                currentAccount,
                dialogId,
                replyToMsg,
                path,
                startMs,
                endMs,
                existingCrop,
                selfDestruct,
                notify,
                scheduleDate,
                scheduleRepeatPeriod,
                0L
        );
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

        if (currentAttachLayout == photoLayout || currentAttachLayout == photoPreviewLayout) {
            ArrayList<MediaController.PhotoEntry> videos = collectSelectedVideos(photoLayout);
            if (!videos.isEmpty()) {
                options.add(R.drawable.menu_videocall, LocaleController.getString(R.string.XModsMTSendAsRound), () ->
                        launchRoundFromAttachAlert(alert, chatActivity, currentAccount, dialogId, options, messageSendPreview, photoLayout, videos, false, effectId));
                if (canSelfDestruct(chatActivity)) {
                    options.add(R.drawable.msg_secret, LocaleController.getString(R.string.XModsMTSendAsRoundBurn), () ->
                            launchRoundFromAttachAlert(alert, chatActivity, currentAccount, dialogId, options, messageSendPreview, photoLayout, videos, true, effectId));
                }
                return;
            }
        }

        if (currentAttachLayout == audioLayout && audioLayout != null) {
            ArrayList<MessageObject> audios = audioLayout.getSelected();
            if (audios != null && !audios.isEmpty()) {
                options.add(R.drawable.msg_voice_unmuted, LocaleController.getString(R.string.XModsMTSendAsVoice), () ->
                        launchVoiceFromMessages(alert, chatActivity, currentAccount, dialogId, options, messageSendPreview, audios, false, effectId));
                if (canSelfDestruct(chatActivity)) {
                    options.add(R.drawable.msg_secret, LocaleController.getString(R.string.XModsMTSendAsVoiceBurn), () ->
                            launchVoiceFromMessages(alert, chatActivity, currentAccount, dialogId, options, messageSendPreview, audios, true, effectId));
                }
                return;
            }
        }

        if (currentAttachLayout == documentLayout && documentLayout != null) {
            ArrayList<String> files = documentLayout.selectedFilesOrder;
            if (files != null && !files.isEmpty()) {
                ArrayList<String> videoPaths = new ArrayList<>();
                ArrayList<String> audioPaths = new ArrayList<>();
                for (int i = 0; i < files.size(); i++) {
                    String p = files.get(i);
                    if (isVideoPath(p)) {
                        videoPaths.add(p);
                    } else if (isAudioPath(p)) {
                        audioPaths.add(p);
                    }
                }
                if (!videoPaths.isEmpty()) {
                    options.add(R.drawable.menu_videocall, LocaleController.getString(R.string.XModsMTSendAsRound), () ->
                            launchRoundPathsFromAttachAlert(alert, chatActivity, currentAccount, dialogId, options, messageSendPreview, documentLayout, videoPaths, false, effectId));
                    if (canSelfDestruct(chatActivity)) {
                        options.add(R.drawable.msg_secret, LocaleController.getString(R.string.XModsMTSendAsRoundBurn), () ->
                                launchRoundPathsFromAttachAlert(alert, chatActivity, currentAccount, dialogId, options, messageSendPreview, documentLayout, videoPaths, true, effectId));
                    }
                } else if (!audioPaths.isEmpty()) {
                    options.add(R.drawable.msg_voice_unmuted, LocaleController.getString(R.string.XModsMTSendAsVoice), () ->
                            launchVoicePathsFromAttachAlert(alert, chatActivity, currentAccount, dialogId, options, messageSendPreview, documentLayout, audioPaths, false, effectId));
                    if (canSelfDestruct(chatActivity)) {
                        options.add(R.drawable.msg_secret, LocaleController.getString(R.string.XModsMTSendAsVoiceBurn), () ->
                                launchVoicePathsFromAttachAlert(alert, chatActivity, currentAccount, dialogId, options, messageSendPreview, documentLayout, audioPaths, true, effectId));
                    }
                }
            }
        }
    }

    private static boolean canSelfDestruct(ChatActivity chatActivity) {
        TLRPC.User user = chatActivity.getCurrentUser();
        return user != null && !user.bot && !user.self && DialogObject.isUserDialog(chatActivity.getDialogId());
    }

    public static boolean onSendMessage(int currentAccount, SendMessagesHelper.SendMessageParams params) {
        if (params == null) {
            return false;
        }
        String key = null;
        if (params.videoEditedInfo != null && !TextUtils.isEmpty(params.videoEditedInfo.originalPath)) {
            key = params.videoEditedInfo.originalPath;
        } else if (!TextUtils.isEmpty(params.path)) {
            key = params.path;
        }
        if (key != null) {
            Integer roundTtl = PENDING_ROUND_TTLS.remove(key);
            if (roundTtl != null) {
                params.ttl = roundTtl;
                if (params.videoEditedInfo != null) {
                    params.videoEditedInfo.roundVideo = true;
                }
            }
            Integer voiceTtl = PENDING_VOICE_TTLS.remove(key);
            if (voiceTtl != null) {
                params.ttl = voiceTtl;
            }
        }
        return false;
    }

    private static void launchRoundFromAttachAlert(
            ChatAttachAlert alert,
            ChatActivity chatActivity,
            int currentAccount,
            long dialogId,
            ItemOptions options,
            MessageSendPreview preview,
            ChatAttachAlertPhotoLayout photoLayout,
            ArrayList<MediaController.PhotoEntry> videos,
            boolean selfDestruct,
            long effectId
    ) {
        dismissAlertAndPreview(alert, options, preview);
        if (photoLayout != null) {
            photoLayout.getSelectedPhotos().clear();
            photoLayout.getSelectedPhotosOrder().clear();
        }
        alert.dismiss(true);

        MessageObject replyTo = chatActivity.getThreadMessage();
        for (int i = 0; i < videos.size(); i++) {
            MediaController.PhotoEntry entry = videos.get(i);
            long startMs = entry.editedInfo != null && entry.editedInfo.startTime > 0 ? entry.editedInfo.startTime / 1000L : -1L;
            long endMs = entry.editedInfo != null && entry.editedInfo.endTime > 0 ? entry.editedInfo.endTime / 1000L : -1L;
            MediaController.CropState crop = entry.editedInfo != null ? entry.editedInfo.cropState : entry.cropState;
            processVideoToRound(chatActivity, currentAccount, dialogId, replyTo, entry.path, startMs, endMs, crop, selfDestruct, true, 0, 0, effectId);
        }
    }

    private static void launchRoundPathsFromAttachAlert(
            ChatAttachAlert alert,
            ChatActivity chatActivity,
            int currentAccount,
            long dialogId,
            ItemOptions options,
            MessageSendPreview preview,
            ChatAttachAlertDocumentLayout docLayout,
            ArrayList<String> paths,
            boolean selfDestruct,
            long effectId
    ) {
        dismissAlertAndPreview(alert, options, preview);
        if (docLayout != null) {
            docLayout.selectedFilesOrder.clear();
        }
        alert.dismiss(true);

        MessageObject replyTo = chatActivity.getThreadMessage();
        for (int i = 0; i < paths.size(); i++) {
            processVideoToRound(chatActivity, currentAccount, dialogId, replyTo, paths.get(i), -1L, -1L, null, selfDestruct, true, 0, 0, effectId);
        }
    }

    private static void launchVoiceFromMessages(
            ChatAttachAlert alert,
            ChatActivity chatActivity,
            int currentAccount,
            long dialogId,
            ItemOptions options,
            MessageSendPreview preview,
            ArrayList<MessageObject> audios,
            boolean selfDestruct,
            long effectId
    ) {
        dismissAlertAndPreview(alert, options, preview);
        alert.dismiss(true);

        MessageObject replyTo = chatActivity.getThreadMessage();
        for (int i = 0; i < audios.size(); i++) {
            MessageObject msg = audios.get(i);
            String path = resolveLocalAudioPath(currentAccount, msg);
            if (!TextUtils.isEmpty(path) && new File(path).exists()) {
                convertAndSendVoice(chatActivity, currentAccount, dialogId, replyTo, path, selfDestruct, effectId);
            } else if (msg != null && msg.getDocument() != null) {
                downloadAndConvertVoice(chatActivity, currentAccount, dialogId, replyTo, msg, selfDestruct, effectId);
            }
        }
    }

    private static void launchVoicePathsFromAttachAlert(
            ChatAttachAlert alert,
            ChatActivity chatActivity,
            int currentAccount,
            long dialogId,
            ItemOptions options,
            MessageSendPreview preview,
            ChatAttachAlertDocumentLayout docLayout,
            ArrayList<String> paths,
            boolean selfDestruct,
            long effectId
    ) {
        dismissAlertAndPreview(alert, options, preview);
        if (docLayout != null) {
            docLayout.selectedFilesOrder.clear();
        }
        alert.dismiss(true);

        MessageObject replyTo = chatActivity.getThreadMessage();
        for (int i = 0; i < paths.size(); i++) {
            convertAndSendVoice(chatActivity, currentAccount, dialogId, replyTo, paths.get(i), selfDestruct, effectId);
        }
    }

    private static void dismissAlertAndPreview(ChatAttachAlert alert, ItemOptions options, MessageSendPreview preview) {
        try {
            if (options != null) options.dismiss();
        } catch (Exception ignored) {}
        try {
            if (preview != null) preview.dismissInstant();
        } catch (Exception ignored) {}
    }

    public static void processVideoToRound(
            BaseFragment fragment,
            int currentAccount,
            long dialogId,
            MessageObject replyToMsg,
            String path,
            long customStartMs,
            long customEndMs,
            MediaController.CropState existingCrop,
            boolean selfDestruct,
            boolean notify,
            int scheduleDate,
            int scheduleRepeatPeriod,
            long effectId
    ) {
        if (TextUtils.isEmpty(path) || !new File(path).exists()) {
            showError(fragment, R.string.XModsMTRoundError);
            return;
        }
        BulletinFactory.of(fragment).createSimpleBulletin(
                R.raw.info,
                LocaleController.getString(R.string.XModsMTPreparingRound)
        ).show();

        Utilities.globalQueue.postRunnable(() -> {
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            try {
                retriever.setDataSource(path);
                long durationMs = parseLongSafe(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION), 0L);
                int width = parseIntSafe(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH), 0);
                int height = parseIntSafe(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT), 0);
                int rotation = parseIntSafe(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION), 0);
                if (width <= 0 || height <= 0 || durationMs <= 0) {
                    showError(fragment, R.string.XModsMTRoundError);
                    return;
                }

                long startMs = customStartMs >= 0 ? customStartMs : 0L;
                long endMs = customEndMs > startMs ? Math.min(customEndMs, durationMs) : durationMs;
                long totalMs = Math.max(500L, endMs - startMs);

                final int chunkCount = (int) Math.max(1, Math.ceil((double) totalMs / ROUND_CHUNK_MS));
                if (chunkCount > 1) {
                    AndroidUtilities.runOnUIThread(() -> {
                        if (fragment.getParentActivity() != null && !fragment.getParentActivity().isFinishing()) {
                            BulletinFactory.of(fragment).createSimpleBulletin(
                                    R.raw.info,
                                    LocaleController.formatString(R.string.XModsMTSplittingRound, chunkCount)
                            ).show();
                        }
                    });
                }

                MediaController.CropState cropState = existingCrop != null ? existingCrop : buildAutomaticCrop(width, height, rotation);
                ArrayList<VideoEditedInfo.MediaEntity> entities = buildRoundEntities(currentAccount);

                for (int idx = 0; idx < chunkCount; idx++) {
                    long segStartMs = startMs + idx * ROUND_CHUNK_MS;
                    long segEndMs = Math.min(endMs, segStartMs + ROUND_CHUNK_MS);
                    long segDurMs = Math.max(500L, segEndMs - segStartMs);

                    VideoEditedInfo info = new VideoEditedInfo();
                    info.originalPath = path;
                    info.originalWidth = width;
                    info.originalHeight = height;
                    info.rotationValue = rotation;
                    info.resultWidth = ROUND_SIZE;
                    info.resultHeight = ROUND_SIZE;
                    info.roundVideo = true;
                    info.framerate = 30;
                    info.originalDuration = durationMs;
                    info.estimatedDuration = segDurMs;
                    info.bitrate = calculateRoundBitrate(segDurMs);
                    info.estimatedSize = Math.max(64 * 1024L, (info.bitrate / 8L) * (segDurMs / 1000L));
                    info.cropState = cropState;
                    info.mediaEntities = entities != null ? new ArrayList<>(entities) : null;

                    if (chunkCount > 1 || customStartMs >= 0 || customEndMs > 0) {
                        info.startTime = segStartMs * 1000L;
                        info.endTime = segEndMs * 1000L;
                    } else {
                        info.startTime = -1;
                        info.endTime = -1;
                    }

                    final int sendTtl = selfDestruct ? SELF_DESTRUCT_TTL : 0;
                    if (selfDestruct) {
                        PENDING_ROUND_TTLS.put(path, SELF_DESTRUCT_TTL);
                    }

                    final long postDelay = idx * 450L;
                    final VideoEditedInfo finalInfo = info;
                    AndroidUtilities.runOnUIThread(() -> {
                        if (selfDestruct) {
                            PENDING_ROUND_TTLS.put(path, SELF_DESTRUCT_TTL);
                        }
                        SendMessagesHelper.prepareSendingVideo(
                                AccountInstance.getInstance(currentAccount),
                                path,
                                finalInfo,
                                null,
                                null,
                                dialogId,
                                replyToMsg,
                                null,
                                null,
                                null,
                                null,
                                sendTtl,
                                null,
                                notify,
                                scheduleDate,
                                scheduleRepeatPeriod,
                                false,
                                false,
                                null,
                                null,
                                effectId,
                                0L
                        );
                    }, postDelay);
                }
            } catch (Exception e) {
                FileLog.e(e);
                showError(fragment, R.string.XModsMTRoundError);
            } finally {
                try {
                    retriever.release();
                } catch (Exception ignored) {}
            }
        });
    }

    public static int calculateRoundBitrate(long durationMs) {
        long sec = Math.max(1L, (durationMs + 500L) / 1000L);
        if (sec <= 38L) {
            return 1_800_000;
        }
        if (sec >= 58L) {
            return 1_150_000;
        }
        return Math.round(1_800_000f - ((sec - 38f) / 20f) * 650_000f);
    }

    private static MediaController.CropState buildAutomaticCrop(int origW, int origH, int rotation) {
        int dispW = (rotation == 90 || rotation == 270) ? origH : origW;
        int dispH = (rotation == 90 || rotation == 270) ? origW : origH;
        if (dispW <= 0 || dispH <= 0) {
            return null;
        }
        float cropPw;
        float cropPh;
        if (dispW >= dispH) {
            cropPw = (float) dispH / (float) dispW;
            cropPh = 1f;
        } else {
            cropPw = 1f;
            cropPh = (float) dispW / (float) dispH;
        }
        float maxDx = Math.max(0f, (1f - cropPw) / 2f);
        float maxDy = Math.max(0f, (1f - cropPh) / 2f);
        float normH = (XModsConfig.getCropH() - 50f) / 50f;
        float normV = (XModsConfig.getCropV() - 50f) / 50f;

        MediaController.CropState crop = new MediaController.CropState();
        crop.cropPw = cropPw;
        crop.cropPh = cropPh;
        crop.cropPx = normH * maxDx;
        crop.cropPy = normV * maxDy;
        crop.cropScale = 1f;
        crop.cropRotate = 0f;
        crop.transformWidth = ROUND_SIZE;
        crop.transformHeight = ROUND_SIZE;
        crop.transformRotation = 0;
        crop.mirrored = false;
        crop.useMatrix = null;
        return crop;
    }

    private static ArrayList<VideoEditedInfo.MediaEntity> buildRoundEntities(int currentAccount) {
        boolean blur = XModsConfig.mtBlurEnabled.Bool();
        boolean plane = XModsConfig.mtPlaneEnabled.Bool();
        boolean text = XModsConfig.mtTextEnabled.Bool();
        if (!blur && !plane && !text) {
            return null;
        }

        ArrayList<VideoEditedInfo.MediaEntity> list = new ArrayList<>();
        File cacheDir = FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE);
        cacheDir.mkdirs();

        if (blur) {
            try {
                int alphaPct = XModsConfig.getVignetteAlpha();
                if (alphaPct > 0) {
                    int baseColor = Color.parseColor(XModsConfig.getVignetteHex());
                    int alphaInt = Math.round(alphaPct * 255f / 100f);
                    int edgeColor = Color.argb(alphaInt, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor));
                    int[] colors = new int[]{0, 0, edgeColor};
                    float[] stops = new float[]{0f, 0.999375f, 1f};

                    Bitmap bmp = Bitmap.createBitmap(ROUND_SIZE, ROUND_SIZE, Bitmap.Config.ARGB_8888);
                    Canvas canvas = new Canvas(bmp);
                    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                    paint.setShader(new RadialGradient(320f, 320f, 320.1f, colors, stops, Shader.TileMode.CLAMP));
                    canvas.drawRect(0f, 0f, ROUND_SIZE, ROUND_SIZE, paint);

                    File vignetteFile = new File(cacheDir, "vna_paint_" + System.currentTimeMillis() + ".png");
                    try (FileOutputStream fos = new FileOutputStream(vignetteFile)) {
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
                    }
                    bmp.recycle();

                    VideoEditedInfo.MediaEntity e = new VideoEditedInfo.MediaEntity();
                    e.type = VideoEditedInfo.MediaEntity.TYPE_PHOTO;
                    e.subType = 16;
                    e.x = 0f;
                    e.y = 0f;
                    e.width = 1f;
                    e.height = 1f;
                    e.viewWidth = ROUND_SIZE;
                    e.viewHeight = ROUND_SIZE;
                    e.segmentedPath = vignetteFile.getAbsolutePath();
                    e.text = vignetteFile.getAbsolutePath();
                    list.add(e);
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        }

        if (plane) {
            try {
                File planeFile = new File(cacheDir, "xmods_plane_logo.json");
                if (!planeFile.exists() || planeFile.length() == 0) {
                    try (var in = ApplicationLoader.applicationContext.getResources().openRawResource(R.raw.plane_logo_plain);
                         FileOutputStream fos = new FileOutputStream(planeFile)) {
                        byte[] buf = new byte[4096];
                        int n;
                        while ((n = in.read(buf)) != -1) {
                            fos.write(buf, 0, n);
                        }
                    }
                }
                VideoEditedInfo.MediaEntity e = new VideoEditedInfo.MediaEntity();
                e.type = VideoEditedInfo.MediaEntity.TYPE_STICKER;
                e.subType = 1;
                e.x = 0f;
                e.y = 0.8365f;
                e.width = 0.1635f;
                e.height = 0.1635f;
                e.viewWidth = 128;
                e.viewHeight = 128;
                e.text = planeFile.getAbsolutePath();
                e.segmentedPath = planeFile.getAbsolutePath();
                list.add(e);
            } catch (Exception e) {
                FileLog.e(e);
            }
        }

        if (text) {
            try {
                File textFile = new File(cacheDir, "vna_text_overlay.png");
                if (!textFile.exists() || textFile.length() == 0) {
                    Bitmap src = BitmapFactory.decodeResource(ApplicationLoader.applicationContext.getResources(), R.raw.round_blur_overlay_text);
                    if (src != null) {
                        Bitmap scaled = Bitmap.createScaledBitmap(src, 155, 155, true);
                        try (FileOutputStream fos = new FileOutputStream(textFile)) {
                            scaled.compress(Bitmap.CompressFormat.PNG, 100, fos);
                        }
                        if (scaled != src) scaled.recycle();
                        src.recycle();
                    }
                }
                if (textFile.exists()) {
                    VideoEditedInfo.MediaEntity e = new VideoEditedInfo.MediaEntity();
                    e.type = VideoEditedInfo.MediaEntity.TYPE_PHOTO;
                    e.subType = 16;
                    e.x = 0.7578f;
                    e.y = 0.7578f;
                    e.width = 0.2422f;
                    e.height = 0.2422f;
                    e.viewWidth = 155;
                    e.viewHeight = 155;
                    e.text = textFile.getAbsolutePath();
                    e.segmentedPath = textFile.getAbsolutePath();
                    list.add(e);
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        }

        return list.isEmpty() ? null : list;
    }

    private static void downloadAndConvertVoice(
            BaseFragment fragment,
            int currentAccount,
            long dialogId,
            MessageObject replyToMsg,
            MessageObject msg,
            boolean selfDestruct,
            long effectId
    ) {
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
                    convertAndSendVoice(fragment, currentAccount, dialogId, replyToMsg, path.getAbsolutePath(), selfDestruct, effectId);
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

    public static void convertAndSendVoice(
            BaseFragment fragment,
            int currentAccount,
            long dialogId,
            MessageObject replyToMsg,
            String sourcePath,
            boolean selfDestruct,
            long effectId
    ) {
        if (TextUtils.isEmpty(sourcePath) || !new File(sourcePath).exists()) {
            showError(fragment, R.string.XModsMTVoiceError);
            return;
        }
        BulletinFactory.of(fragment).createSimpleBulletin(
                R.raw.info,
                LocaleController.getString(R.string.XModsMTCreatingVoice)
        ).show();

        Utilities.globalQueue.postRunnable(() -> {
            MediaController mc = MediaController.getInstance();
            File audioDir = FileLoader.getDirectory(FileLoader.MEDIA_DIR_AUDIO);
            audioDir.mkdirs();

            TLRPC.TL_document voiceDoc = new TLRPC.TL_document();
            voiceDoc.file_reference = new byte[0];
            voiceDoc.dc_id = Integer.MIN_VALUE;
            voiceDoc.id = SharedConfig.getLastLocalId();
            voiceDoc.user_id = UserConfig.getInstance(currentAccount).getClientUserId();
            voiceDoc.mime_type = "audio/ogg";
            SharedConfig.saveConfig();

            File outFile = new File(audioDir, System.currentTimeMillis() + "_" + FileLoader.getAttachFileName(voiceDoc));
            double durationSec = transcodeAudioToOggOpus(mc, sourcePath, outFile.getAbsolutePath());
            if (durationSec <= 0 || !outFile.exists() || outFile.length() == 0) {
                if (outFile.exists()) outFile.delete();
                showError(fragment, R.string.XModsMTVoiceError);
                return;
            }

            byte[] waveform = MediaController.getWaveform(outFile.getAbsolutePath());
            if (waveform == null && XModsConfig.mtVoiceWaveformEnabled.Bool()) {
                waveform = generateProceduralWaveform(63, outFile.getName().hashCode());
            }

            voiceDoc.date = ConnectionsManager.getInstance(currentAccount).getCurrentTime();
            voiceDoc.size = outFile.length();
            TLRPC.TL_documentAttributeAudio attr = new TLRPC.TL_documentAttributeAudio();
            attr.voice = true;
            attr.duration = durationSec;
            if (waveform != null) {
                attr.waveform = waveform;
                attr.flags |= 4;
            }
            voiceDoc.attributes.add(attr);

            final String outPath = outFile.getAbsolutePath();
            final int ttl = selfDestruct ? SELF_DESTRUCT_TTL : 0;
            if (selfDestruct) {
                PENDING_VOICE_TTLS.put(outPath, SELF_DESTRUCT_TTL);
            }

            AndroidUtilities.runOnUIThread(() -> {
                SendMessagesHelper.SendMessageParams params = SendMessagesHelper.SendMessageParams.of(
                        voiceDoc,
                        null,
                        outPath,
                        dialogId,
                        replyToMsg,
                        null,
                        null,
                        null,
                        null,
                        null,
                        true,
                        0,
                        0,
                        ttl,
                        null,
                        null,
                        false
                );
                params.effect_id = effectId;
                SendMessagesHelper.getInstance(currentAccount).sendMessage(params);
            });
        });
    }

    private static double transcodeAudioToOggOpus(MediaController mc, String inputPath, String outputOggPath) {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec decoder = null;
        boolean encoderStarted = false;
        try {
            extractor.setDataSource(inputPath);
            int audioTrack = -1;
            MediaFormat format = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    audioTrack = i;
                    format = f;
                    break;
                }
            }
            if (audioTrack < 0 || format == null) {
                return -1;
            }
            extractor.selectTrack(audioTrack);
            String mime = format.getString(MediaFormat.KEY_MIME);
            decoder = MediaCodec.createDecoderByType(mime);
            decoder.configure(format, null, null, 0);
            decoder.start();

            if (mc.xStartRecord(outputOggPath, VOICE_SAMPLE_RATE) == 0) {
                return -1;
            }
            encoderStarted = true;

            int srcSampleRate = format.containsKey(MediaFormat.KEY_SAMPLE_RATE) ? format.getInteger(MediaFormat.KEY_SAMPLE_RATE) : VOICE_SAMPLE_RATE;
            int srcChannels = format.containsKey(MediaFormat.KEY_CHANNEL_COUNT) ? format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 1;

            ByteBuffer opusFrameBuf = ByteBuffer.allocateDirect(PCM_FRAME_BYTES);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean sawInputEos = false;
            boolean sawOutputEos = false;
            long totalPcmSamplesOut = 0L;

            while (!sawOutputEos) {
                if (!sawInputEos) {
                    int inIdx = decoder.dequeueInputBuffer(10_000L);
                    if (inIdx >= 0) {
                        ByteBuffer inBuf = decoder.getInputBuffer(inIdx);
                        int sampleSize = extractor.readSampleData(inBuf, 0);
                        if (sampleSize < 0) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            sawInputEos = true;
                        } else {
                            long pts = extractor.getSampleTime();
                            decoder.queueInputBuffer(inIdx, 0, sampleSize, pts, 0);
                            extractor.advance();
                        }
                    }
                }

                int outIdx = decoder.dequeueOutputBuffer(info, 10_000L);
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat outFmt = decoder.getOutputFormat();
                    if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        srcSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    }
                    if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        srcChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    }
                } else if (outIdx >= 0) {
                    ByteBuffer outBuf = decoder.getOutputBuffer(outIdx);
                    if (outBuf != null && info.size > 0) {
                        outBuf.position(info.offset);
                        outBuf.limit(info.offset + info.size);
                        short[] mono48 = decodeToMono48k(outBuf, info.size, srcSampleRate, Math.max(1, srcChannels));
                        totalPcmSamplesOut += writePcmSamples(mc, opusFrameBuf, mono48);
                    }
                    decoder.releaseOutputBuffer(outIdx, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        sawOutputEos = true;
                    }
                }
            }

            if (opusFrameBuf.position() > 0) {
                while (opusFrameBuf.hasRemaining()) {
                    opusFrameBuf.put((byte) 0);
                }
                opusFrameBuf.flip();
                mc.xWriteFrame(opusFrameBuf, PCM_FRAME_BYTES);
            }

            return Math.max(0.5, totalPcmSamplesOut / (double) VOICE_SAMPLE_RATE);
        } catch (Exception e) {
            FileLog.e(e);
            return -1;
        } finally {
            if (encoderStarted) {
                try {
                    mc.xStopRecord();
                } catch (Exception ignored) {}
            }
            if (decoder != null) {
                try {
                    decoder.stop();
                } catch (Exception ignored) {}
                try {
                    decoder.release();
                } catch (Exception ignored) {}
            }
            try {
                extractor.release();
            } catch (Exception ignored) {}
        }
    }

    private static short[] decodeToMono48k(ByteBuffer buf, int byteCount, int srcRate, int channels) {
        int frames = (byteCount / 2) / channels;
        if (frames <= 0) {
            return new short[0];
        }
        short[] mono = new short[frames];
        buf.order(java.nio.ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < frames; i++) {
            int sum = 0;
            for (int c = 0; c < channels; c++) {
                sum += buf.getShort();
            }
            mono[i] = (short) (sum / channels);
        }
        if (srcRate == VOICE_SAMPLE_RATE || srcRate <= 0) {
            return mono;
        }
        int outLen = Math.max(1, (int) Math.round(frames * ((double) VOICE_SAMPLE_RATE / srcRate)));
        short[] resampled = new short[outLen];
        double ratio = (double) frames / outLen;
        for (int i = 0; i < outLen; i++) {
            double pos = i * ratio;
            int idx0 = Math.min(frames - 1, (int) pos);
            int idx1 = Math.min(frames - 1, idx0 + 1);
            double frac = pos - idx0;
            resampled[i] = (short) Math.round(mono[idx0] * (1.0 - frac) + mono[idx1] * frac);
        }
        return resampled;
    }

    private static int writePcmSamples(MediaController mc, ByteBuffer frameBuf, short[] samples) {
        frameBuf.order(java.nio.ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < samples.length; i++) {
            short s = samples[i];
            frameBuf.put((byte) (s & 0xFF));
            frameBuf.put((byte) ((s >> 8) & 0xFF));
            if (frameBuf.position() == PCM_FRAME_BYTES) {
                mc.xWriteFrame(frameBuf, PCM_FRAME_BYTES);
                frameBuf.rewind();
            }
        }
        return samples.length;
    }

    private static byte[] generateProceduralWaveform(int samplesCount, long seed) {
        Random rnd = new Random(seed);
        byte[] bars = new byte[samplesCount];
        for (int i = 0; i < samplesCount; i++) {
            bars[i] = (byte) (4 + rnd.nextInt(26));
        }
        int bitLen = samplesCount * 5;
        byte[] packed = new byte[(bitLen + 7) / 8];
        for (int i = 0; i < samplesCount; i++) {
            int val = bars[i] & 0x1F;
            int bitPos = i * 5;
            int byteIdx = bitPos / 8;
            int bitOffset = bitPos % 8;
            packed[byteIdx] |= (byte) ((val << bitOffset) & 0xFF);
            if (bitOffset > 3 && byteIdx + 1 < packed.length) {
                packed[byteIdx + 1] |= (byte) ((val >> (8 - bitOffset)) & 0xFF);
            }
        }
        return packed;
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

    private static long parseLongSafe(String s, long def) {
        if (TextUtils.isEmpty(s)) return def;
        try {
            return Long.parseLong(s.trim());
        } catch (Exception ignored) {
            return def;
        }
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
