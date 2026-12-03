package com.newtube.mobile.ui.meetune;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SpotifyImporter {

    public interface Callback {
        void onResult(@Nullable String playlistId, int count, @Nullable String error);
    }

    private static final Pattern PLAYLIST_ID_PATTERN = Pattern.compile("(?:playlist[/:]|open\\.spotify\\.com/playlist/)([a-zA-Z0-9]+)");

    @Nullable
    public static String extractPlaylistId(String input) {
        if (input == null) return null;
        Matcher m = PLAYLIST_ID_PATTERN.matcher(input.trim());
        if (m.find()) {
            return m.group(1);
        }
        String clean = input.trim();
        if (clean.matches("^[a-zA-Z0-9]{15,35}$")) {
            return clean;
        }
        return null;
    }

    public static void importPlaylist(Context context, String input, Callback callback) {
        String playlistId = extractPlaylistId(input);
        Handler main = new Handler(Looper.getMainLooper());
        if (playlistId == null) {
            main.post(() -> callback.onResult(null, 0, "Invalid Spotify playlist link or ID."));
            return;
        }

        final Context app = context.getApplicationContext();
        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                String embedUrl = "https://open.spotify.com/embed/playlist/" + playlistId;
                conn = (HttpURLConnection) new URL(embedUrl).openConnection();
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36");
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(15000);

                int code = conn.getResponseCode();
                if (code != 200) {
                    main.post(() -> callback.onResult(null, 0, "Failed to load Spotify playlist (HTTP " + code + ")"));
                    return;
                }

                StringBuilder sb = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        sb.append(line);
                    }
                }
                String html = sb.toString();

                String jsonMarker = "<script id=\"__NEXT_DATA__\" type=\"application/json\">";
                int start = html.indexOf(jsonMarker);
                if (start < 0) {
                    main.post(() -> callback.onResult(null, 0, "Spotify playlist data not found."));
                    return;
                }
                start += jsonMarker.length();
                int end = html.indexOf("</script>", start);
                if (end < 0) {
                    main.post(() -> callback.onResult(null, 0, "Spotify JSON end not found."));
                    return;
                }

                String jsonStr = html.substring(start, end);
                JSONObject root = new JSONObject(jsonStr);
                JSONObject props = root.optJSONObject("props");
                JSONObject pageProps = props != null ? props.optJSONObject("pageProps") : null;
                JSONObject state = pageProps != null ? pageProps.optJSONObject("state") : null;
                JSONObject data = state != null ? state.optJSONObject("data") : null;
                JSONObject entity = data != null ? data.optJSONObject("entity") : null;

                if (entity == null) {
                    main.post(() -> callback.onResult(null, 0, "Spotify playlist entity not found."));
                    return;
                }

                String playlistTitle = entity.optString("name", "Spotify Playlist");
                JSONArray trackList = entity.optJSONArray("trackList");
                if (trackList == null || trackList.length() == 0) {
                    main.post(() -> callback.onResult(null, 0, "Spotify playlist contains no tracks."));
                    return;
                }

                List<MusicApi.Item> items = new ArrayList<>();
                for (int i = 0; i < trackList.length(); i++) {
                    JSONObject t = trackList.optJSONObject(i);
                    if (t == null) continue;
                    String title = t.optString("title", "");
                    String subtitle = t.optString("subtitle", "");
                    if (title.isEmpty()) continue;

                    MusicApi.Item song = new MusicApi.Item();
                    song.kind = MusicApi.SONG;
                    song.title = title;
                    song.artist = subtitle;
                    song.subtitle = subtitle;
                    song.params = "spotify:" + title + " " + subtitle;

                    // Search and resolve first match synchronously or mark for resolver
                    String query = title + " " + subtitle;
                    try {
                        List<MusicApi.Shelf> results = MusicApi.search(app, query, null);
                        if (results != null && !results.isEmpty() && !results.get(0).items.isEmpty()) {
                            MusicApi.Item best = results.get(0).items.get(0);
                            song.videoId = best.videoId;
                            song.art = best.art;
                        }
                    } catch (Exception ignored) {}

                    items.add(song);
                }

                String createdBrowseId = MeeTuneLibrary.create(app, playlistTitle);
                int added = MeeTuneLibrary.add(app, createdBrowseId, items);

                main.post(() -> callback.onResult(createdBrowseId, added, null));

            } catch (Exception e) {
                main.post(() -> callback.onResult(null, 0, "Import error: " + e.getMessage()));
            } finally {
                if (conn != null) conn.disconnect();
            }
        }).start();
    }
}
