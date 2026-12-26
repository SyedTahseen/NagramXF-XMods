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
    public static final XConfigItem mtRoundSize = add("xmodsMTRoundSize", configTypeInt, 3);
    public static final XConfigItem mtVoiceBitrate = add("xmodsMTVoiceBitrateIndex", configTypeInt, 3);
    public static final int[] ROUND_SIZES = {240, 384, 480, 640};
    public static final int[] VOICE_BITRATES = {32, 64, 96, 128};

    public static final XConfigItem spyPrivateChats = add("xmodsSpyPrivateChats", configTypeBool, true);
    public static final XConfigItem spyBots = add("xmodsSpyBots", configTypeBool, true);
    public static final XConfigItem spyGroups = add("xmodsSpyGroups", configTypeBool, true);
    public static final XConfigItem spyChannels = add("xmodsSpyChannels", configTypeBool, true);

    public static final XConfigItem deletedDialogsHideLastMsg = add("xmodsDeletedDialogsHideLastMsg", configTypeBool, true);
    public static final XConfigItem deletedDialogsHideInForward = add("xmodsDeletedDialogsHideInForward", configTypeBool, true);
    public static final XConfigItem deletedDialogsConfirmForward = add("xmodsDeletedDialogsConfirmForward", configTypeBool, true);

    public static final XConfigItem hideAccountsEnabled = add("xmodsHideAccounts", configTypeBool, true);
    public static final XConfigItem hiddenAccountIds = add("xmodsHiddenAccountIds", configTypeString, "");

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

    public static int getRoundSize() {
        ensureLoaded();
        return ROUND_SIZES[Math.max(0, Math.min(ROUND_SIZES.length - 1, mtRoundSize.Int()))];
    }

    public static int getVoiceBitrate() {
        ensureLoaded();
        return VOICE_BITRATES[Math.max(0, Math.min(VOICE_BITRATES.length - 1, mtVoiceBitrate.Int()))] * 1000;
    }

}
