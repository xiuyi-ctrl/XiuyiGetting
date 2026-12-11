package com.xiuyi.studio;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ImageDecoder;
import android.graphics.Movie;
import android.graphics.Rect;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Locale;

final class StudioMedia {
    static final int IMAGE = 1, VIDEO = 2, ANIMATED = 3;
    static final long MAX_ITEM = 512L * 1024 * 1024;
    static final long MAX_ARCHIVE = 2L * 1024 * 1024 * 1024;

    enum ImageFormat {
        PNG("png", "image/png", "无损，保留透明背景"),
        JPG("jpg", "image/jpeg", "适合照片，透明区域填充为白色"),
        WEBP("webp", "image/webp", "压缩体积，保留透明背景");

        final String extension, mime, detail;
        ImageFormat(String extension, String mime, String detail) {
            this.extension = extension;
            this.mime = mime;
            this.detail = detail;
        }
    }

    record Item(File file, String type) {
        int category() {
            return type.equals("mp4") || type.equals("webm") || type.equals("mkv") || type.equals("mov") ? VIDEO
                    : type.equals("gif") || type.equals("animated.webp") ? ANIMATED : IMAGE;
        }
    }

    static String type(byte[] b) {
        if (b.length < 12) return null;
        if (b[0] == (byte) 255 && b[1] == (byte) 216 && b[2] == (byte) 255) return "jpg";
        if (b[0] == (byte) 137 && tag(b, 1, "PNG")) return "png";
        if (tag(b, 0, "GIF87a") || tag(b, 0, "GIF89a")) return "gif";
        if (tag(b, 0, "RIFF") && tag(b, 8, "WEBP"))
            return b.length > 20 && tag(b, 12, "VP8X") && (b[20] & 2) != 0 ? "animated.webp" : "webp";
        if (tag(b, 4, "ftyp")) {
            if (tag(b, 8, "avif") || tag(b, 8, "avis")) return "avif";
            if (tag(b, 8, "heic") || tag(b, 8, "heix") || tag(b, 8, "mif1") || tag(b, 8, "hevc")
                    || tag(b, 8, "hevx") || tag(b, 8, "msf1")) return "heic";
            return tag(b, 8, "qt  ") ? "mov" : "mp4";
        }
        if ((b[0] & 255) == 0x1a && (b[1] & 255) == 0x45 && (b[2] & 255) == 0xdf && (b[3] & 255) == 0xa3)
            return "webm";
        return null;
    }

    static boolean mediaName(String name) {
        return name.toLowerCase(Locale.ROOT).matches(".*\\.(png|jpe?g|gif|webp|mp4|m4v|mov|webm|mkv|heic|heif|avif)$");
    }

    private static boolean tag(byte[] bytes, int start, String label) {
        if (start + label.length() > bytes.length) return false;
        for (int i = 0; i < label.length(); i++) if (bytes[start + i] != label.charAt(i)) return false;
        return true;
    }

    static long copy(InputStream in, OutputStream out, long limit) throws IOException {
        byte[] buffer = new byte[65536];
        long total = 0;
        for (int read; (read = in.read(buffer)) != -1;) {
            total += read;
            if (total > limit) throw new IOException("文件大小超出限制");
            if (out != null) out.write(buffer, 0, read);
        }
        return total;
    }

    static String fileHash(File file) throws Exception {
        java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
        try (InputStream in = new java.security.DigestInputStream(Files.newInputStream(file.toPath()), digest)) {
            copy(in, null, Long.MAX_VALUE);
        }
        return java.util.Base64.getEncoder().encodeToString(digest.digest());
    }

    static Bitmap bitmap(File file, int max) throws IOException {
        return bitmap(file, max, null);
    }

    static Bitmap bitmap(File file, int max, int[] dimensions) throws IOException {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file), (decoder, info, source) -> {
            int width = info.getSize().getWidth(), height = info.getSize().getHeight();
            if (dimensions != null) { dimensions[0] = width; dimensions[1] = height; }
            float scale = Math.min(1f, max / (float) Math.max(width, height));
            decoder.setTargetSize(Math.max(1, Math.round(width * scale)), Math.max(1, Math.round(height * scale)));
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
    }

    static Bitmap squareCover(File file, int size) throws IOException {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file), (decoder, info, source) -> {
            int width = info.getSize().getWidth(), height = info.getSize().getHeight();
            int shortest = Math.min(width, height), longest = Math.max(width, height);
            // Bound the scaled image for panoramic inputs before cropping to the visible square.
            float scale = Math.min(1f, Math.min(size / (float) shortest, 8f * size / longest));
            int w = Math.max(1, Math.round(width * scale)), h = Math.max(1, Math.round(height * scale));
            int side = Math.min(w, h);
            int left = (w - side) / 2, top = (h - side) / 2;
            decoder.setTargetSize(w, h);
            decoder.setCrop(new Rect(left, top, left + side, top + side));
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
    }

    static Bitmap videoFrame(File file, long us, int thumbnailSize) throws IOException {
        return videoFrame(file, us, thumbnailSize, thumbnailSize == 0);
    }

    static Bitmap videoFrame(File file, long us, int thumbnailSize, boolean exact) throws IOException {
        try (MediaMetadataRetriever video = new MediaMetadataRetriever()) {
            video.setDataSource(file.getAbsolutePath());
            int mode = exact ? MediaMetadataRetriever.OPTION_CLOSEST : MediaMetadataRetriever.OPTION_CLOSEST_SYNC;
            Bitmap frame = thumbnailSize > 0
                    ? video.getScaledFrameAtTime(us, mode, thumbnailSize, thumbnailSize)
                    : video.getFrameAtTime(us, mode);
            if (frame == null) throw new IOException("无法读取视频画面");
            return frame;
        }
    }

    static void png(Bitmap bitmap, File out) throws IOException {
        try (OutputStream stream = Files.newOutputStream(out.toPath())) {
            png(bitmap, stream);
        }
    }

    static void png(Bitmap bitmap, OutputStream stream) throws IOException {
        writeImage(bitmap, ImageFormat.PNG, stream);
    }

    static void writeImage(Bitmap bitmap, ImageFormat format, OutputStream stream) throws IOException {
        Bitmap.CompressFormat codec = switch (format) {
            case PNG -> Bitmap.CompressFormat.PNG;
            case JPG -> Bitmap.CompressFormat.JPEG;
            case WEBP -> android.os.Build.VERSION.SDK_INT >= 30
                    ? Bitmap.CompressFormat.WEBP_LOSSY : Bitmap.CompressFormat.WEBP;
        };
        Bitmap encoded = bitmap;
        try {
            if (format == ImageFormat.JPG && bitmap.hasAlpha()) {
                encoded = Bitmap.createBitmap(bitmap.getWidth(), bitmap.getHeight(), Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(encoded);
                canvas.drawColor(android.graphics.Color.WHITE);
                canvas.drawBitmap(bitmap, 0, 0, null);
            }
            if (!encoded.compress(codec, format == ImageFormat.PNG ? 100 : 92, stream)) throw new IOException("图片无法编码");
        } finally {
            if (encoded != bitmap) encoded.recycle();
        }
    }

    static void trim(File source, File target, long startUs, long endUs) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        MediaMuxer muxer = null;
        try {
            extractor.setDataSource(source.getAbsolutePath());
            muxer = new MediaMuxer(target.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int[] tracks = new int[extractor.getTrackCount()];
            java.util.Arrays.fill(tracks, -1);
            int videoTrack = -1;
            for (int i = 0; i < tracks.length; i++) {
                MediaFormat format = extractor.getTrackFormat(i);
                String mime = format.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("video/")) {
                    videoTrack = i;
                    if (format.containsKey(MediaFormat.KEY_ROTATION))
                        muxer.setOrientationHint(format.getInteger(MediaFormat.KEY_ROTATION));
                }
                if (mime != null && (mime.startsWith("audio/") || mime.startsWith("video/")))
                    tracks[i] = muxer.addTrack(format);
            }
            if (videoTrack < 0) throw new IOException("未找到视频轨道");
            extractor.selectTrack(videoTrack);
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            long origin = extractor.getSampleTime();
            if (origin < 0 || origin >= endUs) throw new IOException("所选范围没有可导出的画面");
            for (int i = 0; i < tracks.length; i++) if (tracks[i] >= 0 && i != videoTrack) extractor.selectTrack(i);
            extractor.seekTo(origin, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            muxer.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            ByteBuffer buffer = ByteBuffer.allocateDirect(1024 * 1024);
            while (extractor.getSampleTrackIndex() >= 0) {
                int track = extractor.getSampleTrackIndex();
                long time = extractor.getSampleTime();
                if (time >= origin && time < endUs) {
                    long size = extractor.getSampleSize();
                    if (size > 32L * 1024 * 1024) throw new IOException("视频帧过大");
                    if (size > buffer.capacity()) buffer = ByteBuffer.allocateDirect((int) size);
                    buffer.clear();
                    int read = extractor.readSampleData(buffer, 0);
                    if (read < 0) break;
                    int flags = (extractor.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) == 0 ? 0
                            : MediaCodec.BUFFER_FLAG_KEY_FRAME;
                    info.set(0, read, time - origin, flags);
                    muxer.writeSampleData(tracks[track], buffer, info);
                }
                extractor.advance();
            }
            muxer.stop();
        } finally {
            extractor.release();
            if (muxer != null) muxer.release();
        }
    }

    static final class Animation {
        final ArrayList<Integer> delays = new ArrayList<>();
        final ArrayList<Integer> chunks = new ArrayList<>();
        final byte[] bytes;
        final Movie gif;
        final int width, height;

        Animation(Item item) throws IOException {
            if (item.file.length() > 64L * 1024 * 1024) throw new IOException("动图过大");
            bytes = Files.readAllBytes(item.file.toPath());
            if (item.type.equals("gif")) {
                gif = Movie.decodeByteArray(bytes, 0, bytes.length);
                if (gif == null) throw new IOException("无法解码 GIF");
                width = gif.width();
                height = gif.height();
                int flags = bytes[10] & 255;
                int cursor = 13 + tableSize(flags);
                int start = 0, delay = 100;
                while (cursor < bytes.length && bytes[cursor] != 0x3b) {
                    if (bytes[cursor] == 0x21) {
                        if (bytes[cursor + 1] == (byte) 0xf9) delay = Math.max(10, little(bytes, cursor + 4, 2) * 10);
                        cursor = skipBlocks(cursor + 2);
                    } else if (bytes[cursor] == 0x2c) {
                        delays.add(start);
                        start += delay;
                        delay = 100;
                        cursor = skipBlocks(cursor + 11 + tableSize(bytes[cursor + 9] & 255));
                    } else throw new IOException("GIF 帧结构无效");
                }
            } else {
                gif = null;
                width = little(bytes, 24, 3) + 1;
                height = little(bytes, 27, 3) + 1;
                for (int cursor = 12; cursor + 8 <= bytes.length;) {
                    int size = little(bytes, cursor + 4, 4);
                    if (size < 0 || size > bytes.length - cursor - 8) throw new EOFException();
                    if (tag(bytes, cursor, "ANMF") && size > 16) chunks.add(cursor);
                    cursor += 8 + size + (size & 1);
                }
            }
            if (count() == 0 || width < 1 || height < 1 || (long) width * height > 16_000_000)
                throw new IOException("动图尺寸或帧数无效");
        }

        private int skipBlocks(int offset) throws IOException {
            while (offset < bytes.length) {
                int length = bytes[offset++] & 255;
                if (length == 0) return offset;
                offset += length;
            }
            throw new EOFException();
        }

        private static int tableSize(int flags) { return (flags & 128) == 0 ? 0 : 3 << ((flags & 7) + 1); }
        int count() { return gif == null ? chunks.size() : delays.size(); }

        synchronized Bitmap frame(int index) throws IOException {
            Bitmap image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(image);
            if (gif != null) {
                int start = delays.get(index);
                int end = index + 1 < delays.size() ? delays.get(index + 1) : gif.duration();
                gif.setTime(Math.min(Math.max(0, gif.duration() - 1), start + Math.max(0, end - start) / 2));
                gif.draw(canvas, 0, 0);
                return image;
            }
            for (int i = 0; i <= index; i++) {
                int chunk = chunks.get(i);
                int x = little(bytes, chunk + 8, 3) * 2, y = little(bytes, chunk + 11, 3) * 2;
                int w = little(bytes, chunk + 14, 3) + 1, h = little(bytes, chunk + 17, 3) + 1;
                int flags = bytes[chunk + 23] & 255;
                int dataLength = little(bytes, chunk + 4, 4) - 16;
                ByteArrayOutputStream webp = new ByteArrayOutputStream();
                boolean alpha = tag(bytes, chunk + 24, "ALPH");
                ascii(webp, "RIFF"); le(webp, dataLength + (alpha ? 22 : 4), 4); ascii(webp, "WEBP");
                if (alpha) {
                    ascii(webp, "VP8X"); le(webp, 10, 4); le(webp, 16, 4);
                    le(webp, w - 1, 3); le(webp, h - 1, 3);
                }
                webp.write(bytes, chunk + 24, dataLength);
                byte[] standalone = webp.toByteArray();
                Bitmap frame = android.graphics.BitmapFactory.decodeByteArray(standalone, 0, standalone.length);
                if (frame == null) throw new IOException("无法解码 WebP 帧");
                Rect area = new Rect(x, y, x + w, y + h);
                if ((flags & 2) != 0) clear(canvas, area);
                canvas.drawBitmap(frame, x, y, null);
                frame.recycle();
                if (i < index && (flags & 1) != 0) clear(canvas, area);
            }
            return image;
        }

        private static void clear(Canvas canvas, Rect area) {
            canvas.save();
            canvas.clipRect(area);
            canvas.drawColor(0, android.graphics.PorterDuff.Mode.CLEAR);
            canvas.restore();
        }

        private static int little(byte[] bytes, int offset, int count) {
            int result = 0;
            for (int i = 0; i < count; i++) result |= (bytes[offset + i] & 255) << (8 * i);
            return result;
        }
        private static void ascii(ByteArrayOutputStream out, String text) {
            byte[] data = text.getBytes(StandardCharsets.US_ASCII);
            out.write(data, 0, data.length);
        }
        private static void le(ByteArrayOutputStream out, int value, int count) {
            for (int i = 0; i < count; i++) out.write(value >> (8 * i));
        }
    }
}
