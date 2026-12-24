package tw.nekomimi.nekogram.xmods;

import android.text.TextUtils;

import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

public class XUserInfoSaver {

    private static final String FILE_NAME = "xmods_user_info.dat";
    private static final Object LOCK = new Object();
    private static final Object FILE_LOCK = new Object();
    private static Map<String, JSONObject> cache;
    private static boolean savePending;

    private static File getStorageFile() {
        return new File(ApplicationLoader.getFilesDirFixed(), FILE_NAME);
    }

    private static void ensureLoaded() {
        if (cache != null) {
            return;
        }
        cache = new LinkedHashMap<>();
        File file = getStorageFile();
        if (!file.exists()) {
            return;
        }
        try (FileInputStream fis = new FileInputStream(file)) {
            byte[] raw = readAllBytes(fis);
            JSONObject root = decodeJson(raw);
            if (root != null) {
                loadIntoMap(root, cache);
                if (sanitizeMap(cache)) {
                    scheduleSaveLocked();
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    // Must be called while holding LOCK. Several changes in a row share one write.
    private static void scheduleSaveLocked() {
        if (!savePending) {
            savePending = true;
            Utilities.globalQueue.postRunnable(XUserInfoSaver::writeToDisk);
        }
    }

    private static void writeToDisk() {
        synchronized (FILE_LOCK) {
            try {
                String json;
                synchronized (LOCK) {
                    savePending = false;
                    JSONObject root = new JSONObject();
                    for (Map.Entry<String, JSONObject> entry : cache.entrySet()) {
                        root.put(entry.getKey(), entry.getValue());
                    }
                    json = root.toString();
                }
                File file = getStorageFile();
                File tmp = new File(file.getParentFile(), FILE_NAME + ".tmp");
                byte[] encoded = compressZlib(json.getBytes(StandardCharsets.UTF_8));
                try (FileOutputStream fos = new FileOutputStream(tmp)) {
                    fos.write(encoded);
                    fos.flush();
                }
                if (!tmp.renameTo(file)) {
                    try (FileOutputStream fos = new FileOutputStream(file)) {
                        fos.write(encoded);
                        fos.flush();
                    }
                    tmp.delete();
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
    }

    private static boolean sameSavedFields(JSONObject a, JSONObject b) {
        return TextUtils.equals(optNullableString(a, "registration_month"), optNullableString(b, "registration_month"))
                && TextUtils.equals(optNullableString(a, "phone_country"), optNullableString(b, "phone_country"))
                && a.optInt("name_change_date", 0) == b.optInt("name_change_date", 0)
                && a.optInt("photo_change_date", 0) == b.optInt("photo_change_date", 0);
    }

    public static TLRPC.PeerSettings onSavePeerSettings(long dialogId, TLRPC.PeerSettings settings) {
        if (settings == null || !XModsConfig.userInfoSaverEnabled.Bool()) {
            return settings;
        }
        synchronized (LOCK) {
            ensureLoaded();
            String key = String.valueOf(dialogId);
            JSONObject prev = cache.get(key);
            JSONObject cur = toJson(settings);
            if (prev != null) {
                mergePreciousString(cur, prev, "registration_month");
                mergePreciousString(cur, prev, "phone_country");
                mergePreciousInt(cur, prev, "name_change_date");
                mergePreciousInt(cur, prev, "photo_change_date");
            }
            boolean changed = prev != null
                    ? !sameSavedFields(prev, cur)
                    : !sameSavedFields(new JSONObject(), cur);
            if (changed) {
                cache.put(key, cur);
                scheduleSaveLocked();
            }
            applyPreciousFields(settings, cur);
            return settings;
        }
    }

    public static TLRPC.PeerSettings onGetPeerSettings(long dialogId, TLRPC.PeerSettings current) {
        if (!XModsConfig.userInfoSaverEnabled.Bool()) {
            return current;
        }
        if (current != null && !isInvalidString(current.phone_country)) {
            return current;
        }
        synchronized (LOCK) {
            ensureLoaded();
            JSONObject saved = cache.get(String.valueOf(dialogId));
            if (saved == null) {
                return current;
            }
            sanitizeObject(saved);
            if (current != null) {
                sanitizePeerSettings(current);
                applyPreciousFields(current, saved);
                return current;
            }
            return fromJson(saved);
        }
    }

    public static int getSavedCount() {
        synchronized (LOCK) {
            ensureLoaded();
            return cache.size();
        }
    }

    public static void clearAll() {
        synchronized (FILE_LOCK) {
            synchronized (LOCK) {
                cache = new LinkedHashMap<>();
                File file = getStorageFile();
                if (file.exists()) {
                    file.delete();
                }
            }
        }
    }

    public static int exportBackup(OutputStream out) throws IOException {
        synchronized (LOCK) {
            ensureLoaded();
            JSONObject root = new JSONObject();
            try {
                for (Map.Entry<String, JSONObject> entry : cache.entrySet()) {
                    root.put(entry.getKey(), entry.getValue());
                }
            } catch (Exception e) {
                throw new IOException(e);
            }
            byte[] compressed = compressZlib(root.toString().getBytes(StandardCharsets.UTF_8));
            out.write(compressed);
            out.flush();
            return cache.size();
        }
    }

    public static int[] importBackup(InputStream in) throws IOException {
        byte[] raw = readAllBytes(in);
        JSONObject root = decodeJson(raw);
        if (root == null) {
            throw new IOException("Invalid backup format");
        }
        synchronized (LOCK) {
            ensureLoaded();
            int imported = 0;
            Iterator<String> keys = root.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                JSONObject obj = root.optJSONObject(key);
                if (obj != null) {
                    sanitizeObject(obj);
                    JSONObject existing = cache.get(key);
                    if (existing != null) {
                        sanitizeObject(existing);
                        mergePreciousString(obj, existing, "registration_month");
                        mergePreciousString(obj, existing, "phone_country");
                        mergePreciousInt(obj, existing, "name_change_date");
                        mergePreciousInt(obj, existing, "photo_change_date");
                    }
                    cache.put(key, obj);
                    imported++;
                }
            }
            scheduleSaveLocked();
            return new int[]{imported, cache.size()};
        }
    }

    private static boolean isInvalidString(String value) {
        return TextUtils.isEmpty(value) || "null".equalsIgnoreCase(value.trim());
    }

    private static String optNullableString(JSONObject obj, String key) {
        if (obj == null || !obj.has(key) || obj.isNull(key)) {
            return null;
        }
        String val = obj.optString(key, null);
        return isInvalidString(val) ? null : val;
    }

    private static final String[] NULLABLE_STRING_KEYS = new String[]{
            "request_chat_title",
            "business_bot_manage_url",
            "registration_month",
            "phone_country"
    };

    private static boolean sanitizeObject(JSONObject obj) {
        if (obj == null) {
            return false;
        }
        boolean changed = false;
        for (String key : NULLABLE_STRING_KEYS) {
            if (obj.has(key) && optNullableString(obj, key) == null) {
                obj.remove(key);
                changed = true;
            }
        }
        return changed;
    }

    private static boolean sanitizeMap(Map<String, JSONObject> map) {
        boolean changed = false;
        for (JSONObject obj : map.values()) {
            if (sanitizeObject(obj)) {
                changed = true;
            }
        }
        return changed;
    }

    private static void sanitizePeerSettings(TLRPC.PeerSettings target) {
        if (target == null) {
            return;
        }
        if (isInvalidString(target.registration_month)) {
            target.registration_month = null;
        }
        if (isInvalidString(target.phone_country)) {
            target.phone_country = null;
        }
        if (isInvalidString(target.request_chat_title)) {
            target.request_chat_title = null;
        }
        if (isInvalidString(target.business_bot_manage_url)) {
            target.business_bot_manage_url = null;
        }
    }

    private static void mergePreciousString(JSONObject target, JSONObject fallback, String key) {
        String val = optNullableString(target, key);
        if (val == null) {
            String old = optNullableString(fallback, key);
            if (old != null) {
                try {
                    target.put(key, old);
                } catch (Exception ignored) {
                }
            } else if (target.has(key)) {
                target.remove(key);
            }
        }
    }

    private static void mergePreciousInt(JSONObject target, JSONObject fallback, String key) {
        if (target.optInt(key, 0) == 0) {
            int old = fallback.optInt(key, 0);
            if (old != 0) {
                try {
                    target.put(key, old);
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static void applyPreciousFields(TLRPC.PeerSettings target, JSONObject src) {
        if (target == null || src == null) {
            return;
        }
        sanitizePeerSettings(target);
        if (target.registration_month == null) {
            String v = optNullableString(src, "registration_month");
            if (v != null) target.registration_month = v;
        }
        if (target.phone_country == null) {
            String v = optNullableString(src, "phone_country");
            if (v != null) target.phone_country = v;
        }
        if (target.name_change_date == 0) {
            target.name_change_date = src.optInt("name_change_date", 0);
        }
        if (target.photo_change_date == 0) {
            target.photo_change_date = src.optInt("photo_change_date", 0);
        }
    }

    private static JSONObject toJson(TLRPC.PeerSettings s) {
        JSONObject o = new JSONObject();
        try {
            o.put("flags", s.flags);
            o.put("report_spam", s.report_spam);
            o.put("add_contact", s.add_contact);
            o.put("block_contact", s.block_contact);
            o.put("share_contact", s.share_contact);
            o.put("need_contacts_exception", s.need_contacts_exception);
            o.put("report_geo", s.report_geo);
            o.put("autoarchived", s.autoarchived);
            o.put("invite_members", s.invite_members);
            o.put("request_chat_broadcast", s.request_chat_broadcast);
            o.put("geo_distance", s.geo_distance);
            if (s.request_chat_title != null) o.put("request_chat_title", s.request_chat_title);
            o.put("request_chat_date", s.request_chat_date);
            o.put("business_bot_paused", s.business_bot_paused);
            o.put("business_bot_can_reply", s.business_bot_can_reply);
            o.put("business_bot_id", s.business_bot_id);
            if (s.business_bot_manage_url != null) o.put("business_bot_manage_url", s.business_bot_manage_url);
            o.put("charge_paid_message_stars", s.charge_paid_message_stars);
            if (s.registration_month != null) o.put("registration_month", s.registration_month);
            if (s.phone_country != null) o.put("phone_country", s.phone_country);
            o.put("name_change_date", s.name_change_date);
            o.put("photo_change_date", s.photo_change_date);
            o.put("bot_inviter_id", s.bot_inviter_id);
            o.put("bot_owner_id", s.bot_owner_id);
            o.put("spam", s.spam);
        } catch (Exception e) {
            FileLog.e(e);
        }
        return o;
    }

    private static TLRPC.TL_peerSettings fromJson(JSONObject o) {
        if (o == null) {
            return null;
        }
        TLRPC.TL_peerSettings s = new TLRPC.TL_peerSettings();
        s.registration_month = optNullableString(o, "registration_month");
        s.phone_country = optNullableString(o, "phone_country");
        s.name_change_date = o.optInt("name_change_date", 0);
        s.photo_change_date = o.optInt("photo_change_date", 0);
        if (s.registration_month == null && s.phone_country == null && s.name_change_date == 0 && s.photo_change_date == 0) {
            return null;
        }
        return s;
    }

    private static void loadIntoMap(JSONObject root, Map<String, JSONObject> dest) {
        Iterator<String> keys = root.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            JSONObject val = root.optJSONObject(key);
            if (val != null) {
                dest.put(key, val);
            }
        }
    }

    private static JSONObject decodeJson(byte[] raw) {
        if (raw == null || raw.length == 0) {
            return null;
        }
        try {
            byte[] data = raw;
            if (isZlibStream(raw)) {
                data = decompressZlib(raw);
            }
            return new JSONObject(new String(data, StandardCharsets.UTF_8));
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
    }

    private static boolean isZlibStream(byte[] raw) {
        return raw.length >= 2 && (raw[0] & 0x0F) == 8 && (((raw[0] & 0xFF) * 256 + (raw[1] & 0xFF)) % 31 == 0);
    }

    private static byte[] compressZlib(byte[] input) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (DeflaterOutputStream dos = new DeflaterOutputStream(baos, new Deflater(6))) {
            dos.write(input);
        }
        return baos.toByteArray();
    }

    private static byte[] decompressZlib(byte[] input) throws IOException {
        try (InflaterInputStream iis = new InflaterInputStream(new java.io.ByteArrayInputStream(input))) {
            return readAllBytes(iis);
        }
    }

    private static byte[] readAllBytes(InputStream is) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) != -1) {
            baos.write(buf, 0, n);
        }
        return baos.toByteArray();
    }
}
