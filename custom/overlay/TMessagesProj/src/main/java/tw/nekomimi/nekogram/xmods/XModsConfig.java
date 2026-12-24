package tw.nekomimi.nekogram.xmods;

import static tw.nekomimi.nekogram.config.ConfigItem.configTypeBool;
import static tw.nekomimi.nekogram.config.ConfigItem.configTypeFloat;
import static tw.nekomimi.nekogram.config.ConfigItem.configTypeInt;
import static tw.nekomimi.nekogram.config.ConfigItem.configTypeString;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import java.util.ArrayList;
import java.util.Locale;

import tw.nekomimi.nekogram.config.ConfigItem;

public class XModsConfig {

    private static final String PREFS_NAME = "xmods_config";
    private static final Object SYNC = new Object();
    private static SharedPreferences preferences;
    private static boolean loaded = false;
    private static final ArrayList<XConfigItem> ALL_ITEMS = new ArrayList<>();

    public static class XConfigItem extends ConfigItem {
        public XConfigItem(String key, int type, Object defaultValue) {
            super(key, type, defaultValue);
        }

        @Override
        public void saveConfig() {
            synchronized (SYNC) {
                try {
                    SharedPreferences.Editor editor = getPreferences().edit();
                    if (type == configTypeBool) {
                        editor.putBoolean(key, (boolean) value);
                    } else if (type == configTypeInt) {
                        editor.putInt(key, (int) value);
                    } else if (type == configTypeFloat) {
                        editor.putFloat(key, (Float) value);
                    } else if (type == configTypeString) {
                        editor.putString(key, value == null ? "" : value.toString());
                    }
                    editor.apply();
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
        }
    }

    public static final XConfigItem addToFolderAllTabs = add("xmodsAddToFolderAllTabs", configTypeBool, true);

    public static final XConfigItem classicStoriesHeader = add("xmodsClassicStoriesHeader", configTypeBool, true);

    public static final XConfigItem noCallsBlockPrivate = add("xmodsNoCallsBlockPrivate", configTypeBool, false);
    public static final XConfigItem noCallsBlockGroup = add("xmodsNoCallsBlockGroup", configTypeBool, false);
    public static final XConfigItem noCallsHideIcons = add("xmodsNoCallsHideIcons", configTypeBool, false);
    public static final XConfigItem noCallsAllowOutgoing = add("xmodsNoCallsAllowOutgoing", configTypeBool, false);
    public static final XConfigItem noCallsShowBulletin = add("xmodsNoCallsShowBulletin", configTypeBool, true);

    public static final XConfigItem delayForwardEnabled = add("xmodsDelayForwardEnabled", configTypeBool, true);
    public static final XConfigItem delayForwardSeconds = add("xmodsDelayForwardSeconds", configTypeInt, 5);

    public static final XConfigItem alwaysShowNameInChat = add("xmodsAlwaysShowNameInChat", configTypeBool, true);
    public static final XConfigItem contactStatusMutual = add("xmodsContactStatusMutual", configTypeBool, true);
    public static final XConfigItem contactStatusCountry = add("xmodsContactStatusCountry", configTypeBool, true);

    public static final XConfigItem msgsDeleterEnabled = add("xmodsMsgsDeleterEnabled", configTypeBool, true);

    public static final XConfigItem userInfoSaverEnabled = add("xmodsUserInfoSaverEnabled", configTypeBool, true);

    public static final XConfigItem mediaTransformerEnabled = add("xmodsMediaTransformerEnabled", configTypeBool, true);
    public static final XConfigItem mtBlurEnabled = add("xmodsMTBlurEnabled", configTypeBool, false);
    public static final XConfigItem mtPlaneEnabled = add("xmodsMTPlaneEnabled", configTypeBool, false);
    public static final XConfigItem mtTextEnabled = add("xmodsMTTextEnabled", configTypeBool, false);
    public static final XConfigItem mtVoiceWaveformEnabled = add("xmodsMTVoiceWaveformEnabled", configTypeBool, false);
    public static final XConfigItem mtVignetteColor = add("xmodsMTVignetteColor", configTypeString, "#000000");
    public static final XConfigItem mtVignetteAlpha = add("xmodsMTVignetteAlpha", configTypeInt, 25);
    public static final XConfigItem mtCropH = add("xmodsMTCropH", configTypeFloat, 50f);
    public static final XConfigItem mtCropV = add("xmodsMTCropV", configTypeFloat, 50f);

    public static final XConfigItem spyPrivateChats = add("xmodsSpyPrivateChats", configTypeBool, true);
    public static final XConfigItem spyBots = add("xmodsSpyBots", configTypeBool, true);
    public static final XConfigItem spyGroups = add("xmodsSpyGroups", configTypeBool, true);
    public static final XConfigItem spyChannels = add("xmodsSpyChannels", configTypeBool, true);

    public static final XConfigItem deletedDialogsHideLastMsg = add("xmodsDeletedDialogsHideLastMsg", configTypeBool, true);
    public static final XConfigItem deletedDialogsHideInForward = add("xmodsDeletedDialogsHideInForward", configTypeBool, true);
    public static final XConfigItem deletedDialogsConfirmForward = add("xmodsDeletedDialogsConfirmForward", configTypeBool, true);

    public static final XConfigItem transcribeService = add("xmodsTranscribeService", configTypeInt, 0);
    public static final XConfigItem transcribeFallback = add("xmodsTranscribeFallback", configTypeInt, 0);
    public static final XConfigItem transcribeSpeakers = add("xmodsTranscribeSpeakers", configTypeBool, true);
    public static final XConfigItem transcribeThinking = add("xmodsTranscribeThinking", configTypeBool, false);
    public static final XConfigItem transcribeMistralKey = add("xmodsTranscribeMistralKey", configTypeString, "");
    public static final XConfigItem transcribeDeepgramKey = add("xmodsTranscribeDeepgramKey", configTypeString, "");
    public static final XConfigItem transcribeAssemblyKey = add("xmodsTranscribeAssemblyKey", configTypeString, "");
    public static final XConfigItem transcribeGeminiKey = add("xmodsTranscribeGeminiKey", configTypeString, "");

    public static final XConfigItem displayScale = add("xmodsDisplayScale", configTypeInt, 100);

    static {
        load();
    }

    private static XConfigItem add(String key, int type, Object defaultValue) {
        XConfigItem item = new XConfigItem(key, type, defaultValue);
        ALL_ITEMS.add(item);
        return item;
    }

    public static SharedPreferences getPreferences() {
        if (preferences == null) {
            preferences = ApplicationLoader.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        }
        return preferences;
    }

    public static void ensureLoaded() {
        if (!loaded) {
            load();
        }
    }

    public static void load() {
        synchronized (SYNC) {
            if (loaded || ApplicationLoader.applicationContext == null) {
                return;
            }
            SharedPreferences prefs = getPreferences();
            for (int i = 0; i < ALL_ITEMS.size(); i++) {
                XConfigItem item = ALL_ITEMS.get(i);
                try {
                    if (item.type == configTypeBool) {
                        item.value = prefs.getBoolean(item.key, (boolean) item.defaultValue);
                    } else if (item.type == configTypeInt) {
                        item.value = prefs.getInt(item.key, (int) item.defaultValue);
                    } else if (item.type == configTypeFloat) {
                        item.value = prefs.getFloat(item.key, (Float) item.defaultValue);
                    } else if (item.type == configTypeString) {
                        item.value = prefs.getString(item.key, (String) item.defaultValue);
                    }
                } catch (ClassCastException e) {
                    item.value = item.defaultValue;
                    prefs.edit().remove(item.key).apply();
                }
            }
            loaded = true;
        }
    }

    public static void resetDefaults() {
        synchronized (SYNC) {
            try {
                getPreferences().edit().clear().apply();
                for (int i = 0; i < ALL_ITEMS.size(); i++) {
                    XConfigItem item = ALL_ITEMS.get(i);
                    item.value = item.defaultValue;
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
    }

    public static int getDelayForwardSeconds() {
        ensureLoaded();
        int val = delayForwardSeconds.Int();
        return Math.max(1, Math.min(3600, val));
    }

    public static int getVignetteAlpha() {
        ensureLoaded();
        int val = mtVignetteAlpha.Int();
        return Math.max(0, Math.min(100, val));
    }

    public static String getVignetteHex() {
        ensureLoaded();
        return sanitizeHex(mtVignetteColor.String());
    }

    public static float getCropH() {
        ensureLoaded();
        float v = mtCropH.Float();
        return Math.max(0f, Math.min(100f, v));
    }

    public static float getCropV() {
        ensureLoaded();
        float v = mtCropV.Float();
        return Math.max(0f, Math.min(100f, v));
    }

    public static String sanitizeHex(String raw) {
        if (raw == null) {
            return "#000000";
        }
        String clean = raw.trim().replace("#", "").toUpperCase(Locale.ROOT);
        if (clean.length() == 3) {
            clean = "" + clean.charAt(0) + clean.charAt(0)
                    + clean.charAt(1) + clean.charAt(1)
                    + clean.charAt(2) + clean.charAt(2);
        }
        if (clean.length() == 8) {
            clean = clean.substring(2);
        }
        if (clean.length() != 6) {
            return "#000000";
        }
        for (int i = 0; i < 6; i++) {
            char c = clean.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'A' && c <= 'F');
            if (!hex) {
                return "#000000";
            }
        }
        return "#" + clean;
    }
}
