package com.almontaqa.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.webkit.CookieManager;
import android.widget.Toast;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public final class WatchTimeSyncManager {

    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final java.util.Set<String> SHOWN_LIMIT_NOTICES =
        java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    private WatchTimeSyncManager() {}

    public static String todayKey() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
    }

    public static void reportWatchTime(Context ctx, OfflineStore.WatchQueueEntry entry) {
        if (entry == null || entry.seconds <= 0 || entry.videoId == null || entry.videoId.isEmpty()) return;
        Context appCtx = ctx.getApplicationContext();
        EXECUTOR.execute(() -> {
            int status = postEntry(appCtx, entry);
            if (status == 200 || status == 400 || status == 404 || status == 409) {
                OfflineStore.removeQueuedWatchTime(appCtx, entry.sessionId);
            } else {
                OfflineStore.enqueueWatchTime(appCtx, entry);
            }
        });
    }

    public static void flushQueue(Context ctx) {
        Context appCtx = ctx.getApplicationContext();
        EXECUTOR.execute(() -> {
            long currentUser = OfflineStore.getCurrentUserId(appCtx);
            List<OfflineStore.WatchQueueEntry> queue = OfflineStore.getQueuedWatchTime(appCtx);
            for (OfflineStore.WatchQueueEntry entry : queue) {
                if (entry.userId > 0 && currentUser > 0 && entry.userId != currentUser) {
                    continue;
                }
                int status = postEntry(appCtx, entry);
                if (status == 200 || status == 400 || status == 404 || status == 409) {
                    OfflineStore.removeQueuedWatchTime(appCtx, entry.sessionId);
                } else {
                    // Stop flushing on transient network error
                    break;
                }
            }
        });
    }

    private static int postEntry(Context ctx, OfflineStore.WatchQueueEntry entry) {
        try {
            String cookies = CookieManager.getInstance().getCookie(BuildConfig.START_URL);
            if (cookies == null || cookies.isEmpty()) return 401;

            JSONObject payload = new JSONObject();
            payload.put("session_id", entry.sessionId);
            payload.put("video_id", entry.videoId);
            payload.put("seconds", entry.seconds);
            payload.put("watch_date", entry.watchDate != null && !entry.watchDate.isEmpty() ? entry.watchDate : todayKey());
            payload.put("library_type", "collection".equals(entry.libraryType) ? "collection" : "video");
            if ("collection".equals(entry.libraryType) && entry.playlistId != null) {
                payload.put("playlist_id", entry.playlistId);
            }
            if (entry.durationSeconds > 0) {
                payload.put("duration_seconds", entry.durationSeconds);
            }

            OkHttpClient client = OkHttpDownloader.getInstance().getClient();
            Request request = new Request.Builder()
                .url(BuildConfig.START_URL + "/api/me/watch-time")
                .addHeader("Cookie", cookies)
                .addHeader("Content-Type", "application/json")
                .post(RequestBody.create(payload.toString(), JSON))
                .build();

            try (Response response = client.newCall(request).execute()) {
                int code = response.code();
                if (code == 200 && response.body() != null) {
                    String raw = response.body().string();
                    checkLimitNotice(ctx, raw);
                }
                return code;
            }
        } catch (Exception e) {
            return -1;
        }
    }

    private static void checkLimitNotice(Context ctx, String rawJson) {
        try {
            JSONObject obj = new JSONObject(rawJson);
            int limitMin = obj.optInt("limit_minutes", 0);
            int watchedToday = obj.optInt("watched_today", 0);
            if (limitMin > 0 && watchedToday >= limitMin * 60) {
                String catName = obj.optString("category_name", "التصنيف");
                String key = todayKey() + ":" + obj.optString("category_id", catName);
                if (SHOWN_LIMIT_NOTICES.add(key)) {
                    MAIN.post(() -> Toast.makeText(
                        ctx,
                        "انتهى حد وقتك اليوم في «" + catName + "» (" + limitMin + " دقيقة). الفيديو مستمر، انتبه لوقتك.",
                        Toast.LENGTH_LONG
                    ).show());
                }
            }
        } catch (Exception ignored) {}
    }
}
