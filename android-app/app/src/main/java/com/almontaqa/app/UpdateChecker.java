package com.almontaqa.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import androidx.appcompat.app.AlertDialog;

import org.json.JSONObject;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.Request;
import okhttp3.Response;

public final class UpdateChecker {

    private static final String PREF = "almontaqa_updates";
    private static final String KEY_LAST_CHECK = "last_check_ms";
    private static final long CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L; // 24h
    private static final Pattern VERSION_CODE_PATTERN = Pattern.compile("versionCode\\s*[:=]\\s*(\\d+)");
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private UpdateChecker() {}

    public static void checkIfDue(Activity activity) {
        if (activity == null || activity.isFinishing()) return;
        SharedPreferences prefs = activity.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        long last = prefs.getLong(KEY_LAST_CHECK, 0L);
        long now = System.currentTimeMillis();
        if (now - last < CHECK_INTERVAL_MS) return;
        prefs.edit().putLong(KEY_LAST_CHECK, now).apply();

        EXECUTOR.execute(() -> {
            try {
                Request req = new Request.Builder()
                    .url(BuildConfig.RELEASE_API_URL)
                    .addHeader("Accept", "application/vnd.github+json")
                    .addHeader("User-Agent", "AlmontaqaAndroid/" + BuildConfig.VERSION_NAME)
                    .build();
                try (Response resp = OkHttpDownloader.getInstance().getClient().newCall(req).execute()) {
                    if (!resp.isSuccessful() || resp.body() == null) return;
                    JSONObject obj = new JSONObject(resp.body().string());
                    String body = obj.optString("body", "");
                    Matcher m = VERSION_CODE_PATTERN.matcher(body);
                    if (!m.find()) return;
                    int remoteCode = Integer.parseInt(m.group(1));
                    if (remoteCode > BuildConfig.VERSION_CODE) {
                        MAIN.post(() -> {
                            if (activity.isFinishing() || activity.isDestroyed()) return;
                            new AlertDialog.Builder(activity)
                                .setTitle("يتوفر تحديث جديد")
                                .setMessage("يوجد إصدار أحدث من تطبيق «المُنْتَقَى» يتضمن تحسينات وإصلاحات جديدة. هل تريد تحميله الآن؟")
                                .setPositiveButton("تحميل التحديث", (d, w) -> {
                                    try {
                                        activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.APK_DOWNLOAD_URL)));
                                    } catch (Exception ignored) {}
                                })
                                .setNegativeButton("لاحقًا", null)
                                .show();
                        });
                    }
                }
            } catch (Exception ignored) {}
        });
    }
}
