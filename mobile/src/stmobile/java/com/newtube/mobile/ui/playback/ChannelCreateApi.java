package com.newtube.mobile.ui.playback;

import android.text.TextUtils;

import androidx.annotation.Nullable;

import com.liskovsoft.googlecommon.common.helpers.RetrofitOkHttpHelper;
import com.liskovsoft.googlecommon.common.locale.LocaleManager;
import com.liskovsoft.youtubeapi.web.CookieStore;
import com.liskovsoft.youtubeapi.web.WebSession;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Iterator;

import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Handles YouTube Web channel creation when a signed-in Google account has no YouTube channel yet
 * (which otherwise causes comment posting to fail with "Comment failed to post.").
 */
final class ChannelCreateApi {
    private static final String ORIGIN = "https://www.youtube.com";
    private static final String CLIENT_VERSION = "2.20261130.00.00";
    private static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.0.0 Safari/537.36";
    private static final MediaType JSON_TYPE = MediaType.get("application/json; charset=utf-8");

    private ChannelCreateApi() {}

    static final class Form {
        final String name;
        final String handle;
        final String createToken;

        Form(String name, String handle, String createToken) {
            this.name = name;
            this.handle = handle;
            this.createToken = createToken;
        }
    }

    @Nullable
    static Form fetchForm(@Nullable String videoId) throws IOException {
        JSONObject nextBody = new JSONObject();
        try {
            if (!TextUtils.isEmpty(videoId)) nextBody.put("videoId", videoId);
        } catch (Exception ignored) {}
        JSONObject nextResp = postWeb("next", nextBody, videoId);
        String formToken = findStringByKey(nextResp, "channelCreationToken");
        if (TextUtils.isEmpty(formToken)) return null;

        JSONObject formReq = new JSONObject();
        try {
            formReq.put("channelCreationToken", formToken);
            formReq.put("source", "COMMENT_TOP_LEVEL_CHANNEL_CREATION_SOURCE");
        } catch (Exception ignored) {}
        JSONObject formResp = postWeb("channel/get_channel_creation_form", formReq, videoId);

        String name = findStringByKey(formResp, "name");
        String handle = findStringByKey(formResp, "handle");
        String createToken = findStringByKey(formResp, "channelCreationToken");
        if (TextUtils.isEmpty(createToken)) return null;
        return new Form(name != null ? name : "", handle != null ? handle : "", createToken);
    }

    static boolean createChannel(String createToken, String name, String handle, @Nullable String videoId) throws IOException {
        String cleanHandle = handle != null ? handle.trim() : "";
        if (cleanHandle.startsWith("@")) cleanHandle = cleanHandle.substring(1);

        JSONObject body = new JSONObject();
        try {
            body.put("channelCreationToken", createToken);
            JSONObject params = new JSONObject();
            params.put("name", name != null ? name.trim() : "");
            if (!cleanHandle.isEmpty()) params.put("handle", cleanHandle);
            body.put("overrideChannelCreationParams", params);
        } catch (Exception ignored) {}

        JSONObject resp = postWeb("channel/create_channel", body, videoId);
        JSONObject state = resp.optJSONObject("accountStateToken");
        return state != null && state.optBoolean("hasChannel", false);
    }

    private static JSONObject postWeb(String endpoint, JSONObject body, @Nullable String videoId) throws IOException {
        CookieStore store = WebSession.getCookieStore();
        if (store == null) throw new IOException("Not signed in");
        synchronized (store) {
            String cookies = store.get(ORIGIN + "/");
            String auth = WebSession.authorization(cookies, System.currentTimeMillis() / 1000L, ORIGIN);
            if (auth == null || TextUtils.isEmpty(cookies)) throw new IOException("Not signed in");

            try {
                LocaleManager locale = LocaleManager.instance();
                JSONObject client = new JSONObject();
                client.put("hl", locale.getLanguage());
                client.put("gl", locale.getCountry());
                client.put("clientName", "WEB");
                client.put("clientVersion", CLIENT_VERSION);
                client.put("platform", "DESKTOP");
                client.put("osName", "Windows");
                client.put("osVersion", "10.0");
                client.put("userAgent", USER_AGENT + ",gzip(gfe)");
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
                        .header("Referer", !TextUtils.isEmpty(videoId) ? ORIGIN + "/watch?v=" + videoId : ORIGIN + "/")
                        .header("X-Goog-AuthUser", String.valueOf(WebSession.getAuthUser()))
                        .header("X-Youtube-Bootstrap-Logged-In", "true")
                        .header("X-Youtube-Client-Name", "1")
                        .header("X-Youtube-Client-Version", CLIENT_VERSION)
                        .header("User-Agent", USER_AGENT);

                try (Response response = RetrofitOkHttpHelper.getClient().newCall(req.build()).execute()) {
                    if (!response.isSuccessful()) {
                        throw new IOException("HTTP " + response.code());
                    }
                    String raw = response.body() != null ? response.body().string() : "";
                    return new JSONObject(raw);
                }
            } catch (IOException e) {
                throw e;
            } catch (Exception e) {
                throw new IOException("Channel request failed", e);
            }
        }
    }

    @Nullable
    private static String findStringByKey(@Nullable Object node, String targetKey) {
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            if (obj.has(targetKey) && obj.opt(targetKey) instanceof String) {
                String val = obj.optString(targetKey);
                if (!TextUtils.isEmpty(val)) return val;
            }
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                String res = findStringByKey(obj.opt(keys.next()), targetKey);
                if (res != null) return res;
            }
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.length(); i++) {
                String res = findStringByKey(arr.opt(i), targetKey);
                if (res != null) return res;
            }
        }
        return null;
    }
}
