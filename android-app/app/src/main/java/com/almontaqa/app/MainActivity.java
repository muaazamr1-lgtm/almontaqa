package com.almontaqa.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import org.json.JSONObject;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    public static final String EXTRA_FALLBACK_VIDEO_ID = "fallback_video_id";

    private FrameLayout rootLayout;
    private WebView webView;
    private FrameLayout customViewContainer;
    private View customView;
    private WebChromeClient.CustomViewCallback customViewCallback;
    private LinearLayout offlineOverlay;
    private long lastBackPressAt = 0L;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private ActivityResultLauncher<String> notifPermLauncher;
    private boolean downloadsReceiverRegistered = false;

    private final BroadcastReceiver downloadsReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (webView != null) {
                webView.post(() -> webView.evaluateJavascript(
                    "if(typeof window.__almontaqaRefreshDownloads==='function')window.__almontaqaRefreshDownloads();",
                    null
                ));
            }
        }
    };

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        notifPermLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(),
            granted -> {}
        );

        applySystemBarTheme(OfflineStore.isDarkTheme(this));

        rootLayout = new FrameLayout(this);
        rootLayout.setLayoutParams(new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ));

        webView = new WebView(this);
        webView.setLayoutParams(new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ));

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setSupportMultipleWindows(false);
        settings.setCacheMode(isNetworkConnected() ? WebSettings.LOAD_DEFAULT : WebSettings.LOAD_CACHE_ELSE_NETWORK);

        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(true);
        cookieManager.setAcceptThirdPartyCookies(webView, true);

        webView.addJavascriptInterface(new AlmontaqaBridge(), "AlmontaqaAndroidBridge");

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return handleUriNavigation(request.getUrl());
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                CookieManager.getInstance().flush();
                if (offlineOverlay.getVisibility() == View.VISIBLE && isNetworkConnected()) {
                    offlineOverlay.setVisibility(View.GONE);
                }
                if (isNetworkConnected()) {
                    WatchTimeSyncManager.flushQueue(MainActivity.this);
                }
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                super.onReceivedError(view, request, error);
                if (request != null && request.isForMainFrame() && !isNetworkConnected()) {
                    showOfflineScreen();
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (customView != null) {
                    callback.onCustomViewHidden();
                    return;
                }
                customView = view;
                customViewCallback = callback;
                customViewContainer.addView(view, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                ));
                customViewContainer.setVisibility(View.VISIBLE);
                webView.setVisibility(View.GONE);
            }

            @Override
            public void onHideCustomView() {
                if (customView == null) return;
                customViewContainer.setVisibility(View.GONE);
                customViewContainer.removeView(customView);
                customView = null;
                if (customViewCallback != null) customViewCallback.onCustomViewHidden();
                customViewCallback = null;
                webView.setVisibility(View.VISIBLE);
            }
        });

        customViewContainer = new FrameLayout(this);
        customViewContainer.setBackgroundColor(Color.BLACK);
        customViewContainer.setVisibility(View.GONE);

        offlineOverlay = buildOfflineOverlay();

        rootLayout.addView(webView);
        rootLayout.addView(customViewContainer);
        rootLayout.addView(offlineOverlay);
        setContentView(rootLayout);
        ViewCompat.setOnApplyWindowInsetsListener(rootLayout, (v, windowInsets) -> {
            Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            v.setPadding(insets.left, insets.top, insets.right, insets.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
        applySystemBarTheme(OfflineStore.isDarkTheme(this));

        IntentFilter filter = new IntentFilter(DownloadService.BROADCAST_DOWNLOADS_CHANGED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(downloadsReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(downloadsReceiver, filter);
        }
        downloadsReceiverRegistered = true;

        if (!isNetworkConnected()) {
            long uid = OfflineStore.getCurrentUserId(this);
            if (!OfflineStore.listItems(this, uid).isEmpty()) {
                startActivity(new Intent(this, OfflineLibraryActivity.class));
            }
            showOfflineScreen();
        } else if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState);
        } else {
            webView.loadUrl(BuildConfig.START_URL);
        }

        handleIncomingIntent(getIntent());
        requestNotifPermissionOnce();
        UpdateChecker.checkIfDue(this);

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (customView != null && webView.getWebChromeClient() != null) {
                    webView.getWebChromeClient().onHideCustomView();
                    return;
                }
                if (webView.canGoBack()) {
                    webView.goBack();
                    return;
                }
                long now = System.currentTimeMillis();
                if (now - lastBackPressAt < 2000L) {
                    finish();
                } else {
                    lastBackPressAt = now;
                    Toast.makeText(MainActivity.this, "اضغط رجوع مرة أخرى للخروج", Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (isNetworkConnected()) {
            WatchTimeSyncManager.flushQueue(this);
        }
        if (webView != null) {
            webView.evaluateJavascript(
                "if(typeof window.__almontaqaRefreshDownloads==='function')window.__almontaqaRefreshDownloads();",
                null
            );
        }
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null) return;

        // 1. Native player fallback to WebView embed
        String fallbackId = intent.getStringExtra(EXTRA_FALLBACK_VIDEO_ID);
        if (fallbackId != null && !fallbackId.isEmpty()) {
            intent.removeExtra(EXTRA_FALLBACK_VIDEO_ID);
            String safeId = fallbackId.replaceAll("[^A-Za-z0-9_-]", "");
            if (!safeId.isEmpty()) {
                webView.postDelayed(() -> webView.evaluateJavascript(
                    "if(typeof window.__almontaqaFallbackPlay==='function')window.__almontaqaFallbackPlay('" + safeId + "');",
                    null
                ), 250);
            }
            return;
        }

        // 2. Incoming Share / View YouTube link
        String action = intent.getAction();
        String incoming = null;
        if (Intent.ACTION_SEND.equals(action) && "text/plain".equals(intent.getType())) {
            incoming = intent.getStringExtra(Intent.EXTRA_TEXT);
        } else if (Intent.ACTION_VIEW.equals(action) && intent.getData() != null) {
            incoming = intent.getData().toString();
        }
        if (incoming == null || incoming.isEmpty()) return;

        String videoId = YouTubeExtractor.extractVideoId(incoming);
        if (videoId == null) return;

        // Child-account protection: never accept external YouTube links
        if (OfflineStore.isChildView(this)) {
            Toast.makeText(this, "الروابط الخارجية غير متاحة لحساب الطفل.", Toast.LENGTH_LONG).show();
            return;
        }

        new AlertDialog.Builder(this)
            .setTitle("فيديو يوتيوب مُشارَك")
            .setMessage("ماذا تريد أن تفعل بهذا الفيديو في «المُنْتَقَى»؟")
            .setPositiveButton("تشغيل الآن", (d, w) -> {
                requestNotifPermissionIfNeeded();
                Intent p = new Intent(this, NativePlayerActivity.class);
                p.putExtra(NativePlayerActivity.EXTRA_VIDEO_ID, videoId);
                p.putExtra(NativePlayerActivity.EXTRA_USER_ID, OfflineStore.getCurrentUserId(this));
                p.putExtra(NativePlayerActivity.EXTRA_EXTERNAL_SHARE, true);
                startActivity(p);
            })
            .setNeutralButton("تحميل أوفلاين", (d, w) -> fetchAndPromptDownload(
                videoId, "", "", "", "video", null, OfflineStore.getCurrentUserId(this)
            ))
            .setNegativeButton("إلغاء", null)
            .show();
    }

    private void requestNotifPermissionOnce() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            android.content.SharedPreferences prefs = getSharedPreferences("almontaqa_prefs", Context.MODE_PRIVATE);
            if (!prefs.getBoolean("notif_prompted", false)) {
                prefs.edit().putBoolean("notif_prompted", true).apply();
                requestNotifPermissionIfNeeded();
            }
        }
    }

    private void requestNotifPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
            }
        }
    }

    private void applySystemBarTheme(boolean isDark) {
        int bg = Color.parseColor(isDark ? "#090B0F" : "#F8FAFC");
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);
        if (rootLayout != null) {
            rootLayout.setBackgroundColor(bg);
        }
        WindowInsetsControllerCompat controller = new WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView());
        controller.setAppearanceLightStatusBars(!isDark);
        controller.setAppearanceLightNavigationBars(!isDark);
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private void showOfflineScreen() {
        offlineOverlay.setVisibility(View.VISIBLE);
    }

    private LinearLayout buildOfflineOverlay() {
        boolean isDark = OfflineStore.isDarkTheme(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setBackgroundColor(Color.parseColor(isDark ? "#090B0F" : "#F8FAFC"));
        box.setPadding(dp(28), dp(28), dp(28), dp(28));
        box.setVisibility(View.GONE);

        TextView title = new TextView(this);
        title.setText(R.string.app_name);
        title.setTextSize(26f);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(Color.parseColor(isDark ? "#F8FAFC" : "#0F172A"));
        title.setGravity(Gravity.CENTER);
        box.addView(title);

        TextView msg = new TextView(this);
        msg.setText("لا يوجد اتصال بالإنترنت حاليًا.\nيمكنك مشاهدة كل الفيديوهات والملفات الصوتية المحمّلة في قسم التحميلات أوفلاين.");
        msg.setTextSize(14.5f);
        msg.setTextColor(Color.parseColor(isDark ? "#8B98AB" : "#64748B"));
        msg.setGravity(Gravity.CENTER);
        msg.setPadding(0, dp(14), 0, dp(28));
        box.addView(msg);

        Button offlineBtn = new Button(this);
        offlineBtn.setText("فتح التحميلات (أوفلاين)");
        offlineBtn.setTextColor(Color.WHITE);
        GradientDrawable primaryBg = new GradientDrawable();
        primaryBg.setColor(Color.parseColor("#0D9488"));
        primaryBg.setCornerRadius(dp(12));
        offlineBtn.setBackground(primaryBg);
        offlineBtn.setPadding(dp(24), dp(12), dp(24), dp(12));
        offlineBtn.setOnClickListener(v -> startActivity(new Intent(this, OfflineLibraryActivity.class)));
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        b1.bottomMargin = dp(12);
        box.addView(offlineBtn, b1);

        Button retryBtn = new Button(this);
        retryBtn.setText("إعادة المحاولة");
        retryBtn.setTextColor(Color.parseColor(isDark ? "#E2E8F0" : "#0F172A"));
        GradientDrawable secBg = new GradientDrawable();
        secBg.setColor(Color.parseColor(isDark ? "#171B24" : "#FFFFFF"));
        secBg.setStroke(dp(1), Color.parseColor(isDark ? "#2A3445" : "#CBD5E1"));
        secBg.setCornerRadius(dp(12));
        retryBtn.setBackground(secBg);
        retryBtn.setPadding(dp(24), dp(12), dp(24), dp(12));
        retryBtn.setOnClickListener(v -> {
            offlineOverlay.setVisibility(View.GONE);
            webView.getSettings().setCacheMode(isNetworkConnected() ? WebSettings.LOAD_DEFAULT : WebSettings.LOAD_CACHE_ELSE_NETWORK);
            webView.loadUrl(BuildConfig.START_URL);
        });
        box.addView(retryBtn, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ));
        return box;
    }

    private boolean isNetworkConnected() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        Network net = cm.getActiveNetwork();
        if (net == null) return false;
        NetworkCapabilities caps = cm.getNetworkCapabilities(net);
        return caps != null && (
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        );
    }

    private boolean handleUriNavigation(Uri uri) {
        if (uri == null) return false;
        String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase() : "";
        String host = uri.getHost() != null ? uri.getHost().toLowerCase() : "";
        if ("http".equals(scheme) || "https".equals(scheme)) {
            if (BuildConfig.ALLOWED_HOST.equalsIgnoreCase(host)) {
                return false;
            }
            openExternalUri(uri);
            return true;
        }
        if ("mailto".equals(scheme) || "tel".equals(scheme)) {
            openExternalUri(uri);
            return true;
        }
        return false;
    }

    private void openExternalUri(Uri uri) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (Exception ignored) {}
    }

    private void fetchAndPromptDownload(
        String videoId,
        String title,
        String channel,
        String category,
        String libraryType,
        Long playlistId,
        long userId
    ) {
        requestNotifPermissionIfNeeded();
        AlertDialog loading = new AlertDialog.Builder(this)
            .setMessage("جارٍ فحص الجودات المتاحة للتحميل…")
            .setCancelable(false)
            .create();
        loading.show();

        executor.execute(() -> {
            try {
                YouTubeExtractor.ExtractedMedia media = YouTubeExtractor.extract(videoId);
                runOnUiThread(() -> {
                    loading.dismiss();
                    if (isFinishing() || isDestroyed()) return;
                    showStreamDownloadDialog(this, media, title, channel, category, libraryType, playlistId, userId);
                });
            } catch (Exception e) {
                android.util.Log.e("AlmontaqaExtract", "Download extract failed for " + videoId, e);
                String reason = e.getMessage() != null ? e.getMessage().trim() : e.getClass().getSimpleName();
                if (reason.length() > 110) reason = reason.substring(0, 110) + "…";
                String finalReason = reason;
                runOnUiThread(() -> {
                    loading.dismiss();
                    Toast.makeText(this, "تعذر جلب جودات الفيديو: " + finalReason, Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    public static void showStreamDownloadDialog(
        Activity activity,
        YouTubeExtractor.ExtractedMedia media,
        String fallbackTitle,
        String fallbackChannel,
        String category,
        String libraryType,
        Long playlistId,
        long userId
    ) {
        showStreamDownloadDialog(activity, media, fallbackTitle, fallbackChannel, category, libraryType, playlistId, userId, null);
    }

    public static void showStreamDownloadDialog(
        Activity activity,
        YouTubeExtractor.ExtractedMedia media,
        String fallbackTitle,
        String fallbackChannel,
        String category,
        String libraryType,
        Long playlistId,
        long userId,
        YouTubeExtractor.AudioTrackOption preferredAudio
    ) {
        if (media == null || media.options.isEmpty()) {
            Toast.makeText(activity, "لا توجد جودات متاحة للتحميل لهذا الفيديو", Toast.LENGTH_SHORT).show();
            return;
        }
        YouTubeExtractor.AudioTrackOption audioToUse = preferredAudio != null ? preferredAudio : media.defaultAudioTrack;
        List<YouTubeExtractor.StreamOption> opts = media.options;
        List<BottomSheetHelper.SheetItem> sheetItems = new java.util.ArrayList<>();
        for (int i = 0; i < opts.size(); i++) {
            YouTubeExtractor.StreamOption o = opts.get(i);
            String size = o.estimatedBytes > 0 ? "الحجم التقريبي: " + OfflineStore.formatBytes(o.estimatedBytes) : "";
            sheetItems.add(new BottomSheetHelper.SheetItem(o.label, size, false));
        }
        String subtitle = (media.audioTracks.size() > 1 && audioToUse != null)
            ? "الصوت: " + audioToUse.label
            : null;
        String finalTitle = (fallbackTitle != null && !fallbackTitle.isEmpty()) ? fallbackTitle : media.title;
        String finalChannel = (fallbackChannel != null && !fallbackChannel.isEmpty()) ? fallbackChannel : media.channelName;

        BottomSheetHelper.showOptionSheet(
            activity,
            "تحميل أوفلاين",
            subtitle,
            sheetItems,
            which -> {
                YouTubeExtractor.StreamOption opt = media.resolveWithAudioTrack(opts.get(which), audioToUse);
                Intent svc = new Intent(activity, DownloadService.class);
                svc.setAction(DownloadService.ACTION_ENQUEUE);
                svc.putExtra(DownloadService.EXTRA_VIDEO_ID, media.videoId);
                svc.putExtra(DownloadService.EXTRA_TITLE, finalTitle);
                svc.putExtra(DownloadService.EXTRA_CHANNEL, finalChannel);
                svc.putExtra(DownloadService.EXTRA_CATEGORY, category != null ? category : "");
                svc.putExtra(DownloadService.EXTRA_LIBRARY_TYPE, libraryType != null ? libraryType : "video");
                if (playlistId != null) svc.putExtra(DownloadService.EXTRA_PLAYLIST_ID, playlistId);
                svc.putExtra(DownloadService.EXTRA_USER_ID, userId);
                svc.putExtra(DownloadService.EXTRA_DURATION, media.durationSeconds);
                svc.putExtra(DownloadService.EXTRA_THUMB_URL, media.thumbnailUrl);
                svc.putExtra(DownloadService.EXTRA_QUALITY_LABEL, opt.shortLabel);
                svc.putExtra(DownloadService.EXTRA_AUDIO_ONLY, opt.audioOnly);
                svc.putExtra(DownloadService.EXTRA_ADAPTIVE, opt.adaptive);
                svc.putExtra(DownloadService.EXTRA_VIDEO_URL, opt.videoUrl);
                svc.putExtra(DownloadService.EXTRA_AUDIO_URL, opt.audioUrl);
                ContextCompat.startForegroundService(activity, svc);
                Toast.makeText(activity, "بدأ التحميل في الخلفية (" + opt.shortLabel + ")", Toast.LENGTH_SHORT).show();
            }
        );
    }

    public final class AlmontaqaBridge {

        @JavascriptInterface
        public String getAppInfo() {
            try {
                JSONObject o = new JSONObject();
                o.put("isApk", true);
                o.put("versionName", BuildConfig.VERSION_NAME);
                o.put("versionCode", BuildConfig.VERSION_CODE);
                return o.toString();
            } catch (Exception e) {
                return "{\"isApk\":true}";
            }
        }

        @JavascriptInterface
        public void setAccountContext(String json) {
            try {
                JSONObject o = new JSONObject(json);
                long uid = o.optLong("userId", 0L);
                boolean isChild = o.optBoolean("isChildView", false);
                OfflineStore.saveAccountContext(MainActivity.this, uid, isChild);
                if (isNetworkConnected()) {
                    WatchTimeSyncManager.flushQueue(MainActivity.this);
                }
            } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public void syncTheme(boolean isDark) {
            OfflineStore.saveDarkTheme(MainActivity.this, isDark);
            runOnUiThread(() -> applySystemBarTheme(isDark));
        }

        @JavascriptInterface
        public void playVideo(String json) {
            runOnUiThread(() -> {
                try {
                    JSONObject o = new JSONObject(json);
                    String videoId = o.optString("videoId", "");
                    if (videoId.isEmpty()) return;
                    Intent i = new Intent(MainActivity.this, NativePlayerActivity.class);
                    i.putExtra(NativePlayerActivity.EXTRA_VIDEO_ID, videoId);
                    i.putExtra(NativePlayerActivity.EXTRA_TITLE, o.optString("title", ""));
                    i.putExtra(NativePlayerActivity.EXTRA_CHANNEL, o.optString("channel", ""));
                    i.putExtra(NativePlayerActivity.EXTRA_CATEGORY, o.optString("category", ""));
                    i.putExtra(NativePlayerActivity.EXTRA_LIBRARY_TYPE, o.optString("libraryType", "video"));
                    if (o.has("playlistId") && !o.isNull("playlistId")) {
                        i.putExtra(NativePlayerActivity.EXTRA_PLAYLIST_ID, o.optLong("playlistId"));
                    }
                    i.putExtra(NativePlayerActivity.EXTRA_USER_ID, OfflineStore.getCurrentUserId(MainActivity.this));
                    i.putExtra(NativePlayerActivity.EXTRA_DURATION, o.optLong("durationSeconds", 0L));
                    startActivity(i);
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "تعذر فتح المشغّل", Toast.LENGTH_SHORT).show();
                }
            });
        }

        @JavascriptInterface
        public void requestDownload(String json) {
            runOnUiThread(() -> {
                try {
                    JSONObject o = new JSONObject(json);
                    String videoId = o.optString("videoId", "");
                    if (videoId.isEmpty()) return;
                    Long pl = o.has("playlistId") && !o.isNull("playlistId") ? o.optLong("playlistId") : null;
                    fetchAndPromptDownload(
                        videoId,
                        o.optString("title", ""),
                        o.optString("channel", ""),
                        o.optString("category", ""),
                        o.optString("libraryType", "video"),
                        pl,
                        OfflineStore.getCurrentUserId(MainActivity.this)
                    );
                } catch (Exception ignored) {}
            });
        }

        @JavascriptInterface
        public void openOfflineLibrary() {
            runOnUiThread(() -> startActivity(new Intent(MainActivity.this, OfflineLibraryActivity.class)));
        }

        @JavascriptInterface
        public String getDownloadedVideoIds() {
            return OfflineStore.getDownloadedIdsJson(MainActivity.this, OfflineStore.getCurrentUserId(MainActivity.this));
        }
    }

    @Override
    protected void onDestroy() {
        if (downloadsReceiverRegistered) {
            try { unregisterReceiver(downloadsReceiver); } catch (Exception ignored) {}
            downloadsReceiverRegistered = false;
        }
        executor.shutdownNow();
        super.onDestroy();
    }
}
