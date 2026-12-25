package tv.family.che;

import android.graphics.Bitmap;
import android.media.Image;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * Turns single pictures of an H.264 video into JPEG files. It computes them in software: the TV's
 * video hardware belongs to the video that is running.
 */
final class FrameDecoder implements Previews.Decoder {
    private static final String TYPE = "video/avc";
    private static final long WAIT_US = 1_000_000;
    private static final int PACKET = 188;
    /** Stands before every picture (access unit delimiter). */
    private static final byte[] MARKER = { 0, 0, 0, 1, 9 };
    /** As large as the picture in the middle of the row is on a TV with 1920x1080. */
    private static final int WIDTH = 480;

    private MediaCodec codec;

    @Override public byte[] jpeg(byte[] piece) throws Exception {
        byte[] video = unpack(piece);
        try {
            if (codec == null) codec = start();
            int in = codec.dequeueInputBuffer(WAIT_US);
            if (in < 0) throw new IOException("decoder is busy");
            ByteBuffer buffer = codec.getInputBuffer(in);
            buffer.clear();
            buffer.put(video);
            // The end is announced at once, or the decoder would wait for the next picture.
            codec.queueInputBuffer(in, 0, video.length, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
            Bitmap whole = output();
            codec.flush();
            Bitmap small = Bitmap.createScaledBitmap(whole, WIDTH, WIDTH * whole.getHeight() / whole.getWidth(), true);
            ByteArrayOutputStream out = new ByteArrayOutputStream(40_000);
            small.compress(Bitmap.CompressFormat.JPEG, 80, out);
            whole.recycle();
            small.recycle();
            return out.toByteArray();
        } catch (Exception e) {
            release();
            throw e;
        }
    }

    @Override public void release() {
        if (codec != null) codec.release();
        codec = null;
    }

    private static MediaCodec start() throws IOException {
        MediaCodec codec = null;
        for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
            if (codec != null || info.isEncoder() || !isSoftware(info)) continue;
            for (String type : info.getSupportedTypes()) {
                if (type.equalsIgnoreCase(TYPE)) codec = MediaCodec.createByCodecName(info.getName());
            }
        }
        if (codec == null) codec = MediaCodec.createDecoderByType(TYPE);
        MediaFormat format = MediaFormat.createVideoFormat(TYPE, 640, 360); // the video itself says it exactly
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
        format.setInteger(MediaFormat.KEY_PRIORITY, 1); // not in real time: the running video goes first
        try {
            codec.configure(format, null, null, 0);
            codec.start();
            return codec;
        } catch (RuntimeException e) {
            codec.release();
            throw e;
        }
    }

    private static boolean isSoftware(MediaCodecInfo info) {
        if (Build.VERSION.SDK_INT >= 29) return info.isSoftwareOnly();
        return info.getName().startsWith("OMX.google.") || info.getName().startsWith("c2.android.");
    }

    private Bitmap output() throws IOException {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        while (true) {
            int out = codec.dequeueOutputBuffer(info, WAIT_US);
            if (out == MediaCodec.INFO_TRY_AGAIN_LATER) throw new IOException("no picture in time");
            if (out < 0) continue; // the format is known now
            try {
                if (info.size > 0) {
                    try (Image image = codec.getOutputImage(out)) {
                        if (image != null) return bitmap(image, isOldColor(codec.getOutputFormat(out)));
                    }
                }
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) throw new IOException("no picture");
            } finally {
                codec.releaseOutputBuffer(out, false);
            }
        }
    }

    private static boolean isOldColor(MediaFormat format) {
        if (!format.containsKey(MediaFormat.KEY_COLOR_STANDARD)) return false;
        int standard = format.getInteger(MediaFormat.KEY_COLOR_STANDARD);
        return standard == MediaFormat.COLOR_STANDARD_BT601_PAL || standard == MediaFormat.COLOR_STANDARD_BT601_NTSC;
    }

    /** Brightness and color come as separate layers, the color in half the size. */
    private static Bitmap bitmap(Image image, boolean old) {
        int left = image.getCropRect().left, top = image.getCropRect().top;
        int width = image.getCropRect().width(), height = image.getCropRect().height();
        Image.Plane[] planes = image.getPlanes();
        byte[] y = bytes(planes[0]), u = bytes(planes[1]), v = bytes(planes[2]);
        int yRow = planes[0].getRowStride(), yStep = planes[0].getPixelStride();
        int uvRow = planes[1].getRowStride(), uvStep = planes[1].getPixelStride();
        // BT.601 or BT.709, both with the usual range of 16 to 235, times 1024.
        int rv = old ? 1634 : 1836, gu = old ? 401 : 218, gv = old ? 832 : 546, bu = old ? 2066 : 2163;
        int[] colors = new int[width * height];
        for (int row = 0, at = 0; row < height; row++) {
            int yAt = (row + top) * yRow + left * yStep, uvAt = (row + top) / 2 * uvRow;
            for (int column = 0; column < width; column++, at++) {
                int light = 1192 * ((y[yAt + column * yStep] & 0xFF) - 16) + 512;
                int c = uvAt + (column + left) / 2 * uvStep, cu = (u[c] & 0xFF) - 128, cv = (v[c] & 0xFF) - 128;
                colors[at] = 0xFF000000 | limit(light + rv * cv) << 16 | limit(light - gu * cu - gv * cv) << 8
                        | limit(light + bu * cu);
            }
        }
        return Bitmap.createBitmap(colors, width, height, Bitmap.Config.ARGB_8888);
    }

    private static byte[] bytes(Image.Plane plane) {
        ByteBuffer buffer = plane.getBuffer().duplicate();
        byte[] all = new byte[buffer.remaining()];
        buffer.get(all);
        return all;
    }

    private static int limit(int value) {
        value >>= 10;
        return value < 0 ? 0 : Math.min(value, 255);
    }

    /**
     * Takes the first picture out of its MPEG-TS packets: 188 bytes each, with a header of 4 bytes
     * and sometimes filling. Several packets form a group with a header of its own (PES), but the
     * end of a picture can be in the next group. So the marker between two pictures counts.
     */
    static byte[] unpack(byte[] piece) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(piece.length);
        int video = -1;
        for (int p = 0; p + PACKET <= piece.length; p += PACKET) {
            if (piece[p] != 0x47) throw new IOException("not a piece of video");
            int channel = (piece[p + 1] & 0x1F) << 8 | piece[p + 2] & 0xFF, kind = piece[p + 3] >> 4 & 3;
            boolean begins = (piece[p + 1] & 0x40) != 0;
            int at = p + 4, end = p + PACKET;
            if ((kind & 2) != 0) at += 1 + (piece[at] & 0xFF);
            if ((kind & 1) == 0 || at >= end) continue;
            if (begins && at + 9 <= end && piece[at] == 0 && piece[at + 1] == 0 && piece[at + 2] == 1
                    && (piece[at + 3] & 0xF0) == 0xE0) {
                if (video < 0) video = channel;
                at += 9 + (piece[at + 8] & 0xFF);
            }
            if (channel == video && at < end) out.write(piece, at, end - at);
        }
        byte[] all = out.toByteArray();
        int from = marker(all, 0);
        if (from < 0) throw new IOException("no picture in it");
        int to = marker(all, from + MARKER.length);
        return Arrays.copyOfRange(all, from, to < 0 ? all.length : to);
    }

    /** Where the next picture starts, or -1. */
    private static int marker(byte[] video, int from) {
        for (int i = from; i + MARKER.length <= video.length; i++) {
            int n = 0;
            while (n < MARKER.length && video[i + n] == MARKER[n]) n++;
            if (n == MARKER.length) return i;
        }
        return -1;
    }
}
