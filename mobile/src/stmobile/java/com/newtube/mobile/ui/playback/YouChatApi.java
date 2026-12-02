package com.newtube.mobile.ui.playback;

import android.text.TextUtils;

import androidx.annotation.Nullable;

import com.liskovsoft.googlecommon.common.helpers.RetrofitOkHttpHelper;
import com.liskovsoft.googlecommon.common.locale.LocaleManager;
import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.youtubeapi.app.AppService;
import com.liskovsoft.youtubeapi.web.CookieStore;
import com.liskovsoft.youtubeapi.web.WebSession;
import com.liskovsoft.youtubeapi.web.WebSessionException;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Queries YouTube's native "Ask about this video" (Gemini / youchat) endpoint on m.youtube.com
 * using the signed-in {@link WebSession} cookies and SAPISIDHASH.
 */
public final class YouChatApi {
    private static final String ORIGIN = "https://m.youtube.com";
    private static final String CLIENT_VERSION = "2.20261125.00.00";
    private static final String USER_AGENT =
            "Mozilla/5.0 (Linux; Android 16; Pixel 10) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.0.0 Mobile Safari/537.36";
    private static final MediaType JSON_TYPE = MediaType.get("application/json; charset=utf-8");

    private YouChatApi() {}

    public static final class Session {
        public final String videoId;
        public String continuation;
        public final List<String> suggestions = new ArrayList<>();

        Session(String videoId, String continuation) {
            this.videoId = videoId;
            this.continuation = continuation;
        }
    }

    public static final class Reply {
        public final String text;
        public final String nextContinuation;

        Reply(String text, @Nullable String nextContinuation) {
            this.text = text;
            this.nextContinuation = nextContinuation;
        }
    }

    public static Session initSession(String videoId) throws IOException {
        JSONObject nextBody = new JSONObject();
        try {
            nextBody.put("videoId", videoId);
        } catch (Exception ignored) {
        }
        JSONObject nextResp = postMweb("next", nextBody, videoId);
        String token = findYouChatToken(nextResp);
        if (TextUtils.isEmpty(token)) {
            throw new IOException("Ask about this video is not available for this video.");
        }
        return new Session(videoId, token);
    }

    public static Reply ask(Session session, String userText, long playerOffsetMs) throws IOException {
        JSONObject body = new JSONObject();
        try {
            body.put("continuation", session.continuation);
            JSONObject input = new JSONObject();
            input.put("clientMessageId", "youchat-" + System.currentTimeMillis());
            input.put("playerOffsetMs", String.valueOf(Math.max(0L, playerOffsetMs)));
            input.put("userInputText", userText);
            JSONObject formData = new JSONObject();
            formData.put("inputComposerFormData", input);
            body.put("formData", formData);
        } catch (Exception ignored) {
        }

        JSONObject resp = postMweb("get_panel", body, session.videoId);
        String nextToken = findAnyContinuation(resp);
        if (!TextUtils.isEmpty(nextToken)) {
            session.continuation = nextToken;
        }

        String replyText = findCopyToClipboardText(resp);
        if (TextUtils.isEmpty(replyText)) {
            replyText = findFallbackReplyText(resp);
        }
        if (TextUtils.isEmpty(replyText)) {
            throw new IOException("No response received from YouTube Ask.");
        }
        return new Reply(replyText.trim(), nextToken);
    }

    private static JSONObject postMweb(String endpoint, JSONObject body, String videoId) throws IOException {
        CookieStore store = WebSession.getCookieStore();
        if (store == null) {
            throw new WebSessionException(WebSessionException.Kind.NOT_SIGNED_IN, "Sign in to a Web account first.");
        }
        synchronized (store) {
            String cookies = store.get(ORIGIN + "/");
            if (TextUtils.isEmpty(cookies)) {
                cookies = store.get("https://www.youtube.com/");
            }
            String auth = WebSession.authorization(cookies, System.currentTimeMillis() / 1000L, ORIGIN);
            if (auth == null || TextUtils.isEmpty(cookies)) {
                throw new WebSessionException(WebSessionException.Kind.NOT_SIGNED_IN, "Sign in to a Web account first.");
            }

            try {
                LocaleManager locale = LocaleManager.instance();
                String visitor = null;
                try {
                    visitor = AppService.instance().getVisitorData();
                } catch (Exception ignored) {
                }
                JSONObject client = new JSONObject();
                client.put("hl", locale.getLanguage());
                client.put("gl", locale.getCountry());
                client.put("clientName", "MWEB");
                client.put("clientVersion", CLIENT_VERSION);
                client.put("platform", "MOBILE");
                client.put("osName", "Android");
                client.put("osVersion", "16");
                client.put("originalUrl", ORIGIN + "/watch?v=" + videoId);
                client.put("userAgent", USER_AGENT + ",gzip(gfe)");
                if (!TextUtils.isEmpty(visitor)) {
                    client.put("visitorData", visitor);
                }
                JSONObject context = new JSONObject();
                context.put("client", client);
                body.put("context", context);

                Request.Builder req = new Request.Builder()
                        .url(ORIGIN + "/youtubei/v1/" + endpoint + "?prettyPrint=false")
                        .post(RequestBody.create(body.toString(), JSON_TYPE))
                        .header("Cookie", cookies)
                        .header("Authorization", auth)
                        .header("Origin", ORIGIN)
                        .header("X-Origin", ORIGIN)
                        .header("Referer", ORIGIN + "/watch?v=" + videoId)
                        .header("X-Goog-AuthUser", String.valueOf(WebSession.getAuthUser()))
                        .header("X-Youtube-Bootstrap-Logged-In", "true")
                        .header("X-Youtube-Client-Name", "2")
                        .header("X-Youtube-Client-Version", CLIENT_VERSION)
                        .header("User-Agent", USER_AGENT);
                if (!TextUtils.isEmpty(visitor)) {
                    req.header("X-Goog-Visitor-Id", visitor);
                }
                Account sel = MediaServiceManager.instance().getSelectedAccount();
                if (sel instanceof com.liskovsoft.googlecommon.service.oauth.YouTubeAccount) {
                    String pageId = ((com.liskovsoft.googlecommon.service.oauth.YouTubeAccount) sel).getPageIdToken();
                    if (!TextUtils.isEmpty(pageId)) {
                        req.header("X-Goog-PageId", pageId);
                    }
                }

                try (Response response = RetrofitOkHttpHelper.getClient().newCall(req.build()).execute()) {
                    for (String setCookie : response.headers("Set-Cookie")) {
                        store.put(ORIGIN + "/", setCookie);
                    }
                    if (response.code() == 401 || response.code() == 403) {
                        throw new WebSessionException(WebSessionException.Kind.REJECTED, "Web sign-in rejected.");
                    }
                    if (!response.isSuccessful()) {
                        throw new IOException("YouTube returned HTTP " + response.code());
                    }
                    String raw = response.body() != null ? response.body().string() : "";
                    return new JSONObject(raw);
                }
            } catch (WebSessionException e) {
                throw e;
            } catch (IOException e) {
                throw e;
            } catch (Exception e) {
                throw new IOException("Failed to query YouTube Ask.", e);
            }
        }
    }

    @Nullable
    private static String findYouChatToken(@Nullable Object node) {
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            // Direct continuation token containing base64 "PAyouchat" ("UEF5b3VjaGF0") or "youchat"
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                Object val = obj.opt(k);
                if (("token".equals(k) || "continuation".equals(k)) && val instanceof String) {
                    String s = (String) val;
                    if (s.contains("UEF5b3VjaGF0") || s.contains("QQXlvdWNoYXQ") || s.contains("youchat")) {
                        return s;
                    }
                }
                if ("panelIdentifier".equals(k) && "youchat".equals(val)) {
                    String t = findFirstString(obj, "token");
                    if (t == null) t = findFirstString(obj, "continuation");
                    if (t != null) return t;
                }
                String nested = findYouChatToken(val);
                if (nested != null) return nested;
            }
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.length(); i++) {
                String nested = findYouChatToken(arr.opt(i));
                if (nested != null) return nested;
            }
        }
        return null;
    }

    @Nullable
    private static String findFirstString(Object node, String targetKey) {
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            if (obj.has(targetKey) && obj.opt(targetKey) instanceof String) {
                return obj.optString(targetKey);
            }
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                String res = findFirstString(obj.opt(keys.next()), targetKey);
                if (res != null) return res;
            }
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.length(); i++) {
                String res = findFirstString(arr.opt(i), targetKey);
                if (res != null) return res;
            }
        }
        return null;
    }

    @Nullable
    private static String findAnyContinuation(@Nullable Object node) {
        String token = findYouChatToken(node);
        if (token != null) return token;
        return findFirstString(node, "token");
    }

    @Nullable
    private static String findCopyToClipboardText(@Nullable Object node) {
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            JSONObject copyCmd = obj.optJSONObject("copyToClipboardCommand");
            if (copyCmd != null) {
                JSONObject content = copyCmd.optJSONObject("content");
                if (content != null) {
                    String text = content.optString("text", "");
                    if (!TextUtils.isEmpty(text)) return text;
                }
            }
            Iterator<String> keys = obj.keys();
            String last = null;
            while (keys.hasNext()) {
                String res = findCopyToClipboardText(obj.opt(keys.next()));
                if (!TextUtils.isEmpty(res)) last = res;
            }
            return last;
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            String last = null;
            for (int i = 0; i < arr.length(); i++) {
                String res = findCopyToClipboardText(arr.opt(i));
                if (!TextUtils.isEmpty(res)) last = res;
            }
            return last;
        }
        return null;
    }

    @Nullable
    private static String findFallbackReplyText(@Nullable Object node) {
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            if (obj.has("commandRuns") && obj.has("content") && obj.opt("content") instanceof String) {
                String c = obj.optString("content", "");
                if (c.length() > 12) return c;
            }
            Iterator<String> keys = obj.keys();
            String longest = null;
            while (keys.hasNext()) {
                String res = findFallbackReplyText(obj.opt(keys.next()));
                if (res != null && (longest == null || res.length() > longest.length())) {
                    longest = res;
                }
            }
            return longest;
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            String longest = null;
            for (int i = 0; i < arr.length(); i++) {
                String res = findFallbackReplyText(arr.opt(i));
                if (res != null && (longest == null || res.length() > longest.length())) {
                    longest = res;
                }
            }
            return longest;
        }
        return null;
    }

    private static void extractSuggestions(@Nullable Object node, List<String> out) {
        if (out.size() >= 5) return;
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            String prompt = obj.optString("userInputText", "");
            if (!TextUtils.isEmpty(prompt) && !out.contains(prompt)) {
                out.add(prompt);
            }
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                extractSuggestions(obj.opt(keys.next()), out);
            }
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.length(); i++) {
                extractSuggestions(arr.opt(i), out);
            }
        }
    }
}
