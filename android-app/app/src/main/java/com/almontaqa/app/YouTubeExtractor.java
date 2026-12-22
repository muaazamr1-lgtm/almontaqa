package com.almontaqa.app;

import org.schabi.newpipe.extractor.Image;
import org.schabi.newpipe.extractor.MediaFormat;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.AudioTrackType;
import org.schabi.newpipe.extractor.stream.StreamInfo;
import org.schabi.newpipe.extractor.stream.VideoStream;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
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

    public static final class AudioTrackOption {
        public final String id;
        public final String label;
        public final String shortLabel;
        public final String languageCode;
        public final boolean isOriginal;
        public final boolean isDubbed;
        public final boolean isDescriptive;
        public final boolean isM4a;
        public final int bitrateKbps;
        public final String url;
        public final long estimatedBytes;

        public AudioTrackOption(
            String id,
            String label,
            String shortLabel,
            String languageCode,
            boolean isOriginal,
            boolean isDubbed,
            boolean isDescriptive,
            boolean isM4a,
            int bitrateKbps,
            String url,
            long estimatedBytes
        ) {
            this.id = id;
            this.label = label;
            this.shortLabel = shortLabel;
            this.languageCode = languageCode;
            this.isOriginal = isOriginal;
            this.isDubbed = isDubbed;
            this.isDescriptive = isDescriptive;
            this.isM4a = isM4a;
            this.bitrateKbps = bitrateKbps;
            this.url = url;
            this.estimatedBytes = estimatedBytes;
        }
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
        public final List<AudioTrackOption> audioTracks;
        public final AudioTrackOption defaultAudioTrack;

        public ExtractedMedia(
            String videoId,
            String title,
            String channelName,
            long durationSeconds,
            String thumbnailUrl,
            List<StreamOption> options,
            StreamOption bestAudio,
            List<AudioTrackOption> audioTracks,
            AudioTrackOption defaultAudioTrack
        ) {
            this.videoId = videoId;
            this.title = title;
            this.channelName = channelName;
            this.durationSeconds = durationSeconds;
            this.thumbnailUrl = thumbnailUrl;
            this.options = options;
            this.bestAudio = bestAudio;
            this.audioTracks = audioTracks != null ? audioTracks : Collections.emptyList();
            this.defaultAudioTrack = defaultAudioTrack;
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
                if (!opt.audioOnly && opt.height == 480) return opt;
            }
            for (StreamOption opt : options) {
                if (!opt.audioOnly && opt.adaptive) return opt;
            }
            for (StreamOption opt : options) {
                if (!opt.audioOnly && opt.height == 360) return opt;
            }
            for (StreamOption opt : options) {
                if (!opt.audioOnly) return opt;
            }
            return options.get(0);
        }

        public StreamOption resolveWithAudioTrack(StreamOption base, AudioTrackOption track) {
            if (base == null || track == null) return base;
            if (base.audioOnly) {
                String lbl = audioTracks.size() > 1
                    ? "صوت فقط · " + track.label
                    : base.label;
                return new StreamOption(
                    lbl,
                    "صوت فقط",
                    0,
                    true,
                    false,
                    null,
                    track.url,
                    track.estimatedBytes > 0 ? track.estimatedBytes : base.estimatedBytes
                );
            }
            if (base.adaptive) {
                return new StreamOption(
                    base.label,
                    base.shortLabel,
                    base.height,
                    false,
                    true,
                    base.videoUrl,
                    track.url,
                    base.estimatedBytes
                );
            }
            // Progressive stream (e.g. 360p) has baked-in audio; if switching track, move to an adaptive stream
            if (defaultAudioTrack != null && !track.id.equals(defaultAudioTrack.id)) {
                StreamOption sameHeight = null;
                StreamOption nearest = null;
                int bestDiff = Integer.MAX_VALUE;
                for (StreamOption opt : options) {
                    if (!opt.adaptive || opt.videoUrl == null) continue;
                    if (opt.height == base.height) {
                        sameHeight = opt;
                        break;
                    }
                    int diff = Math.abs(opt.height - base.height);
                    if (diff < bestDiff) {
                        bestDiff = diff;
                        nearest = opt;
                    }
                }
                StreamOption chosen = sameHeight != null ? sameHeight : nearest;
                if (chosen != null) {
                    return new StreamOption(
                        chosen.label,
                        chosen.shortLabel,
                        chosen.height,
                        false,
                        true,
                        chosen.videoUrl,
                        track.url,
                        chosen.estimatedBytes
                    );
                }
            }
            return base;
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

    private static int audioTrackPriority(AudioStream a) {
        AudioTrackType type = null;
        String name = "";
        try { type = a.getAudioTrackType(); } catch (Exception ignored) {}
        try {
            String rawName = a.getAudioTrackName();
            if (rawName != null) name = rawName.toLowerCase(Locale.ROOT);
        } catch (Exception ignored) {}

        if (type == AudioTrackType.ORIGINAL || name.contains("original")) {
            return 0;
        }
        if (type == null && !name.contains("dubbed") && !name.contains("descriptive") && !name.contains("auto-dub")) {
            return 1;
        }
        if (type == AudioTrackType.DUBBED || name.contains("dubbed") || name.contains("auto-dub")) {
            return 2;
        }
        return 3; // DESCRIPTIVE
    }

    private static String displayLanguageAr(Locale locale, String trackName) {
        if (locale != null) {
            try {
                String disp = locale.getDisplayLanguage(new Locale("ar"));
                if (disp != null && !disp.trim().isEmpty()) {
                    return disp.trim();
                }
            } catch (Exception ignored) {}
        }
        if (trackName != null && !trackName.trim().isEmpty()) {
            return trackName.trim();
        }
        return "";
    }

    private static String safeLocaleTag(Locale locale) {
        if (locale == null) return "";
        try {
            String tag = locale.toLanguageTag();
            if (tag != null && !"und".equalsIgnoreCase(tag)) return tag.toLowerCase(Locale.ROOT);
        } catch (Exception ignored) {}
        try {
            String lang = locale.getLanguage();
            return lang != null ? lang.toLowerCase(Locale.ROOT) : "";
        } catch (Exception ignored) {
            return "";
        }
    }

    private static String trackKeyOf(AudioStream a) {
        Locale loc = null;
        AudioTrackType type = null;
        String name = "";
        try { loc = a.getAudioLocale(); } catch (Exception ignored) {}
        try { type = a.getAudioTrackType(); } catch (Exception ignored) {}
        try { if (a.getAudioTrackName() != null) name = a.getAudioTrackName().trim(); } catch (Exception ignored) {}
        String locTag = safeLocaleTag(loc);
        String typeTag = type != null ? type.name() : "";
        String key = locTag + "|" + typeTag + "|" + name.toLowerCase(Locale.ROOT);
        return "||".equals(key) ? "default" : key;
    }

    private static final class AudioGroup {
        final String key;
        AudioStream bestM4a;
        AudioStream bestAny;
        Locale locale;
        AudioTrackType trackType;
        String trackName;

        AudioGroup(String key) {
            this.key = key;
        }

        AudioStream chosen() {
            return bestM4a != null ? bestM4a : bestAny;
        }
    }

    private static AudioTrackOption buildTrackOption(AudioGroup g, long duration, boolean multiTrack) {
        AudioStream s = g.chosen();
        int abr = Math.max(64, s.getAverageBitrate() > 0 ? s.getAverageBitrate() : 128);
        long est = estimateBytes(duration, abr * 1000);
        boolean isM4a = s.getFormat() == MediaFormat.M4A;
        String locTag = safeLocaleTag(g.locale);
        String nameLower = g.trackName != null ? g.trackName.toLowerCase(Locale.ROOT) : "";
        boolean isOriginal = g.trackType == AudioTrackType.ORIGINAL || nameLower.contains("original");
        boolean isDubbed = !isOriginal && (g.trackType == AudioTrackType.DUBBED || nameLower.contains("dubbed") || nameLower.contains("auto-dub"));
        boolean isDescriptive = !isOriginal && !isDubbed && (g.trackType == AudioTrackType.DESCRIPTIVE || nameLower.contains("descriptive"));

        String langAr = displayLanguageAr(g.locale, g.trackName);
        String label;
        String shortLabel;

        if (isOriginal) {
            if (!langAr.isEmpty()) {
                label = langAr + " (الأصلي)";
                shortLabel = multiTrack ? (langAr + " · أصلي") : "الأصلي";
            } else {
                label = "الصوت الأصلي";
                shortLabel = "الأصلي";
            }
        } else if (isDubbed) {
            if (!langAr.isEmpty()) {
                label = langAr + " (مدبلج)";
                shortLabel = langAr + " (مدبلج)";
            } else {
                label = "صوت مدبلج";
                shortLabel = "مدبلج";
            }
        } else if (isDescriptive) {
            if (!langAr.isEmpty()) {
                label = langAr + " (وصفي)";
                shortLabel = langAr + " (وصفي)";
            } else {
                label = "وصف صوتي";
                shortLabel = "وصفي";
            }
        } else {
            if (!langAr.isEmpty()) {
                label = langAr;
                shortLabel = langAr;
            } else {
                label = "الصوت الأصلي";
                shortLabel = "الأصلي";
            }
        }

        return new AudioTrackOption(
            g.key,
            label,
            shortLabel,
            locTag,
            isOriginal,
            isDubbed,
            isDescriptive,
            isM4a,
            abr,
            s.getContent(),
            est
        );
    }

    public static ExtractedMedia extract(String videoId) throws Exception {
        ensureInit();
        String url = "https://www.youtube.com/watch?v=" + videoId;
        StreamInfo info = StreamInfo.getInfo(ServiceList.YouTube, url);

        long duration = Math.max(0L, info.getDuration());
        String title = info.getName() != null ? info.getName() : "فيديو يوتيوب";
        String channel = info.getUploaderName() != null ? info.getUploaderName() : "YouTube";
        String thumb = pickBestThumbnail(info, videoId);

        // 1. Group audio streams by language / track type so we ALWAYS default to ORIGINAL instead of auto-dubbed!
        Map<String, AudioGroup> groups = new LinkedHashMap<>();
        List<AudioStream> audioStreams = info.getAudioStreams();
        if (audioStreams != null) {
            for (AudioStream a : audioStreams) {
                if (a == null || !a.isUrl()) continue;
                String c = a.getContent();
                if (c == null || c.isEmpty()) continue;

                String key = trackKeyOf(a);
                AudioGroup group = groups.get(key);
                if (group == null) {
                    group = new AudioGroup(key);
                    try { group.locale = a.getAudioLocale(); } catch (Exception ignored) {}
                    try { group.trackType = a.getAudioTrackType(); } catch (Exception ignored) {}
                    try { group.trackName = a.getAudioTrackName(); } catch (Exception ignored) {}
                    groups.put(key, group);
                }
                if (a.getFormat() == MediaFormat.M4A) {
                    if (group.bestM4a == null || a.getAverageBitrate() > group.bestM4a.getAverageBitrate()) {
                        group.bestM4a = a;
                    }
                }
                if (group.bestAny == null || a.getAverageBitrate() > group.bestAny.getAverageBitrate()) {
                    group.bestAny = a;
                }
            }
        }

        List<AudioGroup> sortedGroups = new ArrayList<>(groups.values());
        Collections.sort(sortedGroups, (g1, g2) -> {
            AudioStream s1 = g1.chosen();
            AudioStream s2 = g2.chosen();
            int p1 = audioTrackPriority(s1);
            int p2 = audioTrackPriority(s2);
            if (p1 != p2) return Integer.compare(p1, p2);

            // If both are dubbed (no original found), prefer Arabic if available
            if (p1 == 2) {
                boolean ar1 = safeLocaleTag(g1.locale).startsWith("ar");
                boolean ar2 = safeLocaleTag(g2.locale).startsWith("ar");
                if (ar1 != ar2) return ar1 ? -1 : 1;
            }

            boolean m1 = g1.bestM4a != null;
            boolean m2 = g2.bestM4a != null;
            if (m1 != m2) return m1 ? -1 : 1;

            return Integer.compare(s2.getAverageBitrate(), s1.getAverageBitrate());
        });

        boolean multiTrack = sortedGroups.size() > 1;
        List<AudioTrackOption> audioTracks = new ArrayList<>();
        for (AudioGroup g : sortedGroups) {
            audioTracks.add(buildTrackOption(g, duration, multiTrack));
        }

        // If >1 track and best default track wasn't explicitly labeled ORIGINAL, keep exact order from priority sort
        AudioTrackOption defaultTrack = audioTracks.isEmpty() ? null : audioTracks.get(0);
        AudioStream defaultAudioStream = sortedGroups.isEmpty() ? null : sortedGroups.get(0).chosen();
        boolean defaultIsM4a = defaultAudioStream != null && defaultAudioStream.getFormat() == MediaFormat.M4A;

        StreamOption audioOption = null;
        if (defaultTrack != null) {
            String label;
            if (multiTrack) {
                label = "صوت فقط · " + defaultTrack.label;
            } else {
                label = defaultTrack.isM4a
                    ? "صوت فقط (M4A · " + defaultTrack.bitrateKbps + "kbps)"
                    : "صوت فقط (" + defaultTrack.bitrateKbps + "kbps)";
            }
            audioOption = new StreamOption(
                label,
                "صوت فقط",
                0,
                true,
                false,
                null,
                defaultTrack.url,
                defaultTrack.estimatedBytes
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

        // 3. Collect adaptive H.264 MP4 video-only streams paired with the ORIGINAL audio track
        if (defaultTrack != null) {
            List<VideoStream> videoOnly = info.getVideoOnlyStreams();
            if (videoOnly != null) {
                int audioBps = Math.max(64_000, defaultTrack.bitrateKbps * 1000);
                if (defaultIsM4a) {
                    for (VideoStream v : videoOnly) {
                        if (!isMuxerSafeVideo(v)) continue;
                        int h = parseHeight(v.getResolution());
                        if (h != 360 && h != 480 && h != 720 && h != 1080) continue;
                        // For multi-audio videos, override progressive 360p so original audio track is guaranteed!
                        if (h == 360 && !multiTrack && byHeight.containsKey(360)) continue;
                        int vbr = v.getBitrate() > 0
                            ? v.getBitrate()
                            : (h >= 1080 ? 3_500_000 : h >= 720 ? 1_800_000 : 900_000);
                        String label = h == 1080 ? "1080p Full HD" : h == 720 ? "720p HD" : h + "p";
                        if (!byHeight.containsKey(h) || (h == 360 && multiTrack)) {
                            byHeight.put(h, new StreamOption(
                                label,
                                h + "p",
                                h,
                                false,
                                true,
                                v.getContent(),
                                defaultTrack.url,
                                estimateBytes(duration, vbr + audioBps)
                            ));
                        }
                    }
                }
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
                                defaultTrack.url,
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

        return new ExtractedMedia(videoId, title, channel, duration, thumb, options, audioOption, audioTracks, defaultTrack);
    }
}
