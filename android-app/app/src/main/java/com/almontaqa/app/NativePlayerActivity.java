package com.almontaqa.app;

import android.app.PictureInPictureParams;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.text.TextUtils;
import android.util.Rational;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.ui.PlayerView;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@OptIn(markerClass = UnstableApi.class)
public class NativePlayerActivity extends AppCompatActivity {

    public static final String EXTRA_VIDEO_ID = "video_id";
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_CHANNEL = "channel";
    public static final String EXTRA_CATEGORY = "category";
    public static final String EXTRA_LIBRARY_TYPE = "library_type";
    public static final String EXTRA_PLAYLIST_ID = "playlist_id";
    public static final String EXTRA_USER_ID = "user_id";
    public static final String EXTRA_DURATION = "duration";
    public static final String EXTRA_OFFLINE_MODE = "offline_mode";
    public static final String EXTRA_EXTERNAL_SHARE = "external_share";

    private PlaybackService playbackService;
    private boolean serviceBound = false;
    private PlayerView playerView;
    private LinearLayout rootLayout;
    private LinearLayout topBar;
    private LinearLayout actionBar;
    private LinearLayout audioBanner;
    private ProgressBar loadingSpinner;
    private TextView titleView;
    private TextView subtitleView;
    private TextView audioOnlyBtn;
    private TextView qualityBtn;
    private TextView speedBtn;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private boolean isAudioOnly = false;
    private boolean isLandscape = false;
    private float currentSpeed = 1.0f;
    private YouTubeExtractor.ExtractedMedia extractedMedia;
    private YouTubeExtractor.StreamOption activeOption;

    private String reqVideoId = "";
    private String reqTitle = "";
    private String reqChannel = "";
    private String reqCategory = "";
    private String reqLibraryType = "video";
    private Long reqPlaylistId = null;
    private long reqUserId = 0L;
    private long reqDuration = 0L;
    private boolean reqOffline = false;
    private boolean reqExternalShare = false;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            PlaybackService.LocalBinder binder = (PlaybackService.LocalBinder) service;
            playbackService = binder.getService();
            serviceBound = true;
            playerView.setPlayer(playbackService.getPlayer());
            beginPlayback();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            serviceBound = false;
            playbackService = null;
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.parseColor("#090B0F"));
        getWindow().setNavigationBarColor(Color.parseColor("#090B0F"));
        WindowInsetsControllerCompat controller = new WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView());
        controller.setAppearanceLightStatusBars(false);
        controller.setAppearanceLightNavigationBars(false);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        readIntentExtras(getIntent());
        buildUi();

        Intent serviceIntent = new Intent(this, PlaybackService.class);
        try {
            ContextCompat.startForegroundService(this, serviceIntent);
        } catch (Exception ignored) {
            try { startService(serviceIntent); } catch (Exception ignored2) {}
        }
        bindService(serviceIntent, connection, Context.BIND_AUTO_CREATE);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        readIntentExtras(intent);
        titleView.setText(reqTitle.isEmpty() ? "جارٍ التشغيل…" : reqTitle);
        subtitleView.setText(reqChannel);
        if (serviceBound && playbackService != null) {
            beginPlayback();
        }
    }

    private void readIntentExtras(Intent intent) {
        if (intent == null) return;
        reqVideoId = str(intent.getStringExtra(EXTRA_VIDEO_ID));
        reqTitle = str(intent.getStringExtra(EXTRA_TITLE));
        reqChannel = str(intent.getStringExtra(EXTRA_CHANNEL));
        reqCategory = str(intent.getStringExtra(EXTRA_CATEGORY));
        reqLibraryType = str(intent.getStringExtra(EXTRA_LIBRARY_TYPE));
        if (reqLibraryType.isEmpty()) reqLibraryType = "video";
        long pl = intent.getLongExtra(EXTRA_PLAYLIST_ID, -1L);
        reqPlaylistId = pl > 0 ? pl : null;
        reqUserId = intent.getLongExtra(EXTRA_USER_ID, OfflineStore.getCurrentUserId(this));
        reqDuration = intent.getLongExtra(EXTRA_DURATION, 0L);
        reqOffline = intent.getBooleanExtra(EXTRA_OFFLINE_MODE, false);
        reqExternalShare = intent.getBooleanExtra(EXTRA_EXTERNAL_SHARE, false);
    }

    private String str(String v) { return v == null ? "" : v; }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()
        ));
    }

    private GradientDrawable pillBg(String hex, String strokeHex) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(hex));
        gd.setCornerRadius(dp(10));
        if (strokeHex != null) gd.setStroke(dp(1), Color.parseColor(strokeHex));
        return gd;
    }

    private TextView makeChipButton(String text, View.OnClickListener listener) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.parseColor("#E2E8F0"));
        tv.setTextSize(12.5f);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(12), dp(8), dp(12), dp(8));
        tv.setBackground(pillBg("#171B24", "#2B3445"));
        tv.setOnClickListener(listener);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.setMarginEnd(dp(8));
        tv.setLayoutParams(lp);
        return tv;
    }

    private void buildUi() {
        rootLayout = new LinearLayout(this);
        LinearLayout root = rootLayout;
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#090B0F"));
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        // Top Bar
        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(12), dp(10), dp(12), dp(10));
        topBar.setBackgroundColor(Color.parseColor("#0F131A"));

        TextView backBtn = new TextView(this);
        backBtn.setText("رجوع");
        backBtn.setTextColor(Color.parseColor("#F1F5F9"));
        backBtn.setTextSize(13f);
        backBtn.setTypeface(null, Typeface.BOLD);
        backBtn.setPadding(dp(12), dp(7), dp(12), dp(7));
        backBtn.setBackground(pillBg("#1A202D", "#2E384A"));
        backBtn.setOnClickListener(v -> finish());
        topBar.addView(backBtn);

        LinearLayout titleWrap = new LinearLayout(this);
        titleWrap.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams twp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        twp.setMarginStart(dp(10));
        titleWrap.setLayoutParams(twp);

        titleView = new TextView(this);
        titleView.setText(reqTitle.isEmpty() ? "جارٍ تحميل الفيديو…" : reqTitle);
        titleView.setTextColor(Color.parseColor("#F8FAFC"));
        titleView.setTextSize(14.5f);
        titleView.setTypeface(null, Typeface.BOLD);
        titleView.setMaxLines(1);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleWrap.addView(titleView);

        subtitleView = new TextView(this);
        subtitleView.setText(reqChannel);
        subtitleView.setTextColor(Color.parseColor("#94A3B8"));
        subtitleView.setTextSize(11.5f);
        subtitleView.setMaxLines(1);
        subtitleView.setEllipsize(TextUtils.TruncateAt.END);
        titleWrap.addView(subtitleView);
        topBar.addView(titleWrap);

        root.addView(topBar);

        // Video Stage
        FrameLayout stage = new FrameLayout(this);
        stage.setLayoutParams(new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ));
        stage.setBackgroundColor(Color.BLACK);

        playerView = new PlayerView(this);
        playerView.setLayoutParams(new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ));
        playerView.setUseController(true);
        playerView.setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING);
        playerView.setControllerShowTimeoutMs(3000);
        stage.addView(playerView);

        // Audio-Only calm banner
        audioBanner = new LinearLayout(this);
        audioBanner.setOrientation(LinearLayout.VERTICAL);
        audioBanner.setGravity(Gravity.CENTER);
        audioBanner.setBackgroundColor(Color.parseColor("#0B0F17"));
        audioBanner.setVisibility(View.GONE);
        TextView abIcon = new TextView(this);
        abIcon.setText("وضع الصوت فقط");
        abIcon.setTextColor(Color.parseColor("#2DD4BF"));
        abIcon.setTextSize(20f);
        abIcon.setTypeface(null, Typeface.BOLD);
        abIcon.setGravity(Gravity.CENTER);
        TextView abSub = new TextView(this);
        abSub.setText("يمكنك قفل الشاشة أو الخروج لتطبيق آخر وسيستمر التشغيل في الخلفية");
        abSub.setTextColor(Color.parseColor("#94A3B8"));
        abSub.setTextSize(13f);
        abSub.setGravity(Gravity.CENTER);
        abSub.setPadding(dp(28), dp(10), dp(28), 0);
        audioBanner.addView(abIcon);
        audioBanner.addView(abSub);
        stage.addView(audioBanner, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ));

        loadingSpinner = new ProgressBar(this);
        FrameLayout.LayoutParams spLp = new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER);
        loadingSpinner.setLayoutParams(spLp);
        loadingSpinner.setVisibility(View.VISIBLE);
        stage.addView(loadingSpinner);

        root.addView(stage);

        // Bottom Quick Action Strip (Audio-only, PiP, Quality, Speed, Rotate, Download)
        android.widget.HorizontalScrollView scroll = new android.widget.HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setBackgroundColor(Color.parseColor("#0F131A"));

        actionBar = new LinearLayout(this);
        actionBar.setOrientation(LinearLayout.HORIZONTAL);
        actionBar.setGravity(Gravity.CENTER_VERTICAL);
        actionBar.setPadding(dp(12), dp(10), dp(12), dp(12));

        audioOnlyBtn = makeChipButton("صوت فقط", v -> toggleAudioOnly());
        qualityBtn = makeChipButton(reqOffline ? "أوفلاين" : "الجودة", v -> showQualityPicker());
        speedBtn = makeChipButton("1x", v -> showSpeedPicker());
        TextView pipBtn = makeChipButton("صورة مصغّرة", v -> enterPipNow());
        TextView rotateBtn = makeChipButton("تدوير", v -> toggleOrientation());
        TextView downloadBtn = makeChipButton("تحميل أوفلاين", v -> showDownloadPicker());

        actionBar.addView(audioOnlyBtn);
        actionBar.addView(qualityBtn);
        actionBar.addView(speedBtn);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) actionBar.addView(pipBtn);
        actionBar.addView(rotateBtn);
        if (!reqOffline) actionBar.addView(downloadBtn);

        scroll.addView(actionBar);
        root.addView(scroll);

        setContentView(root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, windowInsets) -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode()) {
                v.setPadding(0, 0, 0, 0);
            } else {
                Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
                v.setPadding(insets.left, insets.top, insets.right, insets.bottom);
            }
            return WindowInsetsCompat.CONSUMED;
        });
    }

    private void beginPlayback() {
        if (playbackService == null || reqVideoId.isEmpty()) return;

        // Always check offline store first so downloaded videos play instantaneously even online!
        OfflineStore.OfflineItem offlineItem = OfflineStore.findItem(this, reqUserId, reqVideoId);
        if (offlineItem != null) {
            reqOffline = true;
            loadingSpinner.setVisibility(View.GONE);
            titleView.setText(offlineItem.title);
            subtitleView.setText(offlineItem.channel + " · أوفلاين (" + offlineItem.qualityLabel + ")");
            qualityBtn.setText("أوفلاين · " + offlineItem.qualityLabel);
            isAudioOnly = offlineItem.isAudioOnly;
            audioBanner.setVisibility(isAudioOnly ? View.VISIBLE : View.GONE);
            playbackService.startOfflinePlayback(offlineItem, reqUserId);
            return;
        }

        // Extract online streams in background
        loadingSpinner.setVisibility(View.VISIBLE);
        executor.execute(() -> {
            try {
                YouTubeExtractor.ExtractedMedia media = YouTubeExtractor.extract(reqVideoId);
                if (media.options.isEmpty()) {
                    throw new IllegalStateException("No playable streams found");
                }
                YouTubeExtractor.StreamOption preferred = media.findPreferredPlaybackOption(720);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || playbackService == null) return;
                    extractedMedia = media;
                    activeOption = preferred;
                    loadingSpinner.setVisibility(View.GONE);
                    if (reqTitle.isEmpty()) reqTitle = media.title;
                    if (reqChannel.isEmpty()) reqChannel = media.channelName;
                    if (reqDuration <= 0) reqDuration = media.durationSeconds;
                    titleView.setText(reqTitle);
                    subtitleView.setText(reqChannel);
                    qualityBtn.setText(preferred.shortLabel);
                    isAudioOnly = preferred.audioOnly;
                    audioBanner.setVisibility(isAudioOnly ? View.VISIBLE : View.GONE);
                    audioOnlyBtn.setText(isAudioOnly ? "عودة للفيديو" : "صوت فقط");

                    PlaybackService.PlaybackContext ctx = new PlaybackService.PlaybackContext();
                    ctx.videoId = reqVideoId;
                    ctx.title = reqTitle;
                    ctx.channel = reqChannel;
                    ctx.category = reqCategory;
                    ctx.libraryType = reqLibraryType;
                    ctx.playlistId = reqPlaylistId;
                    ctx.userId = reqUserId;
                    ctx.durationSeconds = reqDuration;
                    ctx.fromExternalShare = reqExternalShare;
                    ctx.extracted = media;
                    playbackService.startOnlinePlayback(ctx, preferred, 0L);
                });
            } catch (Exception e) {
                android.util.Log.e("AlmontaqaExtract", "Playback extract failed for " + reqVideoId, e);
                runOnUiThread(() -> triggerFallbackToWebView());
            }
        });
    }

    private void triggerFallbackToWebView() {
        if (isFinishing() || isDestroyed()) return;
        Toast.makeText(this, "تم التحويل للمشغّل المضمّن لهذا الفيديو", Toast.LENGTH_SHORT).show();
        Intent fallback = new Intent(this, MainActivity.class);
        fallback.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        fallback.putExtra(MainActivity.EXTRA_FALLBACK_VIDEO_ID, reqVideoId);
        startActivity(fallback);
        finish();
    }

    private void toggleAudioOnly() {
        if (reqOffline || extractedMedia == null || playbackService == null) {
            Toast.makeText(this, "يمكنك قفل الشاشة مباشرة وسيستمر الصوت في الخلفية", Toast.LENGTH_SHORT).show();
            return;
        }
        long pos = playbackService.getPlayer().getCurrentPosition();
        if (!isAudioOnly) {
            if (extractedMedia.bestAudio == null) return;
            isAudioOnly = true;
            activeOption = extractedMedia.bestAudio;
            audioBanner.setVisibility(View.VISIBLE);
            audioOnlyBtn.setText("عودة للفيديو");
            qualityBtn.setText("صوت فقط");
            playbackService.startOnlinePlayback(playbackService.getCurrentContext(), activeOption, pos);
        } else {
            YouTubeExtractor.StreamOption vid = extractedMedia.findPreferredPlaybackOption(720);
            if (vid == null || vid.audioOnly) return;
            isAudioOnly = false;
            activeOption = vid;
            audioBanner.setVisibility(View.GONE);
            audioOnlyBtn.setText("صوت فقط");
            qualityBtn.setText(vid.shortLabel);
            playbackService.startOnlinePlayback(playbackService.getCurrentContext(), activeOption, pos);
        }
    }

    private void showQualityPicker() {
        if (reqOffline || extractedMedia == null || playbackService == null) return;
        List<YouTubeExtractor.StreamOption> opts = extractedMedia.options;
        String[] labels = new String[opts.size()];
        for (int i = 0; i < opts.size(); i++) {
            labels[i] = opts.get(i).label;
        }
        new AlertDialog.Builder(this)
            .setTitle("اختر جودة التشغيل")
            .setItems(labels, (d, which) -> {
                YouTubeExtractor.StreamOption chosen = opts.get(which);
                long pos = playbackService.getPlayer().getCurrentPosition();
                activeOption = chosen;
                isAudioOnly = chosen.audioOnly;
                audioBanner.setVisibility(isAudioOnly ? View.VISIBLE : View.GONE);
                audioOnlyBtn.setText(isAudioOnly ? "عودة للفيديو" : "صوت فقط");
                qualityBtn.setText(chosen.shortLabel);
                playbackService.startOnlinePlayback(playbackService.getCurrentContext(), chosen, pos);
            })
            .show();
    }

    private void showSpeedPicker() {
        if (playbackService == null) return;
        final float[] speeds = {0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f};
        final String[] labels = {"0.75x", "1x (عادي)", "1.25x", "1.5x", "1.75x", "2x"};
        new AlertDialog.Builder(this)
            .setTitle("سرعة التشغيل")
            .setItems(labels, (d, which) -> {
                currentSpeed = speeds[which];
                playbackService.setPlaybackSpeed(currentSpeed);
                speedBtn.setText(currentSpeed == 1.0f ? "1x" : currentSpeed + "x");
            })
            .show();
    }

    private void showDownloadPicker() {
        if (extractedMedia == null) {
            Toast.makeText(this, "انتظر اكتمال تحميل بيانات الفيديو", Toast.LENGTH_SHORT).show();
            return;
        }
        MainActivity.showStreamDownloadDialog(
            this,
            extractedMedia,
            reqTitle,
            reqChannel,
            reqCategory,
            reqLibraryType,
            reqPlaylistId,
            reqUserId
        );
    }

    private void toggleOrientation() {
        isLandscape = !isLandscape;
        setRequestedOrientation(isLandscape
            ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
    }

    private void enterPipNow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                PictureInPictureParams params = new PictureInPictureParams.Builder()
                    .setAspectRatio(new Rational(16, 9))
                    .build();
                enterPictureInPictureMode(params);
            } catch (Exception ignored) {}
        }
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            && !isAudioOnly
            && playbackService != null
            && playbackService.getPlayer() != null
            && playbackService.getPlayer().isPlaying()) {
            enterPipNow();
        }
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, @NonNull Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        topBar.setVisibility(isInPictureInPictureMode ? View.GONE : View.VISIBLE);
        ((View) actionBar.getParent()).setVisibility(isInPictureInPictureMode ? View.GONE : View.VISIBLE);
        playerView.setUseController(!isInPictureInPictureMode);
        if (rootLayout != null) {
            if (isInPictureInPictureMode) {
                rootLayout.setPadding(0, 0, 0, 0);
            } else {
                ViewCompat.requestApplyInsets(rootLayout);
            }
        }
    }

    @Override
    protected void onDestroy() {
        if (playbackService != null) {
            playbackService.flushWatchTime();
        }
        if (serviceBound) {
            unbindService(connection);
            serviceBound = false;
        }
        executor.shutdownNow();
        super.onDestroy();
    }
}
