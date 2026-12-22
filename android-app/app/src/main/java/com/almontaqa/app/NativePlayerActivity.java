package com.almontaqa.app;

import android.app.PictureInPictureParams;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.pm.ActivityInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.util.DisplayMetrics;
import android.util.Rational;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.ui.PlayerView;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import okhttp3.Request;
import okhttp3.Response;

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
    private boolean fallbackTriggered = false;
    private boolean downloadsReceiverRegistered = false;

    private LinearLayout rootLayout;
    private FrameLayout playerStage;
    private PlayerView playerView;
    private View overlayTopBar;
    private View overlayTitleWrap;
    private TextView overlayTitleView;
    private TextView overlaySubtitleView;
    private ImageButton overlayPipBtn;
    private ImageButton overlayFullscreenBtn;
    private FrameLayout audioBanner;
    private ImageView audioThumbView;
    private ProgressBar loadingSpinner;
    private ScrollView infoScroll;
    private TextView titleView;
    private TextView channelAvatar;
    private TextView channelView;
    private View statusDot;
    private TextView statusMetaView;
    private LinearLayout actionBar;

    // Action chip views
    private LinearLayout downloadChip;
    private ImageView downloadIcon;
    private TextView downloadLabel;
    private LinearLayout audioOnlyChip;
    private ImageView audioOnlyIcon;
    private TextView audioOnlyLabel;
    private LinearLayout audioTrackChip;
    private TextView audioTrackLabel;
    private LinearLayout qualityChip;
    private TextView qualityLabel;
    private LinearLayout speedChip;
    private TextView speedLabel;
    private LinearLayout pipChip;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private boolean isAudioOnly = false;
    private boolean isLandscape = false;
    private boolean isDownloadedLocally = false;
    private float currentSpeed = 1.0f;
    private YouTubeExtractor.ExtractedMedia extractedMedia;
    private YouTubeExtractor.StreamOption activeOption;
    private YouTubeExtractor.AudioTrackOption activeAudioTrack;
    private String loadedThumbKey = "";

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

    private final BroadcastReceiver downloadsReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (isFinishing() || isDestroyed()) return;
            OfflineStore.OfflineItem item = OfflineStore.findItem(NativePlayerActivity.this, reqUserId, reqVideoId);
            isDownloadedLocally = (item != null);
            updateDownloadChipStyle();
            updateStatusMeta();
        }
    };

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            PlaybackService.LocalBinder binder = (PlaybackService.LocalBinder) service;
            playbackService = binder.getService();
            serviceBound = true;
            playbackService.setPlaybackErrorListener((videoId, message) -> runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (!reqOffline && !videoId.isEmpty() && videoId.equals(reqVideoId)) {
                    triggerFallbackToWebView();
                }
            }));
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
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        setContentView(R.layout.activity_native_player);
        readIntentExtras(getIntent());
        bindViews();
        buildActionChips();
        updateHeaderText();
        applyOrientationLayout(getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE);

        IntentFilter filter = new IntentFilter(DownloadService.BROADCAST_DOWNLOADS_CHANGED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(downloadsReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(downloadsReceiver, filter);
        }
        downloadsReceiverRegistered = true;

        // Bind ONLY (never startForegroundService before media plays) so MediaSessionService never ANRs!
        Intent bindIntent = new Intent(this, PlaybackService.class);
        bindIntent.setAction(PlaybackService.ACTION_LOCAL_BIND);
        bindService(bindIntent, connection, Context.BIND_AUTO_CREATE);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        fallbackTriggered = false;
        readIntentExtras(intent);
        updateHeaderText();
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

    private String str(String v) {
        return v == null ? "" : v;
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()
        ));
    }

    private GradientDrawable roundBg(String hex, String strokeHex, int radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(hex));
        gd.setCornerRadius(dp(radiusDp));
        if (strokeHex != null) {
            gd.setStroke(dp(1), Color.parseColor(strokeHex));
        }
        return gd;
    }

    private RippleDrawable rippleRoundBg(String hex, String strokeHex, int radiusDp, String rippleHex) {
        GradientDrawable base = roundBg(hex, strokeHex, radiusDp);
        return new RippleDrawable(ColorStateList.valueOf(Color.parseColor(rippleHex)), base, base);
    }

    private void bindViews() {
        rootLayout = findViewById(R.id.rootLayout);
        playerStage = findViewById(R.id.playerStage);
        playerView = findViewById(R.id.playerView);
        overlayTopBar = findViewById(R.id.overlayTopBar);
        overlayTitleWrap = findViewById(R.id.overlayTitleWrap);
        overlayTitleView = findViewById(R.id.overlayTitleView);
        overlaySubtitleView = findViewById(R.id.overlaySubtitleView);
        overlayPipBtn = findViewById(R.id.overlayPipBtn);
        overlayFullscreenBtn = findViewById(R.id.overlayFullscreenBtn);
        audioBanner = findViewById(R.id.audioBanner);
        audioThumbView = findViewById(R.id.audioThumbView);
        loadingSpinner = findViewById(R.id.loadingSpinner);
        infoScroll = findViewById(R.id.infoScroll);
        titleView = findViewById(R.id.titleView);
        channelAvatar = findViewById(R.id.channelAvatar);
        channelView = findViewById(R.id.channelView);
        statusDot = findViewById(R.id.statusDot);
        statusMetaView = findViewById(R.id.statusMetaView);
        actionBar = findViewById(R.id.actionBar);

        // Style rounded avatar, status dots, and calm note card
        GradientDrawable avatarBg = new GradientDrawable();
        avatarBg.setShape(GradientDrawable.OVAL);
        avatarBg.setColor(Color.parseColor("#122B2D"));
        avatarBg.setStroke(dp(1), Color.parseColor("#1E4E52"));
        channelAvatar.setBackground(avatarBg);

        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(Color.parseColor("#2DD4BF"));
        statusDot.setBackground(dotBg);

        View noteDot = findViewById(R.id.noteDot);
        GradientDrawable noteDotBg = new GradientDrawable();
        noteDotBg.setShape(GradientDrawable.OVAL);
        noteDotBg.setColor(Color.parseColor("#2DD4BF"));
        noteDot.setBackground(noteDotBg);

        View noteCard = findViewById(R.id.featureNoteCard);
        noteCard.setBackground(roundBg("#0F141D", "#1A2232", 16));

        playerView.setControllerShowTimeoutMs(3000);
        playerView.setControllerVisibilityListener((PlayerView.ControllerVisibilityListener) visibility -> {
            if (isInPip()) {
                overlayTopBar.setVisibility(View.GONE);
                return;
            }
            if (loadingSpinner.getVisibility() == View.VISIBLE || isAudioOnly) {
                overlayTopBar.setVisibility(View.VISIBLE);
            } else {
                overlayTopBar.setVisibility(visibility == View.VISIBLE ? View.VISIBLE : View.GONE);
            }
        });

        ImageButton backBtn = findViewById(R.id.backBtn);
        backBtn.setOnClickListener(v -> {
            if (isLandscape) {
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            } else {
                finish();
            }
        });

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            overlayPipBtn.setVisibility(View.VISIBLE);
            overlayPipBtn.setOnClickListener(v -> enterPipNow());
        } else {
            overlayPipBtn.setVisibility(View.GONE);
        }

        overlayFullscreenBtn.setOnClickListener(v -> toggleOrientation());

        ViewCompat.setOnApplyWindowInsetsListener(rootLayout, (v, windowInsets) -> {
            if (isInPip() || isLandscape) {
                v.setPadding(0, 0, 0, 0);
            } else {
                Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
                v.setPadding(insets.left, insets.top, insets.right, insets.bottom);
            }
            return WindowInsetsCompat.CONSUMED;
        });
    }

    private LinearLayout createChip(@DrawableRes int iconRes, String text, int tintColor, View.OnClickListener listener) {
        LinearLayout chip = new LinearLayout(this);
        chip.setOrientation(LinearLayout.HORIZONTAL);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setPadding(dp(14), 0, dp(14), 0);
        chip.setMinimumHeight(dp(42));
        chip.setClickable(true);
        chip.setFocusable(true);
        chip.setOnClickListener(listener);

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(tintColor);
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(dp(17), dp(17));
        iLp.setMarginEnd(dp(7));
        chip.addView(icon, iLp);

        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(13f);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setTextColor(tintColor);
        tv.setSingleLine(true);
        chip.addView(tv);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, dp(42)
        );
        lp.setMarginEnd(dp(8));
        chip.setLayoutParams(lp);
        chip.setBackground(rippleRoundBg("#141B29", "#233044", 12, "#262DD4BF"));
        return chip;
    }

    private void buildActionChips() {
        actionBar.removeAllViews();

        // 1. Primary Download / Offline CTA
        downloadChip = createChip(R.drawable.ic_player_download, "تحميل أوفلاين", Color.WHITE, v -> onDownloadChipClick());
        downloadIcon = (ImageView) downloadChip.getChildAt(0);
        downloadLabel = (TextView) downloadChip.getChildAt(1);
        actionBar.addView(downloadChip);

        // 2. Audio Only toggle
        audioOnlyChip = createChip(R.drawable.ic_player_audio, "صوت فقط", Color.parseColor("#E2E8F0"), v -> toggleAudioOnly());
        audioOnlyIcon = (ImageView) audioOnlyChip.getChildAt(0);
        audioOnlyLabel = (TextView) audioOnlyChip.getChildAt(1);
        actionBar.addView(audioOnlyChip);

        // 3. Audio Track / Dubbing switcher (shown only when >1 audio track exists)
        audioTrackChip = createChip(R.drawable.ic_player_language, "الصوت: الأصلي", Color.parseColor("#E2E8F0"), v -> showAudioTrackPicker());
        audioTrackLabel = (TextView) audioTrackChip.getChildAt(1);
        audioTrackChip.setVisibility(View.GONE);
        actionBar.addView(audioTrackChip);

        // 4. Quality picker
        qualityChip = createChip(R.drawable.ic_player_quality, reqOffline ? "أوفلاين" : "الجودة", Color.parseColor("#E2E8F0"), v -> showQualityPicker());
        qualityLabel = (TextView) qualityChip.getChildAt(1);
        actionBar.addView(qualityChip);

        // 5. Speed picker
        speedChip = createChip(R.drawable.ic_player_speed, "1x", Color.parseColor("#E2E8F0"), v -> showSpeedPicker());
        speedLabel = (TextView) speedChip.getChildAt(1);
        actionBar.addView(speedChip);

        // 6. PiP action chip
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            pipChip = createChip(R.drawable.ic_player_pip, "صورة مصغّرة", Color.parseColor("#E2E8F0"), v -> enterPipNow());
            actionBar.addView(pipChip);
        }

        updateDownloadChipStyle();
        updateAudioOnlyChipStyle();
    }

    private void updateDownloadChipStyle() {
        if (downloadChip == null) return;
        if (isDownloadedLocally) {
            downloadChip.setBackground(rippleRoundBg("#112E2E", "#2DD4BF", 12, "#262DD4BF"));
            downloadIcon.setImageResource(R.drawable.ic_player_downloaded);
            downloadIcon.setColorFilter(Color.parseColor("#2DD4BF"));
            downloadLabel.setText("محمّل أوفلاين");
            downloadLabel.setTextColor(Color.parseColor("#2DD4BF"));
        } else {
            downloadChip.setBackground(rippleRoundBg("#0D9488", null, 12, "#33FFFFFF"));
            downloadIcon.setImageResource(R.drawable.ic_player_download);
            downloadIcon.setColorFilter(Color.WHITE);
            downloadLabel.setText("تحميل أوفلاين");
            downloadLabel.setTextColor(Color.WHITE);
        }
        downloadChip.setVisibility(reqOffline && !isDownloadedLocally ? View.GONE : View.VISIBLE);
    }

    private void updateAudioOnlyChipStyle() {
        if (audioOnlyChip == null) return;
        if (isAudioOnly) {
            audioOnlyChip.setBackground(rippleRoundBg("#112E2E", "#2DD4BF", 12, "#262DD4BF"));
            audioOnlyIcon.setImageResource(R.drawable.ic_player_video);
            audioOnlyIcon.setColorFilter(Color.parseColor("#2DD4BF"));
            audioOnlyLabel.setText("عودة للفيديو");
            audioOnlyLabel.setTextColor(Color.parseColor("#2DD4BF"));
        } else {
            audioOnlyChip.setBackground(rippleRoundBg("#141B29", "#233044", 12, "#262DD4BF"));
            audioOnlyIcon.setImageResource(R.drawable.ic_player_audio);
            audioOnlyIcon.setColorFilter(Color.parseColor("#E2E8F0"));
            audioOnlyLabel.setText("صوت فقط");
            audioOnlyLabel.setTextColor(Color.parseColor("#E2E8F0"));
        }
    }

    private void updateAudioTrackChip() {
        if (audioTrackChip == null) return;
        if (!reqOffline && extractedMedia != null && extractedMedia.audioTracks.size() > 1) {
            String shortLbl = activeAudioTrack != null ? activeAudioTrack.shortLabel : "الأصلي";
            audioTrackLabel.setText("الصوت: " + shortLbl);
            audioTrackChip.setVisibility(View.VISIBLE);
            boolean isDubbed = activeAudioTrack != null && activeAudioTrack.isDubbed;
            if (isDubbed) {
                audioTrackChip.setBackground(rippleRoundBg("#2A2210", "#D97706", 12, "#26F59E0B"));
                ((ImageView) audioTrackChip.getChildAt(0)).setColorFilter(Color.parseColor("#FBBF24"));
                audioTrackLabel.setTextColor(Color.parseColor("#FBBF24"));
            } else {
                audioTrackChip.setBackground(rippleRoundBg("#141B29", "#233044", 12, "#262DD4BF"));
                ((ImageView) audioTrackChip.getChildAt(0)).setColorFilter(Color.parseColor("#E2E8F0"));
                audioTrackLabel.setTextColor(Color.parseColor("#E2E8F0"));
            }
        } else {
            audioTrackChip.setVisibility(View.GONE);
        }
    }

    private void updateHeaderText() {
        String displayTitle = reqTitle.isEmpty() ? "جارٍ تحميل الفيديو…" : reqTitle;
        String displayChannel = reqChannel.isEmpty() ? "المُنْتَقَى" : reqChannel;
        titleView.setText(displayTitle);
        channelView.setText(displayChannel);
        overlayTitleView.setText(displayTitle);
        overlaySubtitleView.setText(displayChannel);
        String firstChar = displayChannel.trim().isEmpty() ? "م" : displayChannel.trim().substring(0, 1);
        channelAvatar.setText(firstChar);
        updateStatusMeta();
    }

    private void updateStatusMeta() {
        if (reqOffline) {
            String q = activeOption != null ? activeOption.shortLabel : "أوفلاين";
            statusMetaView.setText("محفوظ أوفلاين" + (q.isEmpty() ? "" : " · " + q));
            return;
        }
        StringBuilder sb = new StringBuilder();
        if (activeOption != null && activeOption.shortLabel != null && !activeOption.shortLabel.isEmpty()) {
            sb.append(activeOption.shortLabel);
        } else {
            sb.append("جارٍ التحضير…");
        }
        if (extractedMedia != null && extractedMedia.audioTracks.size() > 1 && activeAudioTrack != null) {
            sb.append(" · ").append(activeAudioTrack.label);
        } else if (activeOption != null) {
            sb.append(" · تشغيل مباشر بدون إعلانات");
        }
        statusMetaView.setText(sb.toString());
    }

    private boolean isInPip() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode();
    }

    private void applyOrientationLayout(boolean landscape) {
        isLandscape = landscape;
        boolean pip = isInPip();
        WindowInsetsControllerCompat controller = new WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView());
        controller.setAppearanceLightStatusBars(false);
        controller.setAppearanceLightNavigationBars(false);

        if (pip) {
            infoScroll.setVisibility(View.GONE);
            overlayTopBar.setVisibility(View.GONE);
            playerView.setUseController(false);
            playerStage.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ));
            rootLayout.setPadding(0, 0, 0, 0);
            return;
        }

        playerView.setUseController(true);
        if (landscape) {
            infoScroll.setVisibility(View.GONE);
            overlayTitleWrap.setVisibility(View.VISIBLE);
            overlayFullscreenBtn.setImageResource(R.drawable.ic_player_fullscreen_exit);
            playerStage.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ));
            rootLayout.setPadding(0, 0, 0, 0);
            controller.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            controller.hide(WindowInsetsCompat.Type.systemBars());
        } else {
            infoScroll.setVisibility(View.VISIBLE);
            overlayTitleWrap.setVisibility(View.INVISIBLE);
            overlayFullscreenBtn.setImageResource(R.drawable.ic_player_fullscreen);
            DisplayMetrics dm = getResources().getDisplayMetrics();
            int w = Math.min(dm.widthPixels, dm.heightPixels);
            if (w <= 0) w = dm.widthPixels;
            int h = Math.round(w * 9f / 16f);
            int maxH = Math.round(dm.heightPixels * 0.45f);
            if (maxH > 0 && h > maxH) h = maxH;
            playerStage.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, h
            ));
            controller.show(WindowInsetsCompat.Type.systemBars());
            ViewCompat.requestApplyInsets(rootLayout);
        }
    }

    private void loadAudioThumbnail(String urlOrPath, boolean isLocalFile) {
        if (urlOrPath == null || urlOrPath.isEmpty() || urlOrPath.equals(loadedThumbKey)) return;
        loadedThumbKey = urlOrPath;
        executor.execute(() -> {
            Bitmap bmp = null;
            try {
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = 2;
                if (isLocalFile) {
                    File f = new File(urlOrPath);
                    if (f.exists()) bmp = BitmapFactory.decodeFile(f.getAbsolutePath(), opts);
                } else {
                    Request req = new Request.Builder()
                        .url(urlOrPath)
                        .addHeader("User-Agent", OkHttpDownloader.USER_AGENT)
                        .build();
                    try (Response resp = OkHttpDownloader.getInstance().getClient().newCall(req).execute()) {
                        if (resp.isSuccessful() && resp.body() != null) {
                            try (InputStream is = resp.body().byteStream()) {
                                bmp = BitmapFactory.decodeStream(is, null, opts);
                            }
                        }
                    }
                }
            } catch (Exception ignored) {}
            if (bmp != null) {
                Bitmap finalBmp = bmp;
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        audioThumbView.setImageBitmap(finalBmp);
                    }
                });
            }
        });
    }

    private void beginPlayback() {
        if (playbackService == null) return;

        // Re-opening notification / same active video: restore UI cleanly without restarting!
        PlaybackService.PlaybackContext existing = playbackService.getCurrentContext();
        if (existing != null && (reqVideoId.isEmpty() || reqVideoId.equals(existing.videoId))) {
            reqVideoId = existing.videoId;
            reqTitle = existing.title;
            reqChannel = existing.channel;
            reqCategory = existing.category;
            reqLibraryType = existing.libraryType;
            reqPlaylistId = existing.playlistId;
            reqUserId = existing.userId;
            reqDuration = existing.durationSeconds;
            reqOffline = existing.isOffline;
            reqExternalShare = existing.fromExternalShare;
            extractedMedia = existing.extracted;
            activeOption = existing.activeOption;
            activeAudioTrack = existing.activeAudioTrack;
            isAudioOnly = existing.isAudioOnly;
            OfflineStore.OfflineItem offlineCheck = OfflineStore.findItem(this, reqUserId, reqVideoId);
            isDownloadedLocally = (offlineCheck != null);
            loadingSpinner.setVisibility(View.GONE);
            audioBanner.setVisibility(isAudioOnly ? View.VISIBLE : View.GONE);
            if (offlineCheck != null && offlineCheck.thumbPath != null && !offlineCheck.thumbPath.isEmpty()) {
                loadAudioThumbnail(offlineCheck.thumbPath, true);
            } else if (extractedMedia != null) {
                loadAudioThumbnail(extractedMedia.thumbnailUrl, false);
            }
            qualityLabel.setText(existing.qualityLabel != null && !existing.qualityLabel.isEmpty() ? existing.qualityLabel : "الجودة");
            updateHeaderText();
            updateDownloadChipStyle();
            updateAudioOnlyChipStyle();
            updateAudioTrackChip();
            return;
        }

        if (reqVideoId.isEmpty()) return;

        // Always check offline store first so downloaded videos play instantaneously!
        OfflineStore.OfflineItem offlineItem = OfflineStore.findItem(this, reqUserId, reqVideoId);
        if (offlineItem != null) {
            reqOffline = true;
            isDownloadedLocally = true;
            reqTitle = offlineItem.title;
            reqChannel = offlineItem.channel;
            reqDuration = offlineItem.durationSeconds;
            isAudioOnly = offlineItem.isAudioOnly;
            loadingSpinner.setVisibility(View.GONE);
            audioBanner.setVisibility(isAudioOnly ? View.VISIBLE : View.GONE);
            if (offlineItem.thumbPath != null && !offlineItem.thumbPath.isEmpty()) {
                loadAudioThumbnail(offlineItem.thumbPath, true);
            }
            activeOption = new YouTubeExtractor.StreamOption(
                offlineItem.qualityLabel != null ? offlineItem.qualityLabel : "أوفلاين",
                offlineItem.qualityLabel != null ? offlineItem.qualityLabel : "أوفلاين",
                0,
                offlineItem.isAudioOnly,
                false,
                null,
                null,
                offlineItem.fileSizeBytes
            );
            qualityLabel.setText("أوفلاين · " + activeOption.shortLabel);
            updateHeaderText();
            updateDownloadChipStyle();
            updateAudioOnlyChipStyle();
            updateAudioTrackChip();
            playbackService.startOfflinePlayback(offlineItem, reqUserId);
            return;
        }

        isDownloadedLocally = false;
        loadingSpinner.setVisibility(View.VISIBLE);
        overlayTopBar.setVisibility(View.VISIBLE);
        executor.execute(() -> {
            try {
                YouTubeExtractor.ExtractedMedia media = YouTubeExtractor.extract(reqVideoId);
                if (media.options.isEmpty()) {
                    throw new IllegalStateException("No playable streams found");
                }
                YouTubeExtractor.AudioTrackOption defaultTrack = media.defaultAudioTrack;
                YouTubeExtractor.StreamOption preferredBase = media.findPreferredPlaybackOption(720);
                YouTubeExtractor.StreamOption preferred = media.resolveWithAudioTrack(preferredBase, defaultTrack);

                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || playbackService == null) return;
                    extractedMedia = media;
                    activeAudioTrack = defaultTrack;
                    activeOption = preferred;
                    loadingSpinner.setVisibility(View.GONE);
                    if (reqTitle.isEmpty()) reqTitle = media.title;
                    if (reqChannel.isEmpty()) reqChannel = media.channelName;
                    if (reqDuration <= 0) reqDuration = media.durationSeconds;

                    isAudioOnly = preferred.audioOnly;
                    audioBanner.setVisibility(isAudioOnly ? View.VISIBLE : View.GONE);
                    loadAudioThumbnail(media.thumbnailUrl, false);
                    qualityLabel.setText(preferred.shortLabel);
                    updateHeaderText();
                    updateDownloadChipStyle();
                    updateAudioOnlyChipStyle();
                    updateAudioTrackChip();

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
                    ctx.activeAudioTrack = defaultTrack;
                    playbackService.startOnlinePlayback(ctx, preferred, 0L);
                });
            } catch (Exception e) {
                android.util.Log.e("AlmontaqaExtract", "Playback extract failed for " + reqVideoId, e);
                runOnUiThread(this::triggerFallbackToWebView);
            }
        });
    }

    private void triggerFallbackToWebView() {
        if (fallbackTriggered || isFinishing() || isDestroyed()) return;
        fallbackTriggered = true;
        Toast.makeText(this, "تم التحويل للمشغّل المضمّن لهذا الفيديو", Toast.LENGTH_SHORT).show();
        Intent fallback = new Intent(this, MainActivity.class);
        fallback.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        fallback.putExtra(MainActivity.EXTRA_FALLBACK_VIDEO_ID, reqVideoId);
        startActivity(fallback);
        finish();
    }

    private void onDownloadChipClick() {
        if (isDownloadedLocally) {
            startActivity(new Intent(this, OfflineLibraryActivity.class));
            return;
        }
        showDownloadPicker();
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
            activeOption = extractedMedia.resolveWithAudioTrack(extractedMedia.bestAudio, activeAudioTrack);
            audioBanner.setVisibility(View.VISIBLE);
            overlayTopBar.setVisibility(View.VISIBLE);
            qualityLabel.setText("صوت فقط");
            updateAudioOnlyChipStyle();
            updateStatusMeta();
            PlaybackService.PlaybackContext ctx = playbackService.getCurrentContext();
            if (ctx != null) ctx.activeAudioTrack = activeAudioTrack;
            playbackService.startOnlinePlayback(ctx, activeOption, pos);
        } else {
            YouTubeExtractor.StreamOption vidBase = extractedMedia.findPreferredPlaybackOption(720);
            if (vidBase == null || vidBase.audioOnly) return;
            isAudioOnly = false;
            activeOption = extractedMedia.resolveWithAudioTrack(vidBase, activeAudioTrack);
            audioBanner.setVisibility(View.GONE);
            qualityLabel.setText(activeOption.shortLabel);
            updateAudioOnlyChipStyle();
            updateStatusMeta();
            PlaybackService.PlaybackContext ctx = playbackService.getCurrentContext();
            if (ctx != null) ctx.activeAudioTrack = activeAudioTrack;
            playbackService.startOnlinePlayback(ctx, activeOption, pos);
        }
    }

    private void showAudioTrackPicker() {
        if (reqOffline || extractedMedia == null || playbackService == null || extractedMedia.audioTracks.size() <= 1) {
            return;
        }
        List<YouTubeExtractor.AudioTrackOption> tracks = extractedMedia.audioTracks;
        List<BottomSheetHelper.SheetItem> items = new ArrayList<>();
        for (YouTubeExtractor.AudioTrackOption t : tracks) {
            boolean sel = activeAudioTrack != null && activeAudioTrack.id.equals(t.id);
            String meta = t.isOriginal ? "المسار الأصلي للفيديو" : (t.isDubbed ? "دبلجة يوتيوب" : (t.bitrateKbps + " kbps"));
            items.add(new BottomSheetHelper.SheetItem(t.label, meta, sel));
        }
        BottomSheetHelper.showOptionSheet(
            this,
            "لغة ومسار الصوت",
            "اختر الصوت الأصلي أو إحدى الدبلجات المتاحة",
            items,
            index -> {
                YouTubeExtractor.AudioTrackOption chosen = tracks.get(index);
                if (activeAudioTrack != null && activeAudioTrack.id.equals(chosen.id)) return;
                long pos = playbackService.getPlayer().getCurrentPosition();
                activeAudioTrack = chosen;
                activeOption = extractedMedia.resolveWithAudioTrack(activeOption, chosen);
                qualityLabel.setText(activeOption.shortLabel);
                updateAudioTrackChip();
                updateStatusMeta();
                PlaybackService.PlaybackContext ctx = playbackService.getCurrentContext();
                if (ctx != null) ctx.activeAudioTrack = chosen;
                playbackService.startOnlinePlayback(ctx, activeOption, pos);
                Toast.makeText(this, "تم التبديل إلى: " + chosen.label, Toast.LENGTH_SHORT).show();
            }
        );
    }

    private void showQualityPicker() {
        if (reqOffline || extractedMedia == null || playbackService == null) return;
        List<YouTubeExtractor.StreamOption> opts = extractedMedia.options;
        List<BottomSheetHelper.SheetItem> items = new ArrayList<>();
        for (YouTubeExtractor.StreamOption o : opts) {
            boolean sel = activeOption != null && activeOption.audioOnly == o.audioOnly && activeOption.height == o.height;
            String meta = o.estimatedBytes > 0 ? "~" + OfflineStore.formatBytes(o.estimatedBytes) : "";
            items.add(new BottomSheetHelper.SheetItem(o.label, meta, sel));
        }
        BottomSheetHelper.showOptionSheet(
            this,
            "جودة التشغيل",
            null,
            items,
            index -> {
                YouTubeExtractor.StreamOption chosenBase = opts.get(index);
                YouTubeExtractor.StreamOption resolved = extractedMedia.resolveWithAudioTrack(chosenBase, activeAudioTrack);
                long pos = playbackService.getPlayer().getCurrentPosition();
                activeOption = resolved;
                isAudioOnly = resolved.audioOnly;
                audioBanner.setVisibility(isAudioOnly ? View.VISIBLE : View.GONE);
                if (isAudioOnly) overlayTopBar.setVisibility(View.VISIBLE);
                qualityLabel.setText(resolved.shortLabel);
                updateAudioOnlyChipStyle();
                updateStatusMeta();
                PlaybackService.PlaybackContext ctx = playbackService.getCurrentContext();
                if (ctx != null) ctx.activeAudioTrack = activeAudioTrack;
                playbackService.startOnlinePlayback(ctx, resolved, pos);
            }
        );
    }

    private void showSpeedPicker() {
        if (playbackService == null) return;
        final float[] speeds = {0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f};
        final String[] labels = {"0.75x (أبطأ)", "1x (عادي)", "1.25x", "1.5x", "1.75x", "2x (أسرع)"};
        List<BottomSheetHelper.SheetItem> items = new ArrayList<>();
        for (int i = 0; i < speeds.length; i++) {
            items.add(new BottomSheetHelper.SheetItem(labels[i], "", Math.abs(currentSpeed - speeds[i]) < 0.01f));
        }
        BottomSheetHelper.showOptionSheet(
            this,
            "سرعة التشغيل",
            null,
            items,
            index -> {
                currentSpeed = speeds[index];
                playbackService.setPlaybackSpeed(currentSpeed);
                speedLabel.setText(currentSpeed == 1.0f ? "1x" : currentSpeed + "x");
            }
        );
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
            reqUserId,
            activeAudioTrack
        );
    }

    private void toggleOrientation() {
        setRequestedOrientation(isLandscape
            ? ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            : ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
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
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (!isInPip()) {
            applyOrientationLayout(newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE);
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
        applyOrientationLayout(newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE);
    }

    @Override
    protected void onDestroy() {
        if (downloadsReceiverRegistered) {
            try { unregisterReceiver(downloadsReceiver); } catch (Exception ignored) {}
            downloadsReceiverRegistered = false;
        }
        if (playbackService != null) {
            playbackService.setPlaybackErrorListener(null);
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
