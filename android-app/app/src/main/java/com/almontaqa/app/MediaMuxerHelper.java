package com.almontaqa.app;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * Zero-dependency MP4 remuxer using Android's native MediaExtractor + MediaMuxer.
 * Combines an adaptive MP4 video-only track with an M4A audio-only track without re-encoding.
 */
public final class MediaMuxerHelper {

    private static final int BUFFER_SIZE = 1024 * 1024; // 1 MB

    private MediaMuxerHelper() {}

    public static void mux(File videoFile, File audioFile, File outputFile) throws IOException {
        MediaExtractor videoExtractor = new MediaExtractor();
        MediaExtractor audioExtractor = new MediaExtractor();
        MediaMuxer muxer = null;
        boolean started = false;

        try {
            videoExtractor.setDataSource(videoFile.getAbsolutePath());
            int videoTrackIndex = findTrack(videoExtractor, "video/");
            if (videoTrackIndex < 0) {
                throw new IOException("لم يُعثر على مسار فيديو صالح للدمج.");
            }
            videoExtractor.selectTrack(videoTrackIndex);
            MediaFormat videoFormat = videoExtractor.getTrackFormat(videoTrackIndex);

            audioExtractor.setDataSource(audioFile.getAbsolutePath());
            int audioTrackIndex = findTrack(audioExtractor, "audio/");
            if (audioTrackIndex < 0) {
                throw new IOException("لم يُعثر على مسار صوت صالح للدمج.");
            }
            audioExtractor.selectTrack(audioTrackIndex);
            MediaFormat audioFormat = audioExtractor.getTrackFormat(audioTrackIndex);

            muxer = new MediaMuxer(outputFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int muxVideoTrack = muxer.addTrack(videoFormat);
            int muxAudioTrack = muxer.addTrack(audioFormat);
            muxer.start();
            started = true;

            ByteBuffer buffer = ByteBuffer.allocate(BUFFER_SIZE);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();

            copyTrack(videoExtractor, muxer, muxVideoTrack, buffer, info);
            copyTrack(audioExtractor, muxer, muxAudioTrack, buffer, info);
        } finally {
            try { videoExtractor.release(); } catch (Exception ignored) {}
            try { audioExtractor.release(); } catch (Exception ignored) {}
            if (muxer != null) {
                if (started) {
                    try { muxer.stop(); } catch (Exception ignored) {}
                }
                try { muxer.release(); } catch (Exception ignored) {}
            }
        }
    }

    private static int findTrack(MediaExtractor extractor, String mimePrefix) {
        int count = extractor.getTrackCount();
        for (int i = 0; i < count; i++) {
            MediaFormat format = extractor.getTrackFormat(i);
            String mime = format.getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith(mimePrefix)) {
                return i;
            }
        }
        return -1;
    }

    private static void copyTrack(
        MediaExtractor extractor,
        MediaMuxer muxer,
        int muxTrackIndex,
        ByteBuffer buffer,
        MediaCodec.BufferInfo info
    ) {
        while (true) {
            buffer.clear();
            int sampleSize = extractor.readSampleData(buffer, 0);
            if (sampleSize < 0) break;

            int extractorFlags = extractor.getSampleFlags();
            int codecFlags = 0;
            if ((extractorFlags & MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                codecFlags |= MediaCodec.BUFFER_FLAG_KEY_FRAME;
            }

            info.offset = 0;
            info.size = sampleSize;
            info.presentationTimeUs = Math.max(0L, extractor.getSampleTime());
            info.flags = codecFlags;

            muxer.writeSampleData(muxTrackIndex, buffer, info);
            extractor.advance();
        }
    }
}
