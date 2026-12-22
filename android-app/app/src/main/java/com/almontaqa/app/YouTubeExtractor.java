package com.almontaqa.app;

import org.schabi.newpipe.extractor.Image;
import org.schabi.newpipe.extractor.MediaFormat;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.StreamInfo;
import org.schabi.newpipe.extractor.stream.VideoStream;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class YouTubeExtractor {

    private static volatile boolean initialized = false;
    private static final Pattern VIDEO_ID_PATTERN = Pattern.compile(
        "(?:v=|youtu\\.be/|/shorts/|/live/|/embed/)([A-Za-z0-9_-]{11})"
    );
    private static final Pattern RAW_ID_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{11}$");

    private YouTubeExtractor() {}

    public static void ensureInit() {
        if (!initialized) {
            synchronized (YouTubeExtractor.class) {
                if (!initialized) {
                    NewPipe.init(OkHttpDownloader.getInstance());
                    initialized = true;
                }
            }
        }
    }

    public static String extractVideoId(String text) {
        if (text == null) return null;
        String trimmed = text.trim();
        if (RAW_ID_PATTERN.matcher(trimmed).matches()) {
            return trimmed;
        }
        Matcher m = VIDEO_ID_PATTERN.matcher(trimmed);
        if (m.find()) {
            return m.group(1);
        }
        return null;
    }

    public static final class StreamOption {
        public final String label;
        public final String shortLabel;
        public final int height;
        public final boolean audioOnly;
        public final boolean adaptive;
        public final String videoUrl;
        public final String audioUrl;
        public final long estimatedBytes;

        public StreamOption(
            String label,
            String shortLabel,
            int height,
            boolean audioOnly,
            boolean adaptive,
            String videoUrl,
            String audioUrl,
            long estimatedBytes
        ) {
            this.label = label;
            this.shortLabel = shortLabel;
            this.height = height;
            this.audioOnly = audioOnly;
            this.adaptive = adaptive;
            this.videoUrl = videoUrl;
            this.audioUrl = audioUrl;
            this.estimatedBytes = estimatedBytes;
        }
    }

    public static final class ExtractedMedia {
        public final String videoId;
        public final String title;
        public final String channelName;
        public final long durationSeconds;
        public final String thumbnailUrl;
        public final List<StreamOption> options;
        public final StreamOption bestAudio;

        public ExtractedMedia(
            String videoId,
            String title,
            String channelName,
            long durationSeconds,
            String thumbnailUrl,
            List<StreamOption> options,
            StreamOption bestAudio
        ) {
            this.videoId = videoId;
            this.title = title;
            this.channelName = channelName;
            this.durationSeconds = durationSeconds;
            this.thumbnailUrl = thumbnailUrl;
            this.options = options;
            this.bestAudio = bestAudio;
        }

        public StreamOption findPreferredPlaybackOption(int targetHeight) {
            if (options.isEmpty()) return null;
            if (targetHeight > 0) {
                for (StreamOption opt : options) {
                    if (!opt.audioOnly && opt.height == targetHeight) return opt;
                }
            }
            for (StreamOption opt : options) {
                if (!opt.audioOnly && opt.height == 720) return opt;
            }
            for (StreamOption opt : options) {
                if (!opt.audioOnly && opt.height == 360) return opt;
            }
            for (StreamOption opt : options) {
                if (!opt.audioOnly) return opt;
            }
            return options.get(0);
        }
    }

    private static int parseHeight(String resolution) {
        if (resolution == null) return 0;
        String digits = resolution.replaceAll("[^0-9]", "");
        try {
            return digits.isEmpty() ? 0 : Integer.parseInt(digits);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static boolean isMuxerSafeVideo(VideoStream stream) {
        if (stream == null || !stream.isUrl()) return false;
        if (stream.getFormat() != MediaFormat.MPEG_4) return false;
        String content = stream.getContent();
        if (content == null || content.isEmpty()) return false;
        String codec = stream.getCodec() != null ? stream.getCodec().toLowerCase() : "";
        // Prefer H.264 (avc1) for universal Android MediaMuxer compatibility; allow empty codec if MP4 container
        return codec.isEmpty() || codec.startsWith("avc") || codec.startsWith("mp4v");
    }

    private static long estimateBytes(long durationSec, int bitrateBps) {
        if (durationSec <= 0 || bitrateBps <= 0) return 0;
        return (durationSec * (long) bitrateBps) / 8L;
    }

    private static String pickBestThumbnail(StreamInfo info, String videoId) {
        try {
            List<Image> thumbs = info.getThumbnails();
            if (thumbs != null && !thumbs.isEmpty()) {
                Image best = thumbs.get(thumbs.size() - 1);
                if (best != null && best.getUrl() != null && !best.getUrl().isEmpty()) {
                    return best.getUrl();
                }
            }
        } catch (Exception ignored) {}
        return "https://i.ytimg.com/vi/" + videoId + "/hqdefault.jpg";
    }

    public static ExtractedMedia extract(String videoId) throws Exception {
        ensureInit();
        String url = "https://www.youtube.com/watch?v=" + videoId;
        StreamInfo info = StreamInfo.getInfo(ServiceList.YouTube, url);

        long duration = Math.max(0L, info.getDuration());
        String title = info.getName() != null ? info.getName() : "فيديو يوتيوب";
        String channel = info.getUploaderName() != null ? info.getUploaderName() : "YouTube";
        String thumb = pickBestThumbnail(info, videoId);

        // 1. Pick best M4A audio stream (MediaMuxer compatible with MP4 container)
        AudioStream bestM4a = null;
        AudioStream fallbackAudio = null;
        List<AudioStream> audioStreams = info.getAudioStreams();
        if (audioStreams != null) {
            for (AudioStream a : audioStreams) {
                if (a == null || !a.isUrl()) continue;
                String c = a.getContent();
                if (c == null || c.isEmpty()) continue;
                if (a.getFormat() == MediaFormat.M4A) {
                    if (bestM4a == null || a.getAverageBitrate() > bestM4a.getAverageBitrate()) {
                        bestM4a = a;
                    }
                }
                if (fallbackAudio == null || a.getAverageBitrate() > fallbackAudio.getAverageBitrate()) {
                    fallbackAudio = a;
                }
            }
        }

        AudioStream selectedAudio = bestM4a != null ? bestM4a : fallbackAudio;
        StreamOption audioOption = null;
        if (selectedAudio != null) {
            int abr = Math.max(64, selectedAudio.getAverageBitrate() > 0 ? selectedAudio.getAverageBitrate() : 128);
            long est = estimateBytes(duration, abr * 1000);
            String label = selectedAudio.getFormat() == MediaFormat.M4A
                ? "صوت فقط (M4A · " + abr + "kbps)"
                : "صوت فقط (" + abr + "kbps)";
            audioOption = new StreamOption(
                label,
                "صوت فقط",
                0,
                true,
                false,
                null,
                selectedAudio.getContent(),
                est
            );
        }

        // 2. Collect progressive MP4 video streams (usually 360p)
        Map<Integer, StreamOption> byHeight = new LinkedHashMap<>();
        List<VideoStream> progStreams = info.getVideoStreams();
        if (progStreams != null) {
            for (VideoStream v : progStreams) {
                if (v == null || !v.isUrl()) continue;
                String c = v.getContent();
                if (c == null || c.isEmpty()) continue;
                int h = parseHeight(v.getResolution());
                if (h <= 0) continue;
                int vbr = v.getBitrate() > 0 ? v.getBitrate() : (h <= 360 ? 600_000 : 1_500_000);
                if (v.getFormat() == MediaFormat.MPEG_4 || !byHeight.containsKey(h)) {
                    byHeight.put(h, new StreamOption(
                        h + "p (مباشر)",
                        h + "p",
                        h,
                        false,
                        false,
                        c,
                        null,
                        estimateBytes(duration, vbr)
                    ));
                }
            }
        }

        // 3. Collect adaptive H.264 MP4 video-only streams (for 480p / 720p / 1080p)
        if (selectedAudio != null) {
            List<VideoStream> videoOnly = info.getVideoOnlyStreams();
            if (videoOnly != null) {
                int audioBps = Math.max(64_000, selectedAudio.getAverageBitrate() * 1000);
                // First pass: prefer MediaMuxer-safe H.264 MP4 streams paired with M4A
                if (bestM4a != null) {
                    for (VideoStream v : videoOnly) {
                        if (!isMuxerSafeVideo(v)) continue;
                        int h = parseHeight(v.getResolution());
                        if (h != 360 && h != 480 && h != 720 && h != 1080) continue;
                        if (h == 360 && byHeight.containsKey(360)) continue;
                        int vbr = v.getBitrate() > 0
                            ? v.getBitrate()
                            : (h >= 1080 ? 3_500_000 : h >= 720 ? 1_800_000 : 900_000);
                        String label = h == 1080 ? "1080p Full HD" : h == 720 ? "720p HD" : h + "p";
                        if (!byHeight.containsKey(h)) {
                            byHeight.put(h, new StreamOption(
                                label,
                                h + "p",
                                h,
                                false,
                                true,
                                v.getContent(),
                                bestM4a.getContent(),
                                estimateBytes(duration, vbr + audioBps)
                            ));
                        }
                    }
                }
                // Second pass fallback: any valid video-only stream if no MP4 H.264 matched
                if (byHeight.isEmpty()) {
                    for (VideoStream v : videoOnly) {
                        if (v == null || !v.isUrl()) continue;
                        String c = v.getContent();
                        if (c == null || c.isEmpty()) continue;
                        int h = parseHeight(v.getResolution());
                        if (h <= 0) continue;
                        int vbr = v.getBitrate() > 0 ? v.getBitrate() : 1_200_000;
                        String label = h + "p";
                        if (!byHeight.containsKey(h)) {
                            byHeight.put(h, new StreamOption(
                                label,
                                h + "p",
                                h,
                                false,
                                true,
                                c,
                                selectedAudio.getContent(),
                                estimateBytes(duration, vbr + audioBps)
                            ));
                        }
                    }
                }
            }
        }

        List<StreamOption> options = new ArrayList<>();
        if (audioOption != null) {
            options.add(audioOption);
        }
        List<StreamOption> videoOptions = new ArrayList<>(byHeight.values());
        Collections.sort(videoOptions, Comparator.comparingInt(o -> o.height));
        options.addAll(videoOptions);

        // 4. HLS fallback if no progressive/adaptive streams were returned
        if (options.isEmpty()) {
            String hlsUrl = info.getHlsUrl();
            if (hlsUrl != null && !hlsUrl.isEmpty()) {
                options.add(new StreamOption(
                    "تلقائي (HLS)",
                    "تلقائي",
                    720,
                    false,
                    false,
                    hlsUrl,
                    null,
                    0L
                ));
            }
        }

        return new ExtractedMedia(videoId, title, channel, duration, thumb, options, audioOption);
    }
}
