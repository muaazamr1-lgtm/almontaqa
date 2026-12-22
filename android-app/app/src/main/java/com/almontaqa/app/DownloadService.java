package com.almontaqa.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.Dispatcher;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

public class DownloadService extends Service {

    private static final String TAG = "AlmontaqaDownload";
    public static final String CHANNEL_ID = "almontaqa_downloads";
    public static final String ACTION_ENQUEUE = "com.almontaqa.app.action.DOWNLOAD_ENQUEUE";
    public static final String ACTION_CANCEL = "com.almontaqa.app.action.DOWNLOAD_CANCEL";
    public static final String BROADCAST_DOWNLOADS_CHANGED = "com.almontaqa.app.DOWNLOADS_CHANGED";

    public static final String EXTRA_VIDEO_ID = "video_id";
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_CHANNEL = "channel";
    public static final String EXTRA_CATEGORY = "category";
    public static final String EXTRA_LIBRARY_TYPE = "library_type";
    public static final String EXTRA_PLAYLIST_ID = "playlist_id";
    public static final String EXTRA_USER_ID = "user_id";
    public static final String EXTRA_DURATION = "duration";
    public static final String EXTRA_THUMB_URL = "thumb_url";
    public static final String EXTRA_QUALITY_LABEL = "quality_label";
    public static final String EXTRA_AUDIO_ONLY = "audio_only";
    public static final String EXTRA_ADAPTIVE = "adaptive";
    public static final String EXTRA_VIDEO_URL = "video_url";
    public static final String EXTRA_AUDIO_URL = "audio_url";

    private static final int NOTIF_ID = 4102;
    private static final long NOTIFY_INTERVAL_MS = 450L;
    private static final int PARALLEL_WORKERS = 4;
    private static final int SMALL_CHUNK_BYTES = 512 * 1024;      // 512 KB for files <= 8 MB
    private static final int LARGE_CHUNK_BYTES = 1536 * 1024;     // 1.5 MB for larger files
    private static final long SMALL_FILE_THRESHOLD = 8L * 1024L * 1024L;

    private static final String ANDROID_YT_UA = "com.google.android.youtube/19.45.38 (Linux; U; Android 14) gzip";
    private static final String IOS_YT_UA = "com.google.ios.youtube/19.45.4 (iPhone16,2; U; CPU iOS 18_1_0 like Mac OS X;)";
    private static final Pattern CLEN_PATTERN = Pattern.compile("[?&]clen=(\\d+)");
    private static final Pattern CONTENT_RANGE_TOTAL_PATTERN = Pattern.compile("/(\\d+)\\s*$");

    private final ConcurrentLinkedQueue<Intent> queue = new ConcurrentLinkedQueue<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean cancelRequested = new AtomicBoolean(false);
    private final Handler main = new Handler(Looper.getMainLooper());
    private NotificationManager notificationManager;
    private OkHttpClient downloadClient;
    private OkHttpClient thumbClient;

    private static final class ByteChunk {
        final long start;
        final long end;
        final int rn;

        ByteChunk(long start, long end, int rn) {
            this.start = start;
            this.end = end;
            this.rn = rn;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        notificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        Dispatcher dispatcher = new Dispatcher();
        dispatcher.setMaxRequests(16);
        dispatcher.setMaxRequestsPerHost(8);
        downloadClient = new OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build();
        thumbClient = downloadClient.newBuilder()
            .callTimeout(6, TimeUnit.SECONDS)
            .build();
        createChannel();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && notificationManager != null) {
            NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID,
                getString(R.string.download_channel_name),
                NotificationManager.IMPORTANCE_LOW
            );
            ch.setShowBadge(false);
            notificationManager.createNotificationChannel(ch);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_NOT_STICKY;
        String action = intent.getAction();
        if (ACTION_CANCEL.equals(action)) {
            cancelRequested.set(true);
            queue.clear();
            return START_NOT_STICKY;
        }
        if (ACTION_ENQUEUE.equals(action)) {
            queue.add(intent);
            startForegroundSafely(buildNotification("جارٍ تجهيز التحميل…", "", 0, true));
            processNext();
        }
        return START_NOT_STICKY;
    }

    private void startForegroundSafely(Notification notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(NOTIF_ID, notification);
            }
        } catch (Exception ignored) {
            try { startForeground(NOTIF_ID, notification); } catch (Exception ignored2) {}
        }
    }

    private void processNext() {
        if (!running.compareAndSet(false, true)) return;
        worker.execute(() -> {
            try {
                Intent job;
                while ((job = queue.poll()) != null) {
                    cancelRequested.set(false);
                    handleJob(job);
                }
            } finally {
                running.set(false);
                if (queue.isEmpty()) {
                    main.post(() -> {
                        stopForeground(STOP_FOREGROUND_REMOVE);
                        stopSelf();
                    });
                } else {
                    processNext();
                }
            }
        });
    }

    private void handleJob(Intent job) {
        String videoId = job.getStringExtra(EXTRA_VIDEO_ID);
        String title = job.getStringExtra(EXTRA_TITLE);
        String channel = job.getStringExtra(EXTRA_CHANNEL);
        String category = job.getStringExtra(EXTRA_CATEGORY);
        String libraryType = job.getStringExtra(EXTRA_LIBRARY_TYPE);
        long playlistIdRaw = job.getLongExtra(EXTRA_PLAYLIST_ID, -1L);
        Long playlistId = playlistIdRaw > 0 ? playlistIdRaw : null;
        long userId = job.getLongExtra(EXTRA_USER_ID, 0L);
        long duration = job.getLongExtra(EXTRA_DURATION, 0L);
        String thumbUrl = job.getStringExtra(EXTRA_THUMB_URL);
        String qualityLabel = job.getStringExtra(EXTRA_QUALITY_LABEL);
        boolean audioOnly = job.getBooleanExtra(EXTRA_AUDIO_ONLY, false);
        boolean adaptive = job.getBooleanExtra(EXTRA_ADAPTIVE, false);
        String videoUrl = job.getStringExtra(EXTRA_VIDEO_URL);
        String audioUrl = job.getStringExtra(EXTRA_AUDIO_URL);

        if (videoId == null || videoId.isEmpty()) return;
        if (title == null || title.isEmpty()) title = "فيديو المُنْتَقَى";

        File userDir = OfflineStore.getUserDir(this, userId);
        String ext = audioOnly ? ".m4a" : ".mp4";
        File finalFile = new File(userDir, videoId + ext);
        File thumbFile = new File(userDir, videoId + ".jpg");
        File vTmp = new File(userDir, videoId + ".v.tmp");
        File aTmp = new File(userDir, videoId + ".a.tmp");
        File singleTmp = new File(userDir, videoId + ".part");

        try {
            updateNotification("جارٍ تحميل: " + title, "", 0, true);

            if (audioOnly) {
                if (audioUrl == null || audioUrl.isEmpty()) throw new IOException("رابط الصوت غير متاح");
                downloadToFile(audioUrl, singleTmp, title, 0, 100);
                if (cancelRequested.get()) throw new IOException("cancelled");
                if (finalFile.exists()) { //noinspection ResultOfMethodCallIgnored
                    finalFile.delete();
                }
                if (!singleTmp.renameTo(finalFile)) throw new IOException("تعذر حفظ الملف الصوتي");
            } else if (adaptive) {
                if (videoUrl == null || audioUrl == null) throw new IOException("روابط الجودة غير مكتملة");
                downloadToFile(videoUrl, vTmp, title, 0, 72);
                if (cancelRequested.get()) throw new IOException("cancelled");
                downloadToFile(audioUrl, aTmp, title, 72, 92);
                if (cancelRequested.get()) throw new IOException("cancelled");
                updateNotification("جارٍ دمج الفيديو والصوت: " + title, "", 95, true);
                File muxTmp = new File(userDir, videoId + ".mux.mp4");
                MediaMuxerHelper.mux(vTmp, aTmp, muxTmp);
                //noinspection ResultOfMethodCallIgnored
                vTmp.delete();
                //noinspection ResultOfMethodCallIgnored
                aTmp.delete();
                if (finalFile.exists()) { //noinspection ResultOfMethodCallIgnored
                    finalFile.delete();
                }
                if (!muxTmp.renameTo(finalFile)) throw new IOException("تعذر حفظ الفيديو المدمج");
            } else {
                if (videoUrl == null || videoUrl.isEmpty()) throw new IOException("رابط الفيديو غير متاح");
                downloadToFile(videoUrl, singleTmp, title, 0, 100);
                if (cancelRequested.get()) throw new IOException("cancelled");
                if (finalFile.exists()) { //noinspection ResultOfMethodCallIgnored
                    finalFile.delete();
                }
                if (!singleTmp.renameTo(finalFile)) throw new IOException("تعذر حفظ ملف الفيديو");
            }

            // Download thumbnail AFTER media succeeds (best effort, never blocks media download)
            if (thumbUrl != null && !thumbUrl.isEmpty()) {
                try {
                    downloadThumbnailFast(thumbUrl, thumbFile);
                } catch (Exception ignored) {}
            }

            OfflineStore.OfflineItem item = new OfflineStore.OfflineItem();
            item.videoId = videoId;
            item.userId = userId;
            item.title = title;
            item.channel = channel != null ? channel : "";
            item.category = category != null ? category : "";
            item.libraryType = libraryType != null ? libraryType : "video";
            item.playlistId = playlistId;
            item.durationSeconds = duration;
            item.qualityLabel = qualityLabel != null ? qualityLabel : (audioOnly ? "صوت فقط" : "فيديو");
            item.isAudioOnly = audioOnly;
            item.filePath = finalFile.getAbsolutePath();
            item.thumbPath = thumbFile.exists() ? thumbFile.getAbsolutePath() : "";
            item.fileSizeBytes = finalFile.length();
            item.downloadedAt = System.currentTimeMillis() / 1000L;
            OfflineStore.putItem(this, item);

            sendBroadcast(new Intent(BROADCAST_DOWNLOADS_CHANGED).setPackage(getPackageName()));
            showDoneNotification(title, item.qualityLabel);
            final String doneTitle = title;
            main.post(() -> Toast.makeText(this, "اكتمل التحميل أوفلاين: " + doneTitle, Toast.LENGTH_SHORT).show());

        } catch (Exception e) {
            Log.e(TAG, "Failed: " + title, e);
            //noinspection ResultOfMethodCallIgnored
            vTmp.delete();
            //noinspection ResultOfMethodCallIgnored
            aTmp.delete();
            //noinspection ResultOfMethodCallIgnored
            singleTmp.delete();
            if (!cancelRequested.get()) {
                String reason = e.getMessage() != null ? e.getMessage().trim() : e.getClass().getSimpleName();
                if (reason.length() > 70) reason = reason.substring(0, 70) + "…";
                final String msg = "تعذر تحميل: " + title + " (" + reason + ")";
                main.post(() -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show());
            }
        }
    }

    private void downloadThumbnailFast(String url, File dst) throws IOException {
        Request req = new Request.Builder()
            .url(url)
            .addHeader("User-Agent", OkHttpDownloader.USER_AGENT)
            .build();
        try (Response resp = thumbClient.newCall(req).execute()) {
            if (!resp.isSuccessful() || resp.body() == null) return;
            try (InputStream in = resp.body().byteStream(); FileOutputStream out = new FileOutputStream(dst)) {
                byte[] buf = new byte[16 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
                out.flush();
            }
        }
    }

    private static String resolveUserAgent(String url) {
        if (url != null) {
            if (url.contains("c=ANDROID")) return ANDROID_YT_UA;
            if (url.contains("c=IOS")) return IOS_YT_UA;
        }
        return OkHttpDownloader.USER_AGENT;
    }

    private static boolean isGoogleVideoUrl(String url) {
        return url != null && url.contains("googlevideo.com");
    }

    private static long extractClen(String url) {
        if (url == null) return -1L;
        Matcher m = CLEN_PATTERN.matcher(url);
        if (m.find()) {
            try {
                long v = Long.parseLong(m.group(1));
                return v > 0 ? v : -1L;
            } catch (NumberFormatException ignored) {}
        }
        return -1L;
    }

    private static String buildYoutubeRangeUrl(String baseUrl, long start, long end, int rn) {
        // Remove any existing range= or rn= query params cleanly
        String cleaned = baseUrl
            .replaceAll("([?&])range=[^&]*&?", "$1")
            .replaceAll("([?&])rn=[^&]*&?", "$1");
        while (cleaned.endsWith("&") || cleaned.endsWith("?")) {
            cleaned = cleaned.substring(0, cleaned.length() - 1);
        }
        String sep = cleaned.contains("?") ? "&" : "?";
        return cleaned + sep + "range=" + start + "-" + end + "&rn=" + rn;
    }

    private long probeTotalBytes(String url, String ua) {
        long clen = extractClen(url);
        if (clen > 0) return clen;
        Request req = new Request.Builder()
            .url(url)
            .addHeader("User-Agent", ua)
            .addHeader("Range", "bytes=0-0")
            .build();
        try (Response resp = downloadClient.newCall(req).execute()) {
            if (resp.code() == 206) {
                String cr = resp.header("Content-Range");
                if (cr != null) {
                    Matcher m = CONTENT_RANGE_TOTAL_PATTERN.matcher(cr);
                    if (m.find()) {
                        long total = Long.parseLong(m.group(1));
                        if (total > 0) return total;
                    }
                }
            } else if (resp.code() == 200 && resp.body() != null) {
                long len = resp.body().contentLength();
                if (len > 0) return len;
            }
        } catch (Exception ignored) {}
        return -1L;
    }

    private static String formatSpeed(long bytesDone, long elapsedMs) {
        if (elapsedMs < 250 || bytesDone <= 0) return "";
        double bytesPerSec = (bytesDone * 1000.0) / elapsedMs;
        if (bytesPerSec >= 1024.0 * 1024.0) {
            return String.format(Locale.US, "%.1f MB/s", bytesPerSec / (1024.0 * 1024.0));
        }
        return String.format(Locale.US, "%.0f KB/s", bytesPerSec / 1024.0);
    }

    private void downloadToFile(String url, File dst, String title, int startPct, int endPct) throws IOException {
        String ua = resolveUserAgent(url);
        if (isGoogleVideoUrl(url)) {
            long totalBytes = probeTotalBytes(url, ua);
            if (totalBytes > 0) {
                downloadChunkedParallel(url, ua, dst, title, totalBytes, startPct, endPct);
                return;
            }
        }
        downloadSingleStream(url, ua, dst, title, startPct, endPct);
    }

    private void downloadChunkedParallel(
        String url,
        String ua,
        File dst,
        String title,
        long totalBytes,
        int startPct,
        int endPct
    ) throws IOException {
        int chunkSize = totalBytes <= SMALL_FILE_THRESHOLD ? SMALL_CHUNK_BYTES : LARGE_CHUNK_BYTES;
        List<ByteChunk> chunks = new ArrayList<>();
        int rn = 1;
        for (long pos = 0; pos < totalBytes; pos += chunkSize) {
            long end = Math.min(pos + chunkSize - 1, totalBytes - 1);
            chunks.add(new ByteChunk(pos, end, rn++));
        }

        // Pre-allocate destination file so parallel workers write disjoint ranges safely
        try (RandomAccessFile pre = new RandomAccessFile(dst, "rw")) {
            pre.setLength(totalBytes);
        }

        int workers = Math.min(PARALLEL_WORKERS, chunks.size());
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        AtomicInteger nextIndex = new AtomicInteger(0);
        AtomicLong downloadedBytes = new AtomicLong(0L);
        AtomicLong lastNotifyMs = new AtomicLong(0L);
        AtomicReference<Throwable> firstError = new AtomicReference<>(null);
        long startTimeMs = System.currentTimeMillis();

        List<Future<?>> futures = new ArrayList<>(workers);
        try {
            for (int w = 0; w < workers; w++) {
                futures.add(pool.submit(() -> {
                    byte[] buf = new byte[64 * 1024];
                    while (!cancelRequested.get() && firstError.get() == null) {
                        int idx = nextIndex.getAndIncrement();
                        if (idx >= chunks.size()) break;
                        ByteChunk chunk = chunks.get(idx);
                        try {
                            fetchChunkWithRetry(url, ua, dst, chunk, buf, downloadedBytes, totalBytes, title, startPct, endPct, startTimeMs, lastNotifyMs);
                        } catch (Throwable t) {
                            firstError.compareAndSet(null, t);
                            break;
                        }
                    }
                }));
            }
            for (Future<?> f : futures) {
                try {
                    f.get();
                } catch (Exception e) {
                    firstError.compareAndSet(null, e);
                }
            }
        } finally {
            pool.shutdownNow();
        }

        if (cancelRequested.get()) {
            throw new IOException("cancelled");
        }
        Throwable err = firstError.get();
        if (err != null) {
            if (err instanceof IOException) throw (IOException) err;
            throw new IOException(err.getMessage() != null ? err.getMessage() : "فشل تحميل جزء من الملف", err);
        }
        // Final guaranteed 100% update for this file segment
        long elapsed = System.currentTimeMillis() - startTimeMs;
        String speed = formatSpeed(totalBytes, elapsed);
        String detail = OfflineStore.formatBytes(totalBytes) + " / " + OfflineStore.formatBytes(totalBytes)
            + (speed.isEmpty() ? "" : " · " + speed);
        updateNotification(title, detail, endPct, false);
    }

    private void fetchChunkWithRetry(
        String baseUrl,
        String ua,
        File dst,
        ByteChunk chunk,
        byte[] buf,
        AtomicLong downloadedBytes,
        long totalBytes,
        String title,
        int startPct,
        int endPct,
        long startTimeMs,
        AtomicLong lastNotifyMs
    ) throws IOException {
        IOException lastErr = null;
        boolean useHeaderFallback = false;

        for (int attempt = 1; attempt <= 3; attempt++) {
            if (cancelRequested.get()) throw new IOException("cancelled");
            long writtenForChunk = 0L;
            try {
                Request.Builder rb = new Request.Builder()
                    .addHeader("User-Agent", ua)
                    .addHeader("Accept-Encoding", "identity");
                if (!useHeaderFallback) {
                    rb.url(buildYoutubeRangeUrl(baseUrl, chunk.start, chunk.end, chunk.rn));
                } else {
                    rb.url(baseUrl).addHeader("Range", "bytes=" + chunk.start + "-" + chunk.end);
                }

                try (Response resp = downloadClient.newCall(rb.build()).execute()) {
                    int code = resp.code();
                    if (!useHeaderFallback && (code == 400 || code == 403 || code == 416)) {
                        useHeaderFallback = true;
                        throw new IOException("HTTP " + code + " fallback");
                    }
                    if (!resp.isSuccessful()) {
                        throw new IOException("HTTP " + code);
                    }
                    ResponseBody body = resp.body();
                    if (body == null) {
                        throw new IOException("Empty response body");
                    }

                    long expectedLen = chunk.end - chunk.start + 1;
                    try (InputStream in = body.byteStream(); RandomAccessFile raf = new RandomAccessFile(dst, "rw")) {
                        raf.seek(chunk.start);
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            if (cancelRequested.get()) throw new IOException("cancelled");
                            long remain = expectedLen - writtenForChunk;
                            if (remain <= 0) break;
                            int toWrite = (int) Math.min(n, remain);
                            raf.write(buf, 0, toWrite);
                            writtenForChunk += toWrite;

                            long done = downloadedBytes.addAndGet(toWrite);
                            maybeUpdateThrottledProgress(title, done, totalBytes, startPct, endPct, startTimeMs, lastNotifyMs);
                        }
                    }

                    if (writtenForChunk < expectedLen) {
                        throw new IOException("Incomplete chunk (" + writtenForChunk + "/" + expectedLen + ")");
                    }
                    return; // chunk succeeded!
                }
            } catch (IOException e) {
                if (writtenForChunk > 0) {
                    downloadedBytes.addAndGet(-writtenForChunk);
                }
                if (cancelRequested.get()) throw e;
                lastErr = e;
                if (attempt < 3) {
                    try {
                        Thread.sleep(300L * attempt);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new IOException("cancelled", ie);
                    }
                }
            }
        }
        throw lastErr != null ? lastErr : new IOException("تعذر تحميل جزء من الفيديو");
    }

    private void downloadSingleStream(
        String url,
        String ua,
        File dst,
        String title,
        int startPct,
        int endPct
    ) throws IOException {
        Request req = new Request.Builder()
            .url(url)
            .addHeader("User-Agent", ua)
            .build();
        long startTimeMs = System.currentTimeMillis();
        AtomicLong lastNotifyMs = new AtomicLong(0L);
        try (Response resp = downloadClient.newCall(req).execute()) {
            if (!resp.isSuccessful()) throw new IOException("HTTP " + resp.code());
            ResponseBody body = resp.body();
            if (body == null) throw new IOException("Empty response body");
            long total = body.contentLength();
            long read = 0L;
            try (InputStream in = body.byteStream(); FileOutputStream out = new FileOutputStream(dst)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (cancelRequested.get()) throw new IOException("cancelled");
                    out.write(buf, 0, n);
                    read += n;
                    maybeUpdateThrottledProgress(title, read, total, startPct, endPct, startTimeMs, lastNotifyMs);
                }
                out.flush();
            }
        }
    }

    private void maybeUpdateThrottledProgress(
        String title,
        long doneBytes,
        long totalBytes,
        int startPct,
        int endPct,
        long startTimeMs,
        AtomicLong lastNotifyMs
    ) {
        long now = System.currentTimeMillis();
        long prev = lastNotifyMs.get();
        if (now - prev < NOTIFY_INTERVAL_MS && doneBytes < totalBytes) return;
        if (!lastNotifyMs.compareAndSet(prev, now)) return;

        long elapsed = now - startTimeMs;
        String speed = formatSpeed(doneBytes, elapsed);
        if (totalBytes > 0 && endPct > startPct) {
            int pct = startPct + (int) Math.min(endPct - startPct, (doneBytes * (endPct - startPct)) / totalBytes);
            String detail = OfflineStore.formatBytes(doneBytes) + " / " + OfflineStore.formatBytes(totalBytes)
                + (speed.isEmpty() ? "" : " · " + speed);
            updateNotification(title, detail, pct, false);
        } else {
            String detail = OfflineStore.formatBytes(doneBytes) + (speed.isEmpty() ? "" : " · " + speed);
            updateNotification(title, detail, 0, true);
        }
    }

    private Notification buildNotification(String titleText, String subText, int progress, boolean indeterminate) {
        Intent cancelIntent = new Intent(this, DownloadService.class).setAction(ACTION_CANCEL);
        PendingIntent cancelPi = PendingIntent.getService(
            this, 1, cancelIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        Intent openIntent = new Intent(this, OfflineLibraryActivity.class);
        PendingIntent openPi = PendingIntent.getActivity(
            this, 2, openIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        NotificationCompat.Builder b = new NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(titleText != null && !titleText.isEmpty() ? titleText : "المُنْتَقَى — التحميلات")
            .setProgress(100, Math.max(0, Math.min(100, progress)), indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPi)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "إلغاء", cancelPi);
        if (subText != null && !subText.isEmpty()) {
            b.setContentText(subText);
        }
        return b.build();
    }

    private void updateNotification(String titleText, String subText, int progress, boolean indeterminate) {
        if (notificationManager != null) {
            notificationManager.notify(NOTIF_ID, buildNotification(titleText, subText, progress, indeterminate));
        }
    }

    private void showDoneNotification(String title, String quality) {
        if (notificationManager == null) return;
        Intent openIntent = new Intent(this, OfflineLibraryActivity.class);
        PendingIntent openPi = PendingIntent.getActivity(
            this, 3, openIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        Notification done = new NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("اكتمل التحميل أوفلاين (" + quality + ")")
            .setContentText(title)
            .setAutoCancel(true)
            .setContentIntent(openPi)
            .build();
        notificationManager.notify((int) (System.currentTimeMillis() & 0x7FFF) + 5000, done);
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }
}
