package com.almontaqa.app;

import android.app.PendingIntent;
import android.content.Intent;
import android.net.Uri;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.MergingMediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;

import java.io.File;
import java.util.UUID;

@OptIn(markerClass = UnstableApi.class)
public class PlaybackService extends MediaSessionService {

    public static final String ACTION_LOCAL_BIND = "com.almontaqa.app.action.LOCAL_BIND";

    public interface PlaybackErrorListener {
        void onPlaybackError(String videoId, String message);
    }

    public static final class PlaybackContext {
        public String videoId = "";
        public String title = "";
        public String channel = "";
        public String category = "";
        public String libraryType = "video";
        public Long playlistId = null;
        public long userId = 0L;
        public long durationSeconds = 0L;
        public boolean isOffline = false;
        public boolean isAudioOnly = false;
        public String qualityLabel = "";
        public boolean fromExternalShare = false;
        public YouTubeExtractor.ExtractedMedia extracted = null;
        public YouTubeExtractor.StreamOption activeOption = null;
        public YouTubeExtractor.AudioTrackOption activeAudioTrack = null;
        public String sessionId = "";
        public String watchDate = "";
        public long accumulatedMs = 0L;
        public long playingSinceMs = 0L;
        public boolean isPlaying = false;
    }

    private final IBinder localBinder = new LocalBinder();
    private ExoPlayer player;
    private MediaSession mediaSession;
    private PlaybackContext currentContext;
    private PlaybackErrorListener errorListener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private long lastHeartbeatSentAt = 0L;

    public class LocalBinder extends Binder {
        public PlaybackService getService() {
            return PlaybackService.this;
        }
    }

    private final Runnable watchTick = new Runnable() {
        @Override
        public void run() {
            if (currentContext != null && currentContext.isPlaying) {
                accrueWatchTime();
                long now = System.currentTimeMillis();
                if (now - lastHeartbeatSentAt >= 15000L) {
                    flushWatchTime();
                    lastHeartbeatSentAt = now;
                }
            }
            handler.postDelayed(this, 3000L);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        AudioAttributes audioAttributes = new AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build();

        player = new ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build();

        player.addListener(new Player.Listener() {
            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                if (currentContext == null) return;
                accrueWatchTime();
                currentContext.isPlaying = isPlaying;
                currentContext.playingSinceMs = isPlaying ? System.currentTimeMillis() : 0L;
                flushWatchTime();
            }

            @Override
            public void onPlaybackStateChanged(int playbackState) {
                if (playbackState == Player.STATE_ENDED) {
                    if (currentContext != null) {
                        accrueWatchTime();
                        currentContext.isPlaying = false;
                        flushWatchTime();
                    }
                }
            }

            @Override
            public void onPlayerError(@NonNull PlaybackException error) {
                android.util.Log.e("AlmontaqaPlayer", "ExoPlayer error", error);
                if (errorListener != null && currentContext != null) {
                    errorListener.onPlaybackError(currentContext.videoId, error.getMessage());
                }
            }
        });

        Intent openIntent = new Intent(this, NativePlayerActivity.class);
        openIntent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent sessionActivity = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        mediaSession = new MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivity)
            .build();
        addSession(mediaSession);

        handler.postDelayed(watchTick, 3000L);
    }

    public void setPlaybackErrorListener(@Nullable PlaybackErrorListener listener) {
        this.errorListener = listener;
    }

    @Nullable
    @Override
    public MediaSession onGetSession(@NonNull MediaSession.ControllerInfo controllerInfo) {
        return mediaSession;
    }

    @Nullable
    @Override
    public IBinder onBind(@Nullable Intent intent) {
        if (intent != null && ACTION_LOCAL_BIND.equals(intent.getAction())) {
            return localBinder;
        }
        return super.onBind(intent);
    }

    public ExoPlayer getPlayer() {
        return player;
    }

    public PlaybackContext getCurrentContext() {
        return currentContext;
    }

    private void accrueWatchTime() {
        if (currentContext != null && currentContext.isPlaying && currentContext.playingSinceMs > 0L) {
            long now = System.currentTimeMillis();
            currentContext.accumulatedMs += Math.max(0L, now - currentContext.playingSinceMs);
            currentContext.playingSinceMs = now;
        }
    }

    public void flushWatchTime() {
        if (currentContext == null || currentContext.fromExternalShare) return;
        int sec = (int) (currentContext.accumulatedMs / 1000L);
        if (sec <= 0) return;

        int playerDur = 0;
        if (player != null && player.getDuration() > 0 && player.getDuration() != C.TIME_UNSET) {
            playerDur = (int) (player.getDuration() / 1000L);
        } else if (currentContext.durationSeconds > 0) {
            playerDur = (int) currentContext.durationSeconds;
        }

        OfflineStore.WatchQueueEntry entry = new OfflineStore.WatchQueueEntry();
        entry.sessionId = currentContext.sessionId;
        entry.videoId = currentContext.videoId;
        entry.userId = currentContext.userId;
        entry.seconds = sec;
        entry.watchDate = currentContext.watchDate;
        entry.libraryType = currentContext.libraryType;
        entry.playlistId = currentContext.playlistId;
        entry.durationSeconds = playerDur;
        WatchTimeSyncManager.reportWatchTime(this, entry);
    }

    public void startOfflinePlayback(OfflineStore.OfflineItem item, long userId) {
        if (item == null || item.filePath == null) return;
        flushPreviousSession();

        PlaybackContext ctx = new PlaybackContext();
        ctx.videoId = item.videoId;
        ctx.title = item.title;
        ctx.channel = item.channel;
        ctx.category = item.category;
        ctx.libraryType = item.libraryType != null ? item.libraryType : "video";
        ctx.playlistId = item.playlistId;
        ctx.userId = userId;
        ctx.durationSeconds = item.durationSeconds;
        ctx.isOffline = true;
        ctx.isAudioOnly = item.isAudioOnly;
        ctx.qualityLabel = item.qualityLabel != null ? item.qualityLabel : "أوفلاين";
        ctx.sessionId = UUID.randomUUID().toString();
        ctx.watchDate = WatchTimeSyncManager.todayKey();
        currentContext = ctx;

        MediaMetadata.Builder meta = new MediaMetadata.Builder()
            .setTitle(item.title)
            .setArtist(item.channel);
        if (item.thumbPath != null && new File(item.thumbPath).exists()) {
            meta.setArtworkUri(Uri.fromFile(new File(item.thumbPath)));
        }

        MediaItem mediaItem = new MediaItem.Builder()
            .setUri(Uri.fromFile(new File(item.filePath)))
            .setMediaMetadata(meta.build())
            .build();

        player.setMediaItem(mediaItem);
        player.prepare();
        player.play();
    }

    public void startOnlinePlayback(
        PlaybackContext ctx,
        YouTubeExtractor.StreamOption option,
        long resumePositionMs
    ) {
        if (ctx == null || option == null) return;
        if (currentContext == null || !currentContext.videoId.equals(ctx.videoId)) {
            flushPreviousSession();
            ctx.sessionId = UUID.randomUUID().toString();
            ctx.watchDate = WatchTimeSyncManager.todayKey();
            currentContext = ctx;
        } else {
            // Quality / audio-only switch on same video: preserve watch session!
            accrueWatchTime();
            ctx.sessionId = currentContext.sessionId;
            ctx.watchDate = currentContext.watchDate;
            ctx.accumulatedMs = currentContext.accumulatedMs;
            currentContext = ctx;
        }
        currentContext.isAudioOnly = option.audioOnly;
        currentContext.qualityLabel = option.shortLabel;
        currentContext.activeOption = option;
        if (ctx.activeAudioTrack != null) {
            currentContext.activeAudioTrack = ctx.activeAudioTrack;
        }

        DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
            .setUserAgent(OkHttpDownloader.USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(20000)
            .setReadTimeoutMs(25000);

        MediaMetadata.Builder meta = new MediaMetadata.Builder()
            .setTitle(ctx.title)
            .setArtist(ctx.channel);
        if (ctx.extracted != null && ctx.extracted.thumbnailUrl != null && !ctx.extracted.thumbnailUrl.isEmpty()) {
            meta.setArtworkUri(Uri.parse(ctx.extracted.thumbnailUrl));
        }
        MediaMetadata builtMeta = meta.build();

        MediaSource source;
        if (option.audioOnly) {
            MediaItem audioItem = new MediaItem.Builder()
                .setUri(option.audioUrl)
                .setMediaMetadata(builtMeta)
                .build();
            source = new ProgressiveMediaSource.Factory(httpFactory).createMediaSource(audioItem);
        } else if (option.adaptive && option.audioUrl != null) {
            MediaItem videoItem = new MediaItem.Builder()
                .setUri(option.videoUrl)
                .setMediaMetadata(builtMeta)
                .build();
            MediaItem audioItem = new MediaItem.Builder()
                .setUri(option.audioUrl)
                .build();
            MediaSource vSrc = new ProgressiveMediaSource.Factory(httpFactory).createMediaSource(videoItem);
            MediaSource aSrc = new ProgressiveMediaSource.Factory(httpFactory).createMediaSource(audioItem);
            source = new MergingMediaSource(vSrc, aSrc);
        } else if (option.videoUrl != null && option.videoUrl.contains(".m3u8")) {
            MediaItem hlsItem = new MediaItem.Builder()
                .setUri(option.videoUrl)
                .setMediaMetadata(builtMeta)
                .build();
            source = new HlsMediaSource.Factory(httpFactory).createMediaSource(hlsItem);
        } else {
            MediaItem progItem = new MediaItem.Builder()
                .setUri(option.videoUrl)
                .setMediaMetadata(builtMeta)
                .build();
            source = new ProgressiveMediaSource.Factory(httpFactory).createMediaSource(progItem);
        }

        player.setMediaSource(source);
        if (resumePositionMs > 0) {
            player.seekTo(resumePositionMs);
        }
        player.prepare();
        player.play();
    }

    public void setPlaybackSpeed(float speed) {
        if (player != null) {
            player.setPlaybackParameters(new PlaybackParameters(speed));
        }
    }

    private void flushPreviousSession() {
        if (currentContext != null) {
            accrueWatchTime();
            currentContext.isPlaying = false;
            flushWatchTime();
        }
    }

    @Override
    public void onTaskRemoved(@Nullable Intent rootIntent) {
        // Keep playing if audio-only/background playback is active; stop cleanly if paused
        if (player == null || !player.isPlaying()) {
            flushPreviousSession();
            stopSelf();
        }
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(watchTick);
        flushPreviousSession();
        if (mediaSession != null) {
            removeSession(mediaSession);
            mediaSession.release();
            mediaSession = null;
        }
        if (player != null) {
            player.release();
            player = null;
        }
        super.onDestroy();
    }
}
