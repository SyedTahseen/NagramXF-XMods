package tw.nekomimi.nekogram.xmods;

import android.content.Context;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;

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

    public static String getTitle(int category) {
        return LocaleController.getString(Category.values()[category].titleRes);
    }

    public static boolean matches(TLRPC.Message msg, int category) {
        return matchesCategory(msg, Category.values()[category]);
    }

    public static void pickCategory(Context context, Theme.ResourcesProvider resourcesProvider, Utilities.Callback<Integer> callback) {
        CharSequence[] labels = new CharSequence[Category.values().length];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = getTitle(i);
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(context, resourcesProvider);
        builder.setTitle(LocaleController.getString(R.string.XModsDeleteSelectCategory));
        builder.setItems(labels, (dialog, which) -> callback.run(which));
        builder.show();
    }

    private static boolean matchesCategory(TLRPC.Message msg, Category category) {
        if (category == Category.ALL) {
            return true;
        }
        TLRPC.MessageMedia media = msg.media;
        boolean hasRealMedia = media != null && !(media instanceof TLRPC.TL_messageMediaEmpty)
                && !(media instanceof TLRPC.TL_messageMediaWebPage);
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
