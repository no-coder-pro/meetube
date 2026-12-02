package com.newtube.mobile.notify;

import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.Nullable;

import com.liskovsoft.googlecommon.common.helpers.RetrofitOkHttpHelper;
import com.liskovsoft.googlecommon.common.locale.LocaleManager;
import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.youtubeapi.app.AppService;
import com.liskovsoft.youtubeapi.common.helpers.AppClient;
import com.liskovsoft.youtubeapi.web.CookieStore;
import com.liskovsoft.youtubeapi.web.WebSession;
import com.liskovsoft.youtubeapi.web.WebSessionException;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Fetches the signed-in user's full YouTube Notification Inbox ({@code browse} /
 * {@code FEnotifications_inbox}) and inline comment-notification threads
 * ({@code notification/get_notification_menu}) using {@link WebSession}.
 */
public final class WebNotificationsApi {
    private static final String TAG = "WebNotificationsApi";
    private static final String ORIGIN = "https://www.youtube.com";
    private static final MediaType JSON_TYPE = MediaType.get("application/json; charset=utf-8");

    private WebNotificationsApi() {}

    public static final class NotificationItem {
        public final String id;
        public final String message;
        public final String timeText;
        public final String channelThumb;
        public final String videoThumb;
        public final String videoId;
        public final String linkedCommentId;
        public final boolean isCommentNotification;
        public final String browseId;
        public final String url;
        public final boolean isShort;
        public final boolean isLike;
        public boolean read;
        public final String sectionTitle;

        private static final String READ_PREFS = "meetube_read_notifications";
        private static final String KEY_READ_IDS = "read_ids";
        private static final int MAX_READ_IDS = 300;

        NotificationItem(String id, String message, String timeText, String channelThumb,
                         String videoThumb, String videoId, String linkedCommentId,
                         boolean isCommentNotification, String browseId, String url,
                         boolean isShort, boolean isLike, boolean read, String sectionTitle) {
            this.id = id;
            this.message = message;
            this.timeText = timeText;
            this.channelThumb = channelThumb;
            this.videoThumb = videoThumb;
            this.videoId = videoId;
            this.linkedCommentId = linkedCommentId;
            this.isCommentNotification = isCommentNotification;
            this.browseId = browseId;
            this.url = url;
            this.isShort = isShort;
            this.isLike = isLike;
            this.read = read;
            this.sectionTitle = sectionTitle;
        }
    }

    private static String readKey(NotificationItem item) {
        if (!TextUtils.isEmpty(item.id)) {
            return item.id;
        }
        return (item.videoId != null ? item.videoId : "") + "|" + (item.message != null ? item.message.hashCode() : 0);
    }

    public static boolean isLocallyRead(android.content.Context context, NotificationItem item) {
        if (item == null) return true;
        java.util.Set<String> set = context.getApplicationContext()
                .getSharedPreferences("meetube_read_notifications", android.content.Context.MODE_PRIVATE)
                .getStringSet("read_ids", null);
        return set != null && set.contains(readKey(item));
    }

    public static void markRead(android.content.Context context, NotificationItem item) {
        if (item == null) return;
        item.read = true;
        android.content.SharedPreferences sp = context.getApplicationContext()
                .getSharedPreferences("meetube_read_notifications", android.content.Context.MODE_PRIVATE);
        java.util.Set<String> old = sp.getStringSet("read_ids", null);
        java.util.LinkedHashSet<String> next = old != null ? new java.util.LinkedHashSet<>(old) : new java.util.LinkedHashSet<>();
        next.add(readKey(item));
        while (next.size() > 300) {
            java.util.Iterator<String> it = next.iterator();
            if (it.hasNext()) {
                it.next();
                it.remove();
            } else {
                break;
            }
        }
        sp.edit().putStringSet("read_ids", next).apply();
    }

    public static final class InboxPage {
        public final List<NotificationItem> items;
        @Nullable
        public final String continuation;

        InboxPage(List<NotificationItem> items, @Nullable String continuation) {
            this.items = items;
            this.continuation = continuation;
        }
    }

    public static final class CommentItem {
        public final String commentId;
        public final String authorName;
        public final String authorAvatar;
        public final String publishedTime;
        public final String content;
        public final String highlightedLabel;
        public final String repliesLabel;
        @Nullable
        public final String repliesToken;
        public final boolean isReply;

        CommentItem(String commentId, String authorName, String authorAvatar, String publishedTime,
                    String content, String highlightedLabel, String repliesLabel,
                    @Nullable String repliesToken, boolean isReply) {
            this.commentId = commentId;
            this.authorName = authorName;
            this.authorAvatar = authorAvatar;
            this.publishedTime = publishedTime;
            this.content = content;
            this.highlightedLabel = highlightedLabel;
            this.repliesLabel = repliesLabel;
            this.repliesToken = repliesToken;
            this.isReply = isReply;
        }
    }

    public static final class CommentsPage {
        public final String headerTitle;
        public final String videoThumb;
        public final String videoId;
        public final List<CommentItem> comments;

        CommentsPage(String headerTitle, String videoThumb, String videoId, List<CommentItem> comments) {
            this.headerTitle = headerTitle;
            this.videoThumb = videoThumb;
            this.videoId = videoId;
            this.comments = comments;
        }
    }

    public static InboxPage fetchInbox(@Nullable String continuation) throws IOException {
        JSONObject body = new JSONObject();
        try {
            if (!TextUtils.isEmpty(continuation)) {
                body.put("continuation", continuation);
            } else {
                body.put("browseId", "FEnotifications_inbox");
            }
        } catch (Exception ignored) {
        }
        JSONObject root = postWeb("browse", body);
        List<NotificationItem> items = new ArrayList<>();
        String[] nextCont = new String[1];
        collectNotifications(root, "", items, nextCont);
        if (items.isEmpty()) {
            Log.w(TAG, "Empty notification inbox. Root keys: " + keysOf(root));
        }
        return new InboxPage(items, nextCont[0]);
    }

    public static CommentsPage fetchComments(String videoId, @Nullable String linkedCommentId) throws IOException {
        JSONObject body = new JSONObject();
        try {
            body.put("notificationsMenuRequestType", "NOTIFICATIONS_MENU_REQUEST_TYPE_COMMENTS");
            JSONObject params = new JSONObject();
            params.put("encryptedVideoId", videoId);
            if (!TextUtils.isEmpty(linkedCommentId)) {
                params.put("linkedCommentId", linkedCommentId);
            }
            body.put("fetchCommentsParams", params);
        } catch (Exception ignored) {
        }
        JSONObject root = postWeb("notification/get_notification_menu", body);
        return parseCommentsPage(root, videoId);
    }

    public static List<CommentItem> fetchReplies(String continuation) throws IOException {
        JSONObject body = new JSONObject();
        try {
            body.put("continuation", continuation);
        } catch (Exception ignored) {
        }
        JSONObject root = postWeb("comment/get_comment_replies", body);
        Map<String, JSONObject> payloads = collectCommentPayloads(root);
        List<CommentItem> out = new ArrayList<>();
        collectThreadComments(root, payloads, true, out);
        if (out.isEmpty()) {
            for (JSONObject p : payloads.values()) {
                CommentItem item = fromPayload(p, "", "", null, true);
                if (item != null) out.add(item);
            }
        }
        return out;
    }

    private static CommentsPage parseCommentsPage(JSONObject root, String fallbackVideoId) {
        String[] headerInfo = new String[] { "Comments", "", fallbackVideoId };
        findVideoHeader(root, headerInfo);
        Map<String, JSONObject> payloads = collectCommentPayloads(root);
        List<CommentItem> comments = new ArrayList<>();
        collectThreadComments(root, payloads, false, comments);
        return new CommentsPage(headerInfo[0], headerInfo[1], headerInfo[2], comments);
    }

    private static void findVideoHeader(@Nullable Object node, String[] out) {
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            if (obj.has("commentVideoThumbnailHeaderRenderer")) {
                JSONObject h = obj.optJSONObject("commentVideoThumbnailHeaderRenderer");
                if (h != null) {
                    String t = extractText(h.optJSONObject("title"));
                    if (!t.isEmpty()) out[0] = t;
                    String thumb = extractThumb(h.optJSONObject("thumbnail"));
                    if (!thumb.isEmpty()) out[1] = thumb;
                    JSONObject nav = h.optJSONObject("navigationEndpoint");
                    if (nav != null && nav.optJSONObject("watchEndpoint") != null) {
                        String vid = nav.optJSONObject("watchEndpoint").optString("videoId", "");
                        if (!vid.isEmpty()) out[2] = vid;
                    }
                }
                return;
            }
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) findVideoHeader(obj.opt(keys.next()), out);
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.length(); i++) findVideoHeader(arr.opt(i), out);
        }
    }

    private static Map<String, JSONObject> collectCommentPayloads(@Nullable Object node) {
        Map<String, JSONObject> map = new HashMap<>();
        collectPayloadsRec(node, map);
        return map;
    }

    private static void collectPayloadsRec(@Nullable Object node, Map<String, JSONObject> map) {
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            if (obj.has("commentEntityPayload")) {
                JSONObject p = obj.optJSONObject("commentEntityPayload");
                if (p != null) {
                    String key = p.optString("key", "");
                    if (!key.isEmpty()) map.put(key, p);
                }
            }
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) collectPayloadsRec(obj.opt(keys.next()), map);
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.length(); i++) collectPayloadsRec(arr.opt(i), map);
        }
    }

    private static void collectThreadComments(@Nullable Object node, Map<String, JSONObject> payloads,
                                              boolean isReply, List<CommentItem> out) {
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            if (obj.has("commentThreadRenderer")) {
                JSONObject thread = obj.optJSONObject("commentThreadRenderer");
                if (thread != null) {
                    JSONObject vmWrap = thread.optJSONObject("commentViewModel");
                    JSONObject vm = vmWrap != null ? vmWrap.optJSONObject("commentViewModel") : null;
                    if (vm != null) {
                        String key = vm.optString("commentKey", "");
                        String linkedLabel = vm.optString("linkedCommentText", "");
                        String repliesLabel = "";
                        String repliesToken = null;
                        JSONObject repliesWrap = thread.optJSONObject("replies");
                        JSONObject repliesR = repliesWrap != null ? repliesWrap.optJSONObject("commentRepliesRenderer") : null;
                        if (repliesR != null) {
                            JSONObject viewBtn = repliesR.optJSONObject("viewReplies");
                            JSONObject btnR = viewBtn != null ? viewBtn.optJSONObject("buttonRenderer") : null;
                            if (btnR != null) repliesLabel = extractText(btnR.optJSONObject("text"));
                            JSONArray sub = repliesR.optJSONArray("subThreads");
                            if (sub != null && sub.length() > 0) {
                                JSONObject cont = sub.optJSONObject(0) != null
                                        ? sub.optJSONObject(0).optJSONObject("continuationItemRenderer") : null;
                                repliesToken = extractContinuation(cont);
                            }
                        }
                        JSONObject payload = payloads.get(key);
                        if (payload != null) {
                            CommentItem item = fromPayload(payload, linkedLabel, repliesLabel, repliesToken, isReply);
                            if (item != null) out.add(item);
                        }
                    }
                }
                return;
            }
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) collectThreadComments(obj.opt(keys.next()), payloads, isReply, out);
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.length(); i++) collectThreadComments(arr.opt(i), payloads, isReply, out);
        }
    }

    @Nullable
    private static CommentItem fromPayload(JSONObject p, String highlightedLabel, String repliesLabel,
                                           @Nullable String repliesToken, boolean isReply) {
        JSONObject props = p.optJSONObject("properties");
        JSONObject author = p.optJSONObject("author");
        if (props == null) return null;
        String commentId = props.optString("commentId", "");
        JSONObject contentObj = props.optJSONObject("content");
        String content = contentObj != null ? contentObj.optString("content", "") : "";
        if (TextUtils.isEmpty(content)) return null;
        String publishedTime = props.optString("publishedTime", "");
        String authorName = author != null ? author.optString("displayName", "") : "";
        String authorAvatar = author != null ? author.optString("avatarThumbnailUrl", "") : "";
        return new CommentItem(commentId, authorName, authorAvatar, publishedTime,
                content, highlightedLabel, repliesLabel, repliesToken, isReply);
    }

    private static JSONObject postWeb(String endpoint, JSONObject body) throws IOException {
        CookieStore store = WebSession.getCookieStore();
        if (store == null) {
            throw new WebSessionException(WebSessionException.Kind.NOT_SIGNED_IN, "Sign in to a Web account first.");
        }
        synchronized (store) {
            String cookies = store.get(ORIGIN + "/");
            String auth = WebSession.authorization(cookies, System.currentTimeMillis() / 1000L, ORIGIN);
            if (auth == null || TextUtils.isEmpty(cookies)) {
                throw new WebSessionException(WebSessionException.Kind.NOT_SIGNED_IN, "Sign in to a Web account first.");
            }
            try {
                LocaleManager locale = LocaleManager.instance();
                AppClient web = AppClient.WEB;
                String visitor = null;
                try {
                    visitor = AppService.instance().getVisitorData();
                } catch (Exception ignored) {
                }
                JSONObject client = new JSONObject();
                client.put("clientName", "WEB");
                client.put("clientVersion", web.getClientVersion());
                client.put("hl", locale.getLanguage());
                client.put("gl", locale.getCountry());
                if (!TextUtils.isEmpty(visitor)) {
                    client.put("visitorData", visitor);
                }
                body.put("context", new JSONObject().put("client", client));

                Request.Builder req = new Request.Builder()
                        .url(ORIGIN + "/youtubei/v1/" + endpoint + "?prettyPrint=false")
                        .post(RequestBody.create(body.toString(), JSON_TYPE))
                        .header("Cookie", cookies)
                        .header("Authorization", auth)
                        .header("Origin", ORIGIN)
                        .header("X-Origin", ORIGIN)
                        .header("Referer", ORIGIN + "/")
                        .header("X-Goog-AuthUser", String.valueOf(WebSession.getAuthUser()))
                        .header("X-Youtube-Bootstrap-Logged-In", "true")
                        .header("X-Youtube-Client-Name", "1")
                        .header("X-Youtube-Client-Version", web.getClientVersion())
                        .header("User-Agent", web.getUserAgent());
                if (!TextUtils.isEmpty(visitor)) {
                    req.header("X-Goog-Visitor-Id", visitor);
                }
                Account sel = MediaServiceManager.instance().getSelectedAccount();
                if (sel instanceof com.liskovsoft.googlecommon.service.oauth.YouTubeAccount) {
                    String pageId = ((com.liskovsoft.googlecommon.service.oauth.YouTubeAccount) sel).getPageIdToken();
                    if (!TextUtils.isEmpty(pageId)) {
                        req.header("X-Goog-PageId", pageId);
                        req.header("X-Goog-Pageid", pageId);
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
            } catch (IOException e) {
                throw e;
            } catch (Exception e) {
                throw new IOException("Failed to fetch notifications.", e);
            }
        }
    }

    private static void collectNotifications(@Nullable Object node, String currentSection,
                                             List<NotificationItem> out, String[] nextCont) {
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            String section = currentSection;

            JSONObject header = obj.optJSONObject("notificationSectionHeaderRenderer");
            if (header != null) {
                String t = extractText(header.optJSONObject("title"));
                if (!t.isEmpty()) section = t;
            } else if (obj.has("multiPageMenuNotificationSectionRenderer")) {
                JSONObject sec = obj.optJSONObject("multiPageMenuNotificationSectionRenderer");
                if (sec != null) {
                    String t = extractText(sec.optJSONObject("notificationSectionTitle"));
                    if (t.isEmpty()) {
                        JSONObject secHeader = sec.optJSONObject("notificationSectionHeaderRenderer");
                        if (secHeader != null) t = extractText(secHeader.optJSONObject("title"));
                    }
                    if (t.isEmpty()) t = extractText(sec.optJSONObject("title"));
                    if (!t.isEmpty()) section = t;
                }
            }

            if (obj.has("continuationItemRenderer")) {
                JSONObject cont = obj.optJSONObject("continuationItemRenderer");
                String token = extractContinuation(cont);
                if (!TextUtils.isEmpty(token)) nextCont[0] = token;
            }
            if (obj.has("nextContinuationData")) {
                JSONObject ncd = obj.optJSONObject("nextContinuationData");
                if (ncd != null) {
                    String token = ncd.optString("continuation", "");
                    if (!TextUtils.isEmpty(token)) nextCont[0] = token;
                }
            }

            if (obj.has("notificationRenderer")) {
                JSONObject n = obj.optJSONObject("notificationRenderer");
                if (n != null) {
                    NotificationItem item = parseRenderer(n, section);
                    if (item != null) out.add(item);
                }
                return;
            }

            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                collectNotifications(obj.opt(keys.next()), section, out, nextCont);
            }
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.length(); i++) {
                collectNotifications(arr.opt(i), currentSection, out, nextCont);
            }
        }
    }

    @Nullable
    private static String extractContinuation(@Nullable JSONObject cont) {
        if (cont == null) return null;
        JSONObject ep = cont.optJSONObject("continuationEndpoint");
        if (ep != null) {
            JSONObject cmd = ep.optJSONObject("continuationCommand");
            if (cmd != null) {
                String t = cmd.optString("token", "");
                if (!TextUtils.isEmpty(t)) return t;
            }
        }
        return null;
    }

    @Nullable
    private static NotificationItem parseRenderer(JSONObject n, String sectionTitle) {
        String id = n.optString("notificationId", "");
        String message = extractText(n.optJSONObject("shortMessage"));
        if (message.isEmpty()) message = extractText(n.optJSONObject("title"));
        if (message.isEmpty()) return null;

        String timeText = extractText(n.optJSONObject("sentTimeText"));
        String channelThumb = extractThumb(n.optJSONObject("thumbnail"));
        String videoThumb = extractThumb(n.optJSONObject("videoThumbnail"));
        boolean read = n.optBoolean("read", true);
        JSONObject iconObj = n.optJSONObject("icon");
        boolean isLike = iconObj != null && "LIKE".equals(iconObj.optString("iconType", ""));

        JSONObject nav = n.optJSONObject("navigationEndpoint");
        String videoId = "";
        String linkedCommentId = "";
        boolean isCommentNotif = false;
        String browseId = "";
        String url = "";
        boolean isShort = false;
        if (nav != null) {
            JSONObject watch = nav.optJSONObject("watchEndpoint");
            if (watch != null) videoId = watch.optString("videoId", "");

            JSONObject reel = nav.optJSONObject("reelWatchEndpoint");
            if (reel != null && TextUtils.isEmpty(videoId)) {
                videoId = reel.optString("videoId", "");
                isShort = true;
            }

            JSONObject commentsCmd = nav.optJSONObject("getCommentsFromInboxCommand");
            if (commentsCmd != null) {
                isCommentNotif = true;
                if (TextUtils.isEmpty(videoId)) videoId = commentsCmd.optString("videoId", "");
                linkedCommentId = commentsCmd.optString("linkedCommentId", "");
            }

            JSONObject browse = nav.optJSONObject("browseEndpoint");
            if (browse != null) browseId = browse.optString("browseId", "");

            JSONObject meta = nav.optJSONObject("commandMetadata");
            if (meta != null) {
                JSONObject webMeta = meta.optJSONObject("webCommandMetadata");
                if (webMeta != null) url = webMeta.optString("url", "");
            }
            if (TextUtils.isEmpty(url)) {
                JSONObject urlEp = nav.optJSONObject("urlEndpoint");
                if (urlEp != null) url = urlEp.optString("url", "");
            }
            if (TextUtils.isEmpty(videoId) && !TextUtils.isEmpty(url)) {
                if (url.contains("/shorts/")) {
                    isShort = true;
                    String part = url.substring(url.indexOf("/shorts/") + 8);
                    int q = part.indexOf('?');
                    videoId = q >= 0 ? part.substring(0, q) : part;
                } else if (url.contains("v=")) {
                    String part = url.substring(url.indexOf("v=") + 2);
                    int amp = part.indexOf('&');
                    videoId = amp >= 0 ? part.substring(0, amp) : part;
                }
            }
        }

        return new NotificationItem(id, message, timeText, channelThumb,
                videoThumb, videoId, linkedCommentId, isCommentNotif,
                browseId, url, isShort, isLike, read, sectionTitle);
    }

    private static String keysOf(@Nullable JSONObject obj) {
        if (obj == null) return "null";
        StringBuilder sb = new StringBuilder();
        Iterator<String> it = obj.keys();
        while (it.hasNext()) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(it.next());
        }
        return sb.toString();
    }

    private static String extractText(@Nullable JSONObject obj) {
        if (obj == null) return "";
        String simple = obj.optString("simpleText", "");
        if (!simple.isEmpty()) return simple;
        JSONArray runs = obj.optJSONArray("runs");
        if (runs == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < runs.length(); i++) {
            JSONObject r = runs.optJSONObject(i);
            if (r != null) sb.append(r.optString("text", ""));
        }
        return sb.toString().trim();
    }

    private static String extractThumb(@Nullable JSONObject obj) {
        if (obj == null) return "";
        JSONArray thumbs = obj.optJSONArray("thumbnails");
        if (thumbs == null || thumbs.length() == 0) return "";
        JSONObject best = thumbs.optJSONObject(thumbs.length() - 1);
        String url = best != null ? best.optString("url", "") : "";
        if (url.startsWith("//")) url = "https:" + url;
        return url;
    }
}
