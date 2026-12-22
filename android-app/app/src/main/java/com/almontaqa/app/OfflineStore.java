package com.almontaqa.app;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public final class OfflineStore {

    private static final String PREFS_NAME = "almontaqa_prefs";
    private static final String KEY_USER_ID = "user_id";
    private static final String KEY_IS_CHILD = "is_child_view";
    private static final String KEY_IS_DARK = "is_dark_theme";

    private static final Object LOCK = new Object();

    private OfflineStore() {}

    public static void saveAccountContext(Context ctx, long userId, boolean isChildView) {
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit()
            .putLong(KEY_USER_ID, userId)
            .putBoolean(KEY_IS_CHILD, isChildView)
            .apply();
    }

    public static long getCurrentUserId(Context ctx) {
        return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getLong(KEY_USER_ID, 0L);
    }

    public static boolean isChildView(Context ctx) {
        return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_IS_CHILD, false);
    }

    public static void saveDarkTheme(Context ctx, boolean isDark) {
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean(KEY_IS_DARK, isDark).apply();
    }

    public static boolean isDarkTheme(Context ctx) {
        return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_IS_DARK, false);
    }

    public static File getBaseOfflineDir(Context ctx) {
        File root = ctx.getExternalFilesDir("offline");
        if (root == null) {
            root = new File(ctx.getFilesDir(), "offline");
        }
        if (!root.exists()) {
            //noinspection ResultOfMethodCallIgnored
            root.mkdirs();
        }
        return root;
    }

    public static File getUserDir(Context ctx, long userId) {
        File dir = new File(getBaseOfflineDir(ctx), "u_" + Math.max(0L, userId));
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    private static File getIndexFile(Context ctx, long userId) {
        return new File(getUserDir(ctx, userId), "index.json");
    }

    private static File getWatchQueueFile(Context ctx) {
        return new File(getBaseOfflineDir(ctx), "watch_queue.json");
    }

    public static final class OfflineItem {
        public String videoId;
        public long userId;
        public String title;
        public String channel;
        public String category;
        public String libraryType;
        public Long playlistId;
        public long durationSeconds;
        public String qualityLabel;
        public boolean isAudioOnly;
        public String filePath;
        public String thumbPath;
        public long fileSizeBytes;
        public long downloadedAt;

        public JSONObject toJson() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("videoId", videoId);
                obj.put("userId", userId);
                obj.put("title", title != null ? title : "");
                obj.put("channel", channel != null ? channel : "");
                obj.put("category", category != null ? category : "");
                obj.put("libraryType", libraryType != null ? libraryType : "video");
                if (playlistId != null) obj.put("playlistId", playlistId);
                obj.put("durationSeconds", durationSeconds);
                obj.put("qualityLabel", qualityLabel != null ? qualityLabel : "");
                obj.put("isAudioOnly", isAudioOnly);
                obj.put("filePath", filePath != null ? filePath : "");
                obj.put("thumbPath", thumbPath != null ? thumbPath : "");
                obj.put("fileSizeBytes", fileSizeBytes);
                obj.put("downloadedAt", downloadedAt);
            } catch (Exception ignored) {}
            return obj;
        }

        public static OfflineItem fromJson(JSONObject obj) {
            OfflineItem item = new OfflineItem();
            item.videoId = obj.optString("videoId", "");
            item.userId = obj.optLong("userId", 0L);
            item.title = obj.optString("title", "");
            item.channel = obj.optString("channel", "");
            item.category = obj.optString("category", "");
            item.libraryType = obj.optString("libraryType", "video");
            item.playlistId = obj.has("playlistId") && !obj.isNull("playlistId") ? obj.optLong("playlistId") : null;
            item.durationSeconds = obj.optLong("durationSeconds", 0L);
            item.qualityLabel = obj.optString("qualityLabel", "");
            item.isAudioOnly = obj.optBoolean("isAudioOnly", false);
            item.filePath = obj.optString("filePath", "");
            item.thumbPath = obj.optString("thumbPath", "");
            item.fileSizeBytes = obj.optLong("fileSizeBytes", 0L);
            item.downloadedAt = obj.optLong("downloadedAt", 0L);
            return item;
        }
    }

    public static final class WatchQueueEntry {
        public String sessionId;
        public String videoId;
        public long userId;
        public int seconds;
        public String watchDate;
        public String libraryType;
        public Long playlistId;
        public int durationSeconds;

        public JSONObject toJson() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("sessionId", sessionId);
                obj.put("videoId", videoId);
                obj.put("userId", userId);
                obj.put("seconds", seconds);
                obj.put("watchDate", watchDate);
                obj.put("libraryType", libraryType != null ? libraryType : "video");
                if (playlistId != null) obj.put("playlistId", playlistId);
                obj.put("durationSeconds", durationSeconds);
            } catch (Exception ignored) {}
            return obj;
        }

        public static WatchQueueEntry fromJson(JSONObject obj) {
            WatchQueueEntry e = new WatchQueueEntry();
            e.sessionId = obj.optString("sessionId", "");
            e.videoId = obj.optString("videoId", "");
            e.userId = obj.optLong("userId", 0L);
            e.seconds = obj.optInt("seconds", 0);
            e.watchDate = obj.optString("watchDate", "");
            e.libraryType = obj.optString("libraryType", "video");
            e.playlistId = obj.has("playlistId") && !obj.isNull("playlistId") ? obj.optLong("playlistId") : null;
            e.durationSeconds = obj.optInt("durationSeconds", 0);
            return e;
        }
    }

    private static String readFileString(File file) {
        if (!file.exists()) return null;
        try (FileInputStream fis = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = fis.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        } catch (Exception e) {
            return null;
        }
    }

    private static void writeFileAtomic(File target, String content) {
        File parent = target.getParentFile();
        if (parent != null && !parent.exists()) {
            //noinspection ResultOfMethodCallIgnored
            parent.mkdirs();
        }
        File tmp = new File(target.getAbsolutePath() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
            fos.flush();
            fos.getFD().sync();
        } catch (Exception e) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return;
        }
        if (target.exists() && !target.delete()) {
            // Fallback overwrite rename on strict filesystems
        }
        //noinspection ResultOfMethodCallIgnored
        tmp.renameTo(target);
    }

    public static List<OfflineItem> listItems(Context ctx, long userId) {
        synchronized (LOCK) {
            List<OfflineItem> result = new ArrayList<>();
            String raw = readFileString(getIndexFile(ctx, userId));
            if (raw == null || raw.isEmpty()) return result;
            try {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject obj = arr.optJSONObject(i);
                    if (obj == null) continue;
                    OfflineItem item = OfflineItem.fromJson(obj);
                    if (item.filePath != null && !item.filePath.isEmpty() && new File(item.filePath).exists()) {
                        result.add(item);
                    }
                }
            } catch (Exception ignored) {}
            Collections.sort(result, Comparator.comparingLong((OfflineItem i) -> i.downloadedAt).reversed());
            return result;
        }
    }

    public static OfflineItem findItem(Context ctx, long userId, String videoId) {
        if (videoId == null || videoId.isEmpty()) return null;
        for (OfflineItem item : listItems(ctx, userId)) {
            if (videoId.equals(item.videoId)) return item;
        }
        return null;
    }

    public static void putItem(Context ctx, OfflineItem item) {
        synchronized (LOCK) {
            List<OfflineItem> items = listItems(ctx, item.userId);
            List<OfflineItem> updated = new ArrayList<>();
            for (OfflineItem existing : items) {
                if (!existing.videoId.equals(item.videoId)) {
                    updated.add(existing);
                } else if (existing.filePath != null && !existing.filePath.equals(item.filePath)) {
                    //noinspection ResultOfMethodCallIgnored
                    new File(existing.filePath).delete();
                }
            }
            updated.add(item);
            JSONArray arr = new JSONArray();
            for (OfflineItem it : updated) {
                arr.put(it.toJson());
            }
            writeFileAtomic(getIndexFile(ctx, item.userId), arr.toString());
        }
    }

    public static boolean deleteItem(Context ctx, long userId, String videoId) {
        synchronized (LOCK) {
            List<OfflineItem> items = listItems(ctx, userId);
            JSONArray arr = new JSONArray();
            boolean removed = false;
            for (OfflineItem it : items) {
                if (it.videoId.equals(videoId)) {
                    removed = true;
                    if (it.filePath != null) {
                        //noinspection ResultOfMethodCallIgnored
                        new File(it.filePath).delete();
                    }
                    if (it.thumbPath != null) {
                        //noinspection ResultOfMethodCallIgnored
                        new File(it.thumbPath).delete();
                    }
                } else {
                    arr.put(it.toJson());
                }
            }
            writeFileAtomic(getIndexFile(ctx, userId), arr.toString());
            return removed;
        }
    }

    public static String getDownloadedIdsJson(Context ctx, long userId) {
        JSONArray arr = new JSONArray();
        for (OfflineItem it : listItems(ctx, userId)) {
            arr.put(it.videoId);
        }
        return arr.toString();
    }

    public static void enqueueWatchTime(Context ctx, WatchQueueEntry entry) {
        synchronized (LOCK) {
            List<WatchQueueEntry> list = getQueuedWatchTime(ctx);
            boolean replaced = false;
            for (int i = 0; i < list.size(); i++) {
                if (list.get(i).sessionId.equals(entry.sessionId)) {
                    if (entry.seconds >= list.get(i).seconds) {
                        list.set(i, entry);
                    }
                    replaced = true;
                    break;
                }
            }
            if (!replaced) {
                list.add(entry);
            }
            JSONArray arr = new JSONArray();
            for (WatchQueueEntry e : list) arr.put(e.toJson());
            writeFileAtomic(getWatchQueueFile(ctx), arr.toString());
        }
    }

    public static List<WatchQueueEntry> getQueuedWatchTime(Context ctx) {
        synchronized (LOCK) {
            List<WatchQueueEntry> result = new ArrayList<>();
            String raw = readFileString(getWatchQueueFile(ctx));
            if (raw == null || raw.isEmpty()) return result;
            try {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject obj = arr.optJSONObject(i);
                    if (obj != null) result.add(WatchQueueEntry.fromJson(obj));
                }
            } catch (Exception ignored) {}
            return result;
        }
    }

    public static void removeQueuedWatchTime(Context ctx, String sessionId) {
        synchronized (LOCK) {
            List<WatchQueueEntry> list = getQueuedWatchTime(ctx);
            JSONArray arr = new JSONArray();
            for (WatchQueueEntry e : list) {
                if (!e.sessionId.equals(sessionId)) {
                    arr.put(e.toJson());
                }
            }
            writeFileAtomic(getWatchQueueFile(ctx), arr.toString());
        }
    }

    public static String sanitizeFileName(String name) {
        String clean = (name == null ? "almontaqa" : name)
            .replaceAll("[\\\\/:*?\"<>|\\r\\n]+", " ")
            .trim();
        if (clean.isEmpty()) clean = "almontaqa";
        return clean.length() > 70 ? clean.substring(0, 70).trim() : clean;
    }

    public static Uri exportToMediaStore(Context ctx, OfflineItem item) throws Exception {
        File src = new File(item.filePath);
        if (!src.exists()) throw new IllegalStateException("الملف غير موجود على الجهاز");

        String ext = item.isAudioOnly ? ".m4a" : ".mp4";
        String mime = item.isAudioOnly ? "audio/mp4" : "video/mp4";
        String displayName = sanitizeFileName(item.title) + ext;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentResolver resolver = ctx.getContentResolver();
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, displayName);
            values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            String subDir = item.isAudioOnly ? Environment.DIRECTORY_MUSIC : Environment.DIRECTORY_MOVIES;
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, subDir + "/Almontaqa");
            values.put(MediaStore.MediaColumns.IS_PENDING, 1);

            Uri collection = item.isAudioOnly
                ? MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                : MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
            Uri target = resolver.insert(collection, values);
            if (target == null) throw new IllegalStateException("تعذر إنشاء الملف في الهاتف");

            try (InputStream in = new FileInputStream(src);
                 OutputStream out = resolver.openOutputStream(target)) {
                if (out == null) throw new IllegalStateException("تعذر الكتابة إلى الملف");
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
            }
            values.clear();
            values.put(MediaStore.MediaColumns.IS_PENDING, 0);
            resolver.update(target, values, null, null);
            return target;
        } else {
            File dir = Environment.getExternalStoragePublicDirectory(
                item.isAudioOnly ? Environment.DIRECTORY_MUSIC : Environment.DIRECTORY_MOVIES
            );
            File targetDir = new File(dir, "Almontaqa");
            if (!targetDir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                targetDir.mkdirs();
            }
            File dst = new File(targetDir, displayName);
            try (InputStream in = new FileInputStream(src);
                 OutputStream out = new FileOutputStream(dst)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
            }
            return Uri.fromFile(dst);
        }
    }

    public static String formatBytes(long bytes) {
        if (bytes <= 0) return "0 MB";
        if (bytes < 1024L * 1024L) {
            return String.format(java.util.Locale.US, "%.0f KB", bytes / 1024.0);
        }
        if (bytes < 1024L * 1024L * 1024L) {
            return String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
        }
        return String.format(java.util.Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
    }

    public static String formatDuration(long seconds) {
        long total = Math.max(0L, seconds);
        long h = total / 3600;
        long m = (total % 3600) / 60;
        long s = total % 60;
        if (h > 0) {
            return String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s);
        }
        return String.format(java.util.Locale.US, "%d:%02d", m, s);
    }
}
