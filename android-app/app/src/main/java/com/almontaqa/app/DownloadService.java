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
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

public class DownloadService extends Service {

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

    private final ConcurrentLinkedQueue<Intent> queue = new ConcurrentLinkedQueue<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean cancelRequested = new AtomicBoolean(false);
    private final Handler main = new Handler(Looper.getMainLooper());
    private NotificationManager notificationManager;

    @Override
    public void onCreate() {
        super.onCreate();
        notificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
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
            startForegroundSafely(buildNotification("جارٍ تجهيز التحميل…", 0, true));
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
            updateNotification("جارٍ تحميل: " + title, 0, true);

            // Download thumbnail locally (best effort)
            if (thumbUrl != null && !thumbUrl.isEmpty()) {
                try {
                    downloadToFile(thumbUrl, thumbFile, null, 0, 0);
                } catch (Exception ignored) {}
            }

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
                updateNotification("جارٍ دمج الفيديو والصوت: " + title, 95, true);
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
            //noinspection ResultOfMethodCallIgnored
            vTmp.delete();
            //noinspection ResultOfMethodCallIgnored
            aTmp.delete();
            //noinspection ResultOfMethodCallIgnored
            singleTmp.delete();
            if (!cancelRequested.get()) {
                final String msg = "تعذر تحميل: " + title;
                main.post(() -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show());
            }
        }
    }

    private void downloadToFile(String url, File dst, String title, int startPct, int endPct) throws IOException {
        OkHttpClient client = OkHttpDownloader.getInstance().getClient();
        Request req = new Request.Builder()
            .url(url)
            .addHeader("User-Agent", OkHttpDownloader.USER_AGENT)
            .build();
        try (Response resp = client.newCall(req).execute()) {
            if (!resp.isSuccessful()) throw new IOException("HTTP " + resp.code());
            ResponseBody body = resp.body();
            if (body == null) throw new IOException("Empty response body");
            long total = body.contentLength();
            long read = 0L;
            int lastPct = -1;
            try (InputStream in = body.byteStream(); FileOutputStream out = new FileOutputStream(dst)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (cancelRequested.get()) throw new IOException("cancelled");
                    out.write(buf, 0, n);
                    read += n;
                    if (title != null && total > 0 && endPct > startPct) {
                        int pct = startPct + (int) ((read * (endPct - startPct)) / total);
                        if (pct != lastPct && (pct % 2 == 0 || pct == endPct)) {
                            lastPct = pct;
                            updateNotification("جارٍ تحميل: " + title, pct, false);
                        }
                    }
                }
                out.flush();
            }
        }
    }

    private Notification buildNotification(String text, int progress, boolean indeterminate) {
        Intent cancelIntent = new Intent(this, DownloadService.class).setAction(ACTION_CANCEL);
        PendingIntent cancelPi = PendingIntent.getService(
            this, 1, cancelIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        Intent openIntent = new Intent(this, OfflineLibraryActivity.class);
        PendingIntent openPi = PendingIntent.getActivity(
            this, 2, openIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        return new NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("المُنْتَقَى — التحميلات")
            .setContentText(text)
            .setProgress(100, Math.max(0, Math.min(100, progress)), indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPi)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "إلغاء", cancelPi)
            .build();
    }

    private void updateNotification(String text, int progress, boolean indeterminate) {
        if (notificationManager != null) {
            notificationManager.notify(NOTIF_ID, buildNotification(text, progress, indeterminate));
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
