package com.newtube.mobile.ui.meetune;

import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.DocumentsContract;
import android.provider.MediaStore;

import androidx.annotation.Nullable;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Scans on-device videos and music from MediaStore AND all local folders
 * to ensure every file is discoverable in MeeTube and MeeTune Downloads tabs.
 */
public final class LocalMediaScanner {

    private static final Map<String, String> sLocalVideoPaths = new ConcurrentHashMap<>();
    private static final Map<String, String> sLocalAudioPaths = new ConcurrentHashMap<>();

    private static final Set<String> VIDEO_EXTENSIONS = new HashSet<String>() {{
        add(".mp4"); add(".mkv"); add(".webm"); add(".avi");
        add(".mov"); add(".3gp"); add(".m4v"); add(".flv"); add(".ts");
    }};

    private static final Set<String> AUDIO_EXTENSIONS = new HashSet<String>() {{
        add(".mp3"); add(".m4a"); add(".aac"); add(".opus");
        add(".ogg"); add(".flac"); add(".wav"); add(".wma");
    }};

    @Nullable
    public static String getLocalVideoPath(String videoId) {
        return toLocalUri(sLocalVideoPaths.get(videoId));
    }

    @Nullable
    public static String getLocalAudioPath(String videoId) {
        return toLocalUri(sLocalAudioPaths.get(videoId));
    }

    public static String toLocalUri(String path) {
        if (path == null) return null;
        if (path.startsWith("content://") || path.startsWith("file://")) {
            return path;
        }
        return Uri.fromFile(new File(path)).toString();
    }

    public static List<Video> scanVideos(Context context) {
        List<Video> list = new ArrayList<>();
        Set<String> seenPaths = new HashSet<>();

        // 1. Scan MediaStore
        String[] projection = {
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.TITLE,
                MediaStore.Video.Media.DATA,
                MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.DATE_MODIFIED
        };

        try (Cursor cursor = context.getContentResolver().query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                MediaStore.Video.Media.DATE_MODIFIED + " DESC")) {

            if (cursor != null) {
                int idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID);
                int titleCol = cursor.getColumnIndex(MediaStore.Video.Media.TITLE);
                int dataCol = cursor.getColumnIndex(MediaStore.Video.Media.DATA);
                int durCol = cursor.getColumnIndex(MediaStore.Video.Media.DURATION);

                while (cursor.moveToNext()) {
                    long id = cursor.getLong(idCol);
                    String title = titleCol >= 0 ? cursor.getString(titleCol) : null;
                    String path = dataCol >= 0 ? cursor.getString(dataCol) : null;
                    long durationMs = durCol >= 0 ? cursor.getLong(durCol) : 0;

                    if (path != null) {
                        File f = new File(path);
                        if (!f.exists()) continue;
                        seenPaths.add(f.getAbsolutePath().toLowerCase(Locale.US));
                    } else {
                        Uri contentUri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id);
                        path = contentUri.toString();
                    }

                    String uriString = toLocalUri(path);
                    String key = "local_vid_" + id;
                    sLocalVideoPaths.put(key, uriString);

                    Video video = new Video();
                    video.id = (int) (id & 0x7FFFFFFF);
                    video.videoId = key;
                    video.title = (title != null && !title.trim().isEmpty()) ? title : (new File(path).getName());
                    video.author = "Device Video";
                    video.secondTitle = "Device Video";
                    video.localUri = uriString;
                    video.setDurationMs(durationMs);
                    video.badge = formatDuration(durationMs);

                    Uri thumbUri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id);
                    video.cardImageUrl = thumbUri.toString();
                    applyDownloadMetadata(context, video, uriString, path);

                    list.add(video);
                }
            }
        } catch (Exception ignored) {}

        // 2. Scan Device Storage Folders directly
        List<File> directVideoFiles = new ArrayList<>();
        scanStorageDirectories(directVideoFiles, VIDEO_EXTENSIONS);

        for (File f : directVideoFiles) {
            String abs = f.getAbsolutePath();
            if (seenPaths.contains(abs.toLowerCase(Locale.US))) continue;
            seenPaths.add(abs.toLowerCase(Locale.US));

            long id = Math.abs(abs.hashCode());
            String uriString = toLocalUri(abs);
            String key = "local_vid_file_" + id;
            sLocalVideoPaths.put(key, uriString);

            Video video = new Video();
            video.id = (int) (id & 0x7FFFFFFF);
            video.videoId = key;
            video.title = stripExtension(f.getName());
            video.author = f.getParentFile() != null ? f.getParentFile().getName() : "Local Folder";
            video.secondTitle = "Device Video";
            video.localUri = uriString;
            long dur = readDurationQuick(abs);
            video.setDurationMs(dur);
            video.badge = formatDuration(dur);
            video.cardImageUrl = Uri.fromFile(f).toString();
            applyDownloadMetadata(context, video, uriString, abs);

            list.add(video);
        }

        return list;
    }

    private static volatile List<MusicApi.Item> sCachedAudio;

    public static void invalidateAudioCache() {
        sCachedAudio = null;
    }

    public static List<MusicApi.Item> scanAudio(Context context) {
        return scanAudio(context, false);
    }

    public static List<MusicApi.Item> scanAudio(Context context, boolean force) {
        List<MusicApi.Item> cached = sCachedAudio;
        if (!force && cached != null) {
            return new ArrayList<>(cached);
        }
        List<MusicApi.Item> list = new ArrayList<>();
        Set<String> seenPaths = new HashSet<>();
        java.util.Map<String, String> downloadThumbs = buildDownloadThumbMap(context);

        // 1. Scan MediaStore Audio (No IS_MUSIC filter so WhatsApp/recordings/downloads all show)
        String[] projection = {
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.DATA,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.DATE_MODIFIED
        };

        try (Cursor cursor = context.getContentResolver().query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                MediaStore.Audio.Media.DATE_MODIFIED + " DESC")) {

            if (cursor != null) {
                int idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID);
                int titleCol = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE);
                int artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST);
                int albumCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM);
                int albumIdCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID);
                int dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA);
                int durCol = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION);

                while (cursor.moveToNext()) {
                    long id = cursor.getLong(idCol);
                    String title = titleCol >= 0 ? cursor.getString(titleCol) : null;
                    String artist = artistCol >= 0 ? cursor.getString(artistCol) : null;
                    String album = albumCol >= 0 ? cursor.getString(albumCol) : null;
                    long albumId = albumIdCol >= 0 ? cursor.getLong(albumIdCol) : -1;
                    String path = dataCol >= 0 ? cursor.getString(dataCol) : null;
                    long durationMs = durCol >= 0 ? cursor.getLong(durCol) : 0;

                    if (path != null) {
                        File f = new File(path);
                        if (!f.exists()) continue;
                        seenPaths.add(f.getAbsolutePath().toLowerCase(Locale.US));
                    } else {
                        Uri contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id);
                        path = contentUri.toString();
                    }

                    String uriString = toLocalUri(path);
                    String key = "local_aud_" + id;
                    sLocalAudioPaths.put(key, uriString);

                    MusicApi.Item item = new MusicApi.Item();
                    item.kind = MusicApi.SONG;
                    item.videoId = key;
                    item.title = (title != null && !title.trim().isEmpty()) ? title : (new File(path).getName());
                    boolean hasArtist = (artist != null && !artist.equalsIgnoreCase("<unknown>") && !artist.trim().isEmpty());
                    boolean hasAlbum = (album != null && !album.equalsIgnoreCase("<unknown>") && !album.trim().isEmpty());
                    String folder = new File(path).getParentFile() != null ? new File(path).getParentFile().getName() : null;
                    item.artist = hasArtist ? artist : (hasAlbum ? album : (folder != null ? folder : null));
                    item.subtitle = item.artist;
                    item.album = album;
                    item.duration = formatDuration(durationMs);

                    item.art = findDownloadThumb(downloadThumbs, uriString, path);

                    list.add(item);
                }
            }
        } catch (Exception ignored) {}

        // 2. Scan Device Storage Folders directly
        List<File> directAudioFiles = new ArrayList<>();
        scanStorageDirectories(directAudioFiles, AUDIO_EXTENSIONS);

        for (File f : directAudioFiles) {
            String abs = f.getAbsolutePath();
            if (seenPaths.contains(abs.toLowerCase(Locale.US))) continue;
            seenPaths.add(abs.toLowerCase(Locale.US));

            long id = Math.abs(abs.hashCode());
            String uriString = toLocalUri(abs);
            String key = "local_aud_file_" + id;
            sLocalAudioPaths.put(key, uriString);

            MusicApi.Item item = new MusicApi.Item();
            item.kind = MusicApi.SONG;
            item.videoId = key;
            item.title = stripExtension(f.getName());
            item.artist = f.getParentFile() != null ? f.getParentFile().getName() : null;
            item.subtitle = item.artist;
            item.duration = formatDuration(readDurationQuick(abs));
            item.art = findDownloadThumb(downloadThumbs, uriString, abs);

            list.add(item);
        }

        sCachedAudio = new ArrayList<>(list);
        return list;
    }

    private static void scanStorageDirectories(List<File> results, Set<String> validExtensions) {
        List<File> rootDirs = new ArrayList<>();
        try {
            File external = Environment.getExternalStorageDirectory();
            if (external != null && external.exists()) {
                rootDirs.add(external);
            }
        } catch (Exception ignored) {}

        File emulated = new File("/storage/emulated/0");
        if (emulated.exists() && !rootDirs.contains(emulated)) {
            rootDirs.add(emulated);
        }

        for (File root : rootDirs) {
            // Check common priority folders first
            String[] targetDirs = new String[] {
                    "Download", "Downloads", "Music", "Movies", "DCIM", "Video", "Videos",
                    "WhatsApp/Media", "Telegram", "Bluetooth", "Recordings", "media"
            };
            for (String sub : targetDirs) {
                File dir = new File(root, sub);
                if (dir.exists() && dir.isDirectory()) {
                    walkDir(dir, results, validExtensions, 0, 4);
                }
            }
            // Also walk top-level
            walkDir(root, results, validExtensions, 0, 2);
        }
    }

    private static void walkDir(File dir, List<File> results, Set<String> extensions, int depth, int maxDepth) {
        if (dir == null || !dir.exists() || !dir.isDirectory() || depth > maxDepth) return;
        File[] files = dir.listFiles();
        if (files == null) return;

        for (File file : files) {
            if (file.isDirectory()) {
                String name = file.getName();
                if (name.startsWith(".") || name.equalsIgnoreCase("Android")) continue;
                walkDir(file, results, extensions, depth + 1, maxDepth);
            } else if (file.isFile()) {
                String name = file.getName().toLowerCase(Locale.US);
                int dot = name.lastIndexOf('.');
                if (dot >= 0) {
                    String ext = name.substring(dot);
                    if (extensions.contains(ext) && file.length() > 1024) {
                        results.add(file);
                    }
                }
            }
        }
    }

    private static long readDurationQuick(String path) {
        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            mmr.setDataSource(path);
            String durStr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (durStr != null) {
                return Long.parseLong(durStr);
            }
        } catch (Exception ignored) {
        } finally {
            try { mmr.release(); } catch (Exception ignored) {}
        }
        return 0;
    }

    private static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String formatDuration(long ms) {
        if (ms <= 0) return "";
        long s = ms / 1000;
        long m = s / 60;
        long remS = s % 60;
        long h = m / 60;
        long remM = m % 60;
        if (h > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", h, remM, remS);
        } else {
            return String.format(Locale.US, "%d:%02d:%02d", h, remM, remS).replaceFirst("^0:", "");
        }
    }

    public static boolean deleteLocalMedia(Context context, String uriString) {
        invalidateAudioCache();
        if (uriString == null || context == null) return false;
        try {
            Uri uri = Uri.parse(uriString);
            if ("content".equals(uri.getScheme())) {
                int count = context.getContentResolver().delete(uri, null, null);
                if (count > 0) {
                    removeFromDownloadRegistry(context, uriString, null, null);
                    return true;
                }
            } else {
                String path = "file".equals(uri.getScheme()) ? uri.getPath() : uriString;
                if (path == null) return false;
                File file = new File(path);
                String abs = file.getAbsolutePath();
                String canonical = abs;
                try {
                    canonical = file.getCanonicalPath();
                } catch (Exception ignored) {}

                boolean fileDeleted = !file.exists() || file.delete();
                if (!fileDeleted && file.exists()) {
                    fileDeleted = deleteViaSaf(context, abs);
                }

                // Only report success if the physical file is actually gone
                if (fileDeleted || !file.exists()) {
                    try {
                        context.getContentResolver().delete(
                                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                                MediaStore.MediaColumns.DATA + "=? OR " + MediaStore.MediaColumns.DATA + "=?",
                                new String[]{abs, canonical});
                        context.getContentResolver().delete(
                                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                                MediaStore.MediaColumns.DATA + "=? OR " + MediaStore.MediaColumns.DATA + "=?",
                                new String[]{abs, canonical});
                    } catch (Exception ignored) {}
                    android.media.MediaScannerConnection.scanFile(context, new String[]{abs}, null, null);
                    removeFromDownloadRegistry(context, uriString, abs, file.getName());
                    return true;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    private static final String PREF_SAF = "local_media_saf";

    @Nullable
    private static String[] splitSdCardPath(String path) {
        if (path == null || !path.startsWith("/storage/") || path.startsWith("/storage/emulated/")) {
            return null;
        }
        String rest = path.substring("/storage/".length());
        int slash = rest.indexOf('/');
        if (slash <= 0) return null;
        String uuid = rest.substring(0, slash);
        String rel = rest.substring(slash + 1);
        return new String[]{uuid, rel};
    }

    public static boolean needsSdCardAccess(Context context, String uriString) {
        if (context == null || uriString == null) return false;
        Uri uri = Uri.parse(uriString);
        String path = "file".equals(uri.getScheme()) ? uri.getPath() : uriString;
        String[] parts = splitSdCardPath(path);
        if (parts == null) return false;
        SharedPreferences prefs = context.getSharedPreferences(PREF_SAF, Context.MODE_PRIVATE);
        return prefs.getString("tree_" + parts[0], null) == null;
    }

    @Nullable
    public static Intent buildSdCardAccessIntent(Context context, String uriString) {
        if (context == null || uriString == null) return null;
        Uri uri = Uri.parse(uriString);
        String path = "file".equals(uri.getScheme()) ? uri.getPath() : uriString;
        String[] parts = splitSdCardPath(path);
        if (parts != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            try {
                StorageManager sm = (StorageManager) context.getSystemService(Context.STORAGE_SERVICE);
                if (sm != null) {
                    for (StorageVolume vol : sm.getStorageVolumes()) {
                        if (parts[0].equalsIgnoreCase(vol.getUuid())) {
                            Intent intent = vol.createAccessIntent(null);
                            if (intent != null) return intent;
                        }
                    }
                }
            } catch (Exception ignored) {}
        }
        return new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
    }

    public static void saveSdCardTreeUri(Context context, @Nullable Intent data) {
        if (context == null || data == null || data.getData() == null) return;
        Uri treeUri = data.getData();
        try {
            int flags = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
            context.getContentResolver().takePersistableUriPermission(treeUri, flags);
        } catch (Exception ignored) {}
        String docId = DocumentsContract.getTreeDocumentId(treeUri);
        if (docId != null) {
            int colon = docId.indexOf(':');
            String uuid = colon > 0 ? docId.substring(0, colon) : docId;
            context.getSharedPreferences(PREF_SAF, Context.MODE_PRIVATE)
                    .edit()
                    .putString("tree_" + uuid, treeUri.toString())
                    .apply();
        }
    }

    private static void removeFromDownloadRegistry(Context context, String uriString, String absPath, String fileName) {
        try {
            com.newtube.mobile.downloads.DownloadRegistry reg =
                    com.newtube.mobile.downloads.DownloadRegistry.instance(context);
            String absLower = absPath != null ? absPath.toLowerCase(Locale.US) : "";
            String nameLower = fileName != null ? fileName.toLowerCase(Locale.US) : "";
            List<com.newtube.mobile.downloads.DownloadItem> toRemove = new ArrayList<>();
            for (com.newtube.mobile.downloads.DownloadItem d : reg.items()) {
                boolean match = (uriString != null && uriString.equals(d.outputUri))
                        || (d.fileName != null && d.fileName.toLowerCase(Locale.US).equals(nameLower));
                if (!match && d.outputUri != null) {
                    try {
                        String p = Uri.parse(d.outputUri).getPath();
                        if (p != null && new File(p).getAbsolutePath().toLowerCase(Locale.US).equals(absLower)) {
                            match = true;
                        }
                    } catch (Exception ignored) {}
                }
                if (match) {
                    toRemove.add(d);
                }
            }
            for (com.newtube.mobile.downloads.DownloadItem d : toRemove) {
                reg.remove(d);
            }
        } catch (Exception ignored) {}
    }

    private static boolean deleteViaSaf(Context context, String absPath) {
        String[] parts = splitSdCardPath(absPath);
        if (parts == null) return false;
        String uuid = parts[0];
        String rel = parts[1];
        SharedPreferences prefs = context.getSharedPreferences(PREF_SAF, Context.MODE_PRIVATE);
        String treeStr = prefs.getString("tree_" + uuid, null);
        if (treeStr == null) return false;
        try {
            Uri treeUri = Uri.parse(treeStr);
            Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, uuid + ":" + rel);
            if (DocumentsContract.deleteDocument(context.getContentResolver(), docUri)) {
                return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    private static java.util.Map<String, String> buildDownloadThumbMap(Context context) {
        java.util.Map<String, String> map = new java.util.HashMap<>();
        try {
            com.newtube.mobile.downloads.DownloadRegistry reg = com.newtube.mobile.downloads.DownloadRegistry.instance(context);
            for (com.newtube.mobile.downloads.DownloadItem d : reg.items()) {
                if (d == null || d.thumbPath == null || d.thumbPath.isEmpty()) continue;
                File thumb = new File(d.thumbPath);
                if (!thumb.exists()) continue;
                String thumbUri = Uri.fromFile(thumb).toString();
                if (d.outputUri != null && !d.outputUri.isEmpty()) {
                    map.put(d.outputUri, thumbUri);
                    String lastSeg = Uri.parse(d.outputUri).getLastPathSegment();
                    if (lastSeg != null && !lastSeg.isEmpty()) {
                        map.put(lastSeg.toLowerCase(Locale.US), thumbUri);
                    }
                }
            }
        } catch (Exception ignored) {}
        return map;
    }

    private static String findDownloadThumb(java.util.Map<String, String> map, String uriString, String absPath) {
        if (map == null || map.isEmpty()) return null;
        if (uriString != null) {
            String thumb = map.get(uriString);
            if (thumb != null) return thumb;
        }
        if (absPath != null) {
            String name = new File(absPath).getName().toLowerCase(Locale.US);
            return map.get(name);
        }
        return null;
    }

    private static void applyDownloadMetadata(Context context, Video video, String uriString, String absPath) {
        try {
            com.newtube.mobile.downloads.DownloadRegistry reg = com.newtube.mobile.downloads.DownloadRegistry.instance(context);
            String fileName = absPath != null ? new File(absPath).getName().toLowerCase(Locale.US) : null;
            for (com.newtube.mobile.downloads.DownloadItem d : reg.items()) {
                if (d == null || d.outputUri == null) continue;
                boolean match = d.outputUri.equals(uriString);
                if (!match && fileName != null) {
                    String seg = Uri.parse(d.outputUri).getLastPathSegment();
                    match = seg != null && seg.toLowerCase(Locale.US).equals(fileName);
                }
                if (match) {
                    if (d.title != null && !d.title.isEmpty()) video.title = d.title;
                    if (d.author != null && !d.author.isEmpty()) {
                        video.author = d.author;
                        video.secondTitle = d.author;
                    }
                    if (d.thumbPath != null && !d.thumbPath.isEmpty()) {
                        File thumb = new File(d.thumbPath);
                        if (thumb.exists()) video.cardImageUrl = Uri.fromFile(thumb).toString();
                    }
                    break;
                }
            }
        } catch (Exception ignored) {}
    }

    public static String extractEmbeddedArt(Context context, String key, String absPath) {
        if (absPath == null || key == null) return null;
        File dir = new File(context.getCacheDir(), "local_art");
        File out = new File(dir, key + ".jpg");
        if (out.exists() && out.length() > 0) {
            return Uri.fromFile(out).toString();
        }
        android.media.MediaMetadataRetriever mmr = new android.media.MediaMetadataRetriever();
        try {
            mmr.setDataSource(absPath);
            byte[] pic = mmr.getEmbeddedPicture();
            if (pic == null || pic.length == 0) return null;
            if (!dir.exists()) dir.mkdirs();
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(out)) {
                fos.write(pic);
            }
            return Uri.fromFile(out).toString();
        } catch (Exception ignored) {
            return null;
        } finally {
            try { mmr.release(); } catch (Exception ignored) {}
        }
    }
}
