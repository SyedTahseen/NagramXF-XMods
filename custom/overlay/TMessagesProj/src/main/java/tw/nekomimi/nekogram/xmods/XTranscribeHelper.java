package tw.nekomimi.nekogram.xmods;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.text.InputType;
import android.text.TextUtils;
import android.util.Base64;
import android.widget.EditText;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.TranscribeButton;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;

import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import tw.nekomimi.nekogram.helpers.MessageHelper;
import tw.nekomimi.nekogram.helpers.TranscribeHelper;
import tw.nekomimi.nekogram.utils.AndroidUtil;
import tw.nekomimi.nekogram.utils.HttpClient;
import xyz.nextalone.nagram.NaConfig;

public final class XTranscribeHelper {

    public static final int OPTION_MENU = 19902;

    // 0 means "leave NagramXF's own transcription setting in charge"
    private static final int OFF = 0;
    private static final int MISTRAL = 1;
    private static final int DEEPGRAM = 2;
    private static final int ASSEMBLYAI = 3;
    private static final int GEMINI_FLASH = 4;
    private static final int GEMINI_LITE = 5;
    private static final String[] NAMES = {"", "Voxtral Mini (Mistral)", "Nova 3 (Deepgram)", "Universal (AssemblyAI)", "Gemini Flash", "Gemini Flash Lite"};

    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool();
    private static final MediaType JSON = MediaType.get("application/json");

    private XTranscribeHelper() {
    }

    public static boolean isActive() {
        XModsConfig.ensureLoaded();
        int service = XModsConfig.transcribeService.Int();
        return service > OFF && service < NAMES.length;
    }

    // Same contract as TranscribeHelper.sendRequest, so the stock button handles the UI
    public static void transcribe(String path, boolean video, BiConsumer<String, Exception> callback) {
        run(XModsConfig.transcribeService.Int(), XModsConfig.transcribeFallback.Int(), path, video, callback);
    }

    private static void run(int service, int fallback, String path, boolean video, BiConsumer<String, Exception> callback) {
        EXECUTOR.submit(() -> {
            File extracted = null;
            String text = null;
            Exception error = null;
            try {
                File audio = new File(path);
                if (video) {
                    extracted = new File(path + ".m4a");
                    TranscribeHelper.extractAudio(path, extracted.getAbsolutePath());
                    audio = extracted;
                }
                try {
                    text = request(service, audio, video);
                } catch (Exception e) {
                    if (fallback <= OFF || fallback >= NAMES.length || fallback == service) {
                        throw e;
                    }
                    FileLog.e(e);
                    text = request(fallback, audio, video);
                }
                if (TextUtils.isEmpty(text)) {
                    text = "...";
                }
            } catch (Exception e) {
                FileLog.e(e);
                error = e;
            } finally {
                if (extracted != null) {
                    extracted.delete();
                }
            }
            callback.accept(text, error);
        });
    }

    private static String request(int service, File audio, boolean video) throws Exception {
        String key = key(service);
        if (TextUtils.isEmpty(key)) {
            throw new IOException(NAMES[service] + ": " + getString(R.string.XModsTrNoKey));
        }
        String mime = video ? "audio/mp4" : "audio/ogg";
        return switch (service) {
            case MISTRAL -> mistral(key, audio, mime);
            case DEEPGRAM -> deepgram(key, audio, mime);
            case ASSEMBLYAI -> assembly(key, audio);
            default -> gemini(key, audio, mime, service == GEMINI_LITE ? "gemini-flash-lite-latest" : "gemini-flash-latest");
        };
    }

    private static String key(int service) {
        if (service == MISTRAL) return XModsConfig.transcribeMistralKey.String().trim();
        if (service == DEEPGRAM) return XModsConfig.transcribeDeepgramKey.String().trim();
        if (service == ASSEMBLYAI) return XModsConfig.transcribeAssemblyKey.String().trim();
        String own = XModsConfig.transcribeGeminiKey.String().trim();
        if (own.isEmpty()) {
            own = NaConfig.INSTANCE.getTranscribeProviderGeminiApiKey().String().trim();
        }
        return own;
    }

    private static JSONObject call(Request.Builder builder) throws Exception {
        try (Response response = HttpClient.INSTANCE.getTranscribeInstance().newCall(builder.build()).execute()) {
            String body = response.body().string();
            if (!response.isSuccessful()) {
                throw new IOException(response.code() + ": " + body.substring(0, Math.min(body.length(), 400)));
            }
            return new JSONObject(body);
        }
    }

    private static String mistral(String key, File audio, String mime) throws Exception {
        boolean speakers = XModsConfig.transcribeSpeakers.Bool();
        MultipartBody.Builder body = new MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("model", "voxtral-mini-latest")
                .addFormDataPart("file", mime.endsWith("mp4") ? "audio.m4a" : "audio.ogg", RequestBody.create(audio, MediaType.get(mime)));
        if (speakers) {
            body.addFormDataPart("diarize", "true");
            body.addFormDataPart("timestamp_granularities", "segment");
        }
        JSONObject json = call(new Request.Builder().url("https://api.mistral.ai/v1/audio/transcriptions")
                .header("Authorization", "Bearer " + key).post(body.build()));
        return speakers ? label(json.optJSONArray("segments"), "speaker_id", "text", json.optString("text")) : json.optString("text").trim();
    }

    private static String deepgram(String key, File audio, String mime) throws Exception {
        boolean speakers = XModsConfig.transcribeSpeakers.Bool();
        String url = "https://api.deepgram.com/v1/listen?model=nova-3&smart_format=true&detect_language=true"
                + (speakers ? "&diarize_model=latest&utterances=true" : "");
        JSONObject results = call(new Request.Builder().url(url).header("Authorization", "Token " + key)
                .post(RequestBody.create(audio, MediaType.get(mime)))).getJSONObject("results");
        String plain = results.getJSONArray("channels").getJSONObject(0).getJSONArray("alternatives").getJSONObject(0).optString("transcript");
        return speakers ? label(results.optJSONArray("utterances"), "speaker", "transcript", plain) : plain.trim();
    }

    private static String assembly(String key, File audio) throws Exception {
        String base = "https://api.assemblyai.com/v2";
        boolean speakers = XModsConfig.transcribeSpeakers.Bool();
        String upload = call(new Request.Builder().url(base + "/upload").header("authorization", key)
                .post(RequestBody.create(audio, MediaType.get("application/octet-stream")))).getString("upload_url");
        JSONObject job = new JSONObject()
                .put("audio_url", upload)
                .put("language_detection", true)
                .put("speaker_labels", speakers)
                .put("speech_models", new JSONArray().put("universal-3-5-pro").put("universal-2"));
        String id = call(new Request.Builder().url(base + "/transcript").header("authorization", key)
                .post(RequestBody.create(job.toString(), JSON))).getString("id");
        for (int i = 0; i < 120; i++) {
            JSONObject state = call(new Request.Builder().url(base + "/transcript/" + id).header("authorization", key));
            String status = state.optString("status");
            if ("completed".equals(status)) {
                String plain = state.isNull("text") ? "" : state.optString("text");
                return speakers ? label(state.optJSONArray("utterances"), "speaker", "text", plain) : plain.trim();
            }
            if ("error".equals(status)) {
                throw new IOException(state.optString("error"));
            }
            Thread.sleep(1000);
        }
        throw new IOException(getString(R.string.XModsTrTimeout));
    }

    private static String gemini(String key, File audio, String mime, String model) throws Exception {
        String prompt = "Transcribe this audio verbatim, keeping filler words. Do not correct grammar. "
                + (XModsConfig.transcribeSpeakers.Bool() ? "If there is more than one speaker, put each turn on its own line, labelled A:, B: and so on. " : "")
                + "Return only the transcript, or ... if there is no speech.";
        JSONObject data = new JSONObject()
                .put("mimeType", mime)
                .put("data", Base64.encodeToString(Files.readAllBytes(audio.toPath()), Base64.NO_WRAP));
        JSONArray parts = new JSONArray().put(new JSONObject().put("text", prompt)).put(new JSONObject().put("inlineData", data));
        JSONObject body = new JSONObject().put("contents", new JSONArray().put(new JSONObject().put("parts", parts)));
        if (XModsConfig.transcribeThinking.Bool()) {
            body.put("generationConfig", new JSONObject().put("thinkingConfig", new JSONObject().put("thinkingLevel", "high")));
        }
        JSONObject json = call(new Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent")
                .header("x-goog-api-key", key)
                .post(RequestBody.create(body.toString(), JSON)));
        JSONArray out = json.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts");
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < out.length(); i++) {
            JSONObject part = out.getJSONObject(i);
            if (!part.optBoolean("thought")) {
                text.append(part.optString("text"));
            }
        }
        return text.toString().trim();
    }

    // Labels turns A, B, C. With a single speaker the plain transcript is returned.
    private static String label(JSONArray turns, String speakerKey, String textKey, String plain) {
        if (turns == null) {
            return plain.trim();
        }
        LinkedHashMap<String, Character> labels = new LinkedHashMap<>();
        StringBuilder out = new StringBuilder();
        String previous = null;
        for (int i = 0; i < turns.length(); i++) {
            JSONObject turn = turns.optJSONObject(i);
            if (turn == null) continue;
            String speaker = turn.optString(speakerKey);
            if (!labels.containsKey(speaker)) {
                labels.put(speaker, (char) ('A' + labels.size()));
            }
            if (!speaker.equals(previous)) {
                if (out.length() > 0) out.append('\n');
                out.append(labels.get(speaker)).append(':');
                previous = speaker;
            }
            out.append(' ').append(turn.optString(textKey).trim());
        }
        return new HashSet<>(labels.values()).size() > 1 ? out.toString() : plain.trim();
    }

    // Long-press menu on a voice or round video message

    public static boolean canShowMenu(MessageObject message) {
        return message != null && message.messageOwner != null && message.isSent()
                && (message.isVoice() || message.isRoundVideo())
                && !message.isVoiceOnce() && !message.isRoundOnce()
                && !DialogObject.isEncryptedDialog(message.getDialogId());
    }

    public static void showMenu(BaseFragment fragment, MessageObject message) {
        if (fragment == null || fragment.getParentActivity() == null || !canShowMenu(message)) {
            return;
        }
        ArrayList<CharSequence> labels = new ArrayList<>();
        ArrayList<Integer> services = new ArrayList<>();
        for (int service = MISTRAL; service < NAMES.length; service++) {
            if (!key(service).isEmpty()) {
                labels.add(NAMES[service]);
                services.add(service);
            }
        }
        if (!TextUtils.isEmpty(message.messageOwner.voiceTranscription)) {
            labels.add(getString(R.string.XModsTrClear));
            services.add(OFF);
        }
        if (labels.isEmpty()) {
            BulletinFactory.of(fragment).createErrorBulletin(getString(R.string.XModsTrNoKey)).show();
            return;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider());
        builder.setTitle(getString(R.string.XModsTrTitle));
        builder.setItems(labels.toArray(new CharSequence[0]), (dialog, which) -> {
            if (services.get(which) == OFF) {
                clear(message);
            } else {
                retranscribe(fragment, message, services.get(which));
            }
        });
        fragment.showDialog(builder.create());
    }

    private static void retranscribe(BaseFragment fragment, MessageObject message, int service) {
        String path = MessageHelper.getPathToMessage(message);
        if (path == null) {
            BulletinFactory.of(fragment).createErrorBulletin(getString(R.string.PleaseDownload)).show();
            return;
        }
        BulletinFactory.of(fragment).createSimpleBulletin(R.raw.info, getString(R.string.XModsTrWorking)).show();
        run(service, OFF, path, message.isRoundVideo(), (text, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (text == null) {
                AndroidUtil.showErrorDialog(error);
                return;
            }
            long id = Utilities.random.nextLong();
            message.messageOwner.voiceTranscriptionId = id;
            message.messageOwner.voiceTranscriptionOpen = true;
            message.messageOwner.voiceTranscriptionFinal = true;
            message.messageOwner.voiceTranscriptionLocal = false;
            message.messageOwner.voiceTranscriptionWords = null;
            message.messageOwner.voiceTranscription = text;
            save(message, text);
            TranscribeButton.openVideoTranscription(message);
            TranscribeButton.finishTranscription(message, id, text);
        }));
    }

    private static void clear(MessageObject message) {
        message.messageOwner.voiceTranscription = null;
        message.messageOwner.voiceTranscriptionId = 0;
        message.messageOwner.voiceTranscriptionOpen = false;
        message.messageOwner.voiceTranscriptionFinal = false;
        message.messageOwner.voiceTranscriptionLocal = false;
        message.messageOwner.voiceTranscriptionWords = null;
        save(message, null);
        NotificationCenter.getInstance(message.currentAccount).postNotificationName(
                NotificationCenter.voiceTranscriptionUpdate, message, null, null, false, false);
    }

    private static void save(MessageObject message, String text) {
        long dialogId = DialogObject.getPeerDialogId(MessagesController.getInstance(message.currentAccount).getInputPeer(message.messageOwner.peer_id));
        MessagesStorage.getInstance(message.currentAccount).updateMessageVoiceTranscription(dialogId, message.getId(), text, message.messageOwner);
    }

    // Settings, shown as dialogs so no extra settings page is needed

    public static void showSettings(BaseFragment fragment) {
        Context context = fragment.getParentActivity();
        if (context == null) return;
        XModsConfig.ensureLoaded();
        CharSequence[] rows = {
                getString(R.string.XModsTrService) + ": " + name(XModsConfig.transcribeService.Int()),
                getString(R.string.XModsTrFallback) + ": " + name(XModsConfig.transcribeFallback.Int()),
                getString(R.string.XModsTrSpeakers) + ": " + onOff(XModsConfig.transcribeSpeakers.Bool()),
                getString(R.string.XModsTrThinking) + ": " + onOff(XModsConfig.transcribeThinking.Bool()),
                "Mistral API key" + mark(XModsConfig.transcribeMistralKey),
                "Deepgram API key" + mark(XModsConfig.transcribeDeepgramKey),
                "AssemblyAI API key" + mark(XModsConfig.transcribeAssemblyKey),
                "Gemini API key" + mark(XModsConfig.transcribeGeminiKey),
        };
        AlertDialog.Builder builder = new AlertDialog.Builder(context, fragment.getResourceProvider());
        builder.setTitle(getString(R.string.XModsTrTitle));
        builder.setItems(rows, (dialog, which) -> {
            switch (which) {
                case 0 -> pickService(fragment, XModsConfig.transcribeService, getString(R.string.XModsTrNagram));
                case 1 -> pickService(fragment, XModsConfig.transcribeFallback, getString(R.string.XModsTrNone));
                case 2 -> {
                    XModsConfig.transcribeSpeakers.setConfigBool(!XModsConfig.transcribeSpeakers.Bool());
                    showSettings(fragment);
                }
                case 3 -> {
                    XModsConfig.transcribeThinking.setConfigBool(!XModsConfig.transcribeThinking.Bool());
                    showSettings(fragment);
                }
                case 4 -> editKey(fragment, XModsConfig.transcribeMistralKey, "Mistral API key");
                case 5 -> editKey(fragment, XModsConfig.transcribeDeepgramKey, "Deepgram API key");
                case 6 -> editKey(fragment, XModsConfig.transcribeAssemblyKey, "AssemblyAI API key");
                default -> editKey(fragment, XModsConfig.transcribeGeminiKey, "Gemini API key");
            }
        });
        builder.setNegativeButton(getString(R.string.OK), null);
        fragment.showDialog(builder.create());
    }

    private static String name(int service) {
        return service > OFF && service < NAMES.length ? NAMES[service] : "-";
    }

    private static String onOff(boolean value) {
        return value ? "✓" : "✗";
    }

    private static String mark(XModsConfig.XConfigItem item) {
        return item.String().trim().isEmpty() ? "" : " ✓";
    }

    private static void pickService(BaseFragment fragment, XModsConfig.XConfigItem item, String offLabel) {
        CharSequence[] options = NAMES.clone();
        options[OFF] = offLabel;
        AlertDialog.Builder builder = new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider());
        builder.setItems(options, (dialog, which) -> {
            item.setConfigInt(which);
            showSettings(fragment);
        });
        fragment.showDialog(builder.create());
    }

    private static void editKey(BaseFragment fragment, XModsConfig.XConfigItem item, String title) {
        Context context = fragment.getParentActivity();
        EditText input = new EditText(context);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setTextColor(org.telegram.ui.ActionBar.Theme.getColor(org.telegram.ui.ActionBar.Theme.key_dialogTextBlack, fragment.getResourceProvider()));
        input.setText(item.String());
        AlertDialog.Builder builder = new AlertDialog.Builder(context, fragment.getResourceProvider());
        builder.setTitle(title);
        builder.setView(input);
        builder.setPositiveButton(getString(R.string.OK), (dialog, which) -> item.setConfigString(input.getText().toString().trim()));
        builder.setNegativeButton(getString(R.string.Cancel), null);
        fragment.showDialog(builder.create());
    }
}
