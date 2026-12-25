package tv.family.che;

import static org.junit.Assert.*;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.webkit.WebView;
import android.widget.FrameLayout;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;

/** The pictures that show where a skip leads. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, qualifiers = "w960dp-h540dp-land-television-xhdpi")
public class PreviewsTest {
    private static final String ID = "843/63";
    /** The video is this long, with a picture every two seconds: number n is at n * 100 and n + 1 bytes long. */
    private static final int SECONDS = 400;

    private final List<String> asked = Collections.synchronizedList(new ArrayList<>());
    private final List<String> notes = Collections.synchronizedList(new ArrayList<>());
    private ServerSocket server;
    private String address;
    private volatile int answer = 206;
    /** So many connections break before there is an answer. */
    private volatile int broken;
    private Previews previews;

    @Before public void serve() throws IOException {
        Previews.pauseMs = 20;
        Previews.retryMs = 5;
        server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        address = "http://127.0.0.1:" + server.getLocalPort() + "/vod/iframes.m3u8";
        Thread thread = new Thread(() -> {
            while (!server.isClosed()) try (Socket socket = server.accept()) { answer(socket); } catch (IOException ignored) { }
        });
        thread.setDaemon(true);
        thread.start();
        previews = new Previews(FakeDecoder::new, notes::add, () -> { });
    }

    @After public void close() throws IOException {
        previews.stop();
        server.close();
    }

    private void answer(Socket socket) throws IOException {
        if (broken > 0) {
            broken--;
            socket.setSoLinger(true, 0); // "Connection reset"
            return;
        }
        BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream()));
        String path = in.readLine().split(" ")[1], range = "";
        for (String line; (line = in.readLine()) != null && !line.isEmpty(); ) {
            if (line.toLowerCase().startsWith("range: bytes=")) range = line.substring(13);
        }
        byte[] body;
        int status = 200;
        if (path.endsWith(".m3u8")) {
            body = list(SECONDS).getBytes();
        } else {
            asked.add(range);
            status = answer;
            int from = Integer.parseInt(range.split("-")[0]), to = Integer.parseInt(range.split("-")[1]);
            body = new byte[to - from + 1];
            Arrays.fill(body, (byte) (from / 100));
        }
        OutputStream out = socket.getOutputStream();
        out.write(("HTTP/1.1 " + status + " x\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n").getBytes());
        out.write(body);
        out.flush();
    }

    private static String list(int seconds) {
        StringBuilder list = new StringBuilder("#EXTM3U\n#EXT-X-VERSION:4\n#EXT-X-I-FRAMES-ONLY\n");
        for (int n = 0; n < seconds / 2; n++) {
            list.append("#EXTINF:2.000,\n#EXT-X-BYTERANGE:").append(n + 1).append('@').append(n * 100)
                    .append("\nhls-seg-").append(n / 3 + 1).append("-f1-v1.ts\n");
        }
        return list + "#EXT-X-ENDLIST\n";
    }

    /** The color says which picture it is. */
    private static final class FakeDecoder implements Previews.Decoder {
        static volatile int priority;
        @Override public byte[] jpeg(byte[] piece) {
            priority = Process.getThreadPriority(Process.myTid());
            Bitmap bitmap = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888);
            Paint paint = new Paint();
            float hue = piece.length * 7 % 360;
            paint.setShader(new LinearGradient(0, 0, 640, 360, Color.HSVToColor(new float[] { hue, .5f, .9f }),
                    Color.HSVToColor(new float[] { (hue + 50) % 360, .7f, .3f }), Shader.TileMode.CLAMP));
            new Canvas(bitmap).drawPaint(paint);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            bitmap.compress(Bitmap.CompressFormat.JPEG, 80, out);
            return out.toByteArray();
        }
        @Override public void release() { }
    }

    private static PlayerBridge.State state(String id, double at, double loaded, double lasts) throws Exception {
        return state("playing", id, at, loaded, lasts);
    }

    private static PlayerBridge.State state(String name, String id, double at, double loaded, double lasts) throws Exception {
        return new PlayerBridge.State(new JSONObject().put("s", name).put("id", id).put("t", at)
                .put("b", loaded).put("d", lasts).put("r", 1));
    }

    private static void until(String what, BooleanSupplier done) throws Exception {
        for (int i = 0; i < 500; i++) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (done.getAsBoolean()) return;
            Thread.sleep(10);
        }
        fail("waited too long: " + what);
    }

    private boolean said(String start) {
        synchronized (notes) { return notes.stream().anyMatch(note -> note.startsWith(start)); }
    }

    @Test public void onePictureEveryTenSeconds() throws Exception {
        List<Previews.Place> all = Previews.parse(list(SECONDS), "https://cdn.example/vod/x/iframes.m3u8");
        assertEquals(200, all.size());
        List<Previews.Place> chosen = Previews.choose(all, SECONDS * 1000);
        assertEquals(40, chosen.size());
        Previews.Place second = chosen.get(1);
        assertEquals(10_000, second.timeMs);
        assertEquals("https://cdn.example/vod/x/hls-seg-2-f1-v1.ts", second.address);
        assertEquals(500, second.from);
        assertEquals(6, second.length);
        assertEquals("fewer pictures than places: the one shown then", 0, Previews.choose(all.subList(0, 1), 60_000).get(5).timeMs);
    }

    @Test public void nearestFirstThenAll() throws Exception {
        previews.found(ID, address);
        assertFalse(previews.isReady(state(ID, 200, 260, SECONDS)));
        previews.update(state(ID, 200, 260, SECONDS));
        until("all", () -> said("previews are complete: 40"));
        assertEquals("where the video is", "10000-10100", asked.get(0));
        List<String> next = new ArrayList<>(asked.subList(1, 3));
        Collections.sort(next);
        assertEquals("then beside it", Arrays.asList("10500-10605", "9500-9595"), next);
        assertEquals("each only once", 40, asked.size());
        assertEquals("behind the video", Process.THREAD_PRIORITY_BACKGROUND, FakeDecoder.priority);
        for (int i = 0; i < 40; i++) assertNotNull("" + i, previews.get(i));
        assertNull(previews.get(-1));
        assertNull(previews.get(40));
    }

    @Test public void theVideoComesFirst() throws Exception {
        previews.found(ID, address);
        previews.update(state(ID, 200, 205, SECONDS));
        Thread.sleep(300);
        assertEquals("the video has only 5 seconds", 0, asked.size());
        assertEquals("the short list does not have to wait", 40, previews.count());
        previews.hurry(100_000);
        until("needed now", () -> asked.size() >= 3);
        assertEquals("where the skip leads", "5000-5050", asked.get(0));
        assertEquals("someone is waiting", Process.THREAD_PRIORITY_DEFAULT, FakeDecoder.priority);
        previews.relax();
        Thread.sleep(300);
        int before = asked.size();
        Thread.sleep(300);
        assertEquals("afterwards it waits again", before, asked.size());
    }

    /** Paused right after the start: nothing more is said about how much is loaded. */
    @Test public void loadsWhilePaused() throws Exception {
        previews.found(ID, address);
        previews.update(state("buffering", ID, 200, 200, SECONDS));
        Thread.sleep(100);
        assertEquals("the video is still starting", 0, previews.count());
        previews.update(state(ID, 200, 205, SECONDS));
        previews.update(state("paused", ID, 201, 206, SECONDS));
        until("all", () -> said("previews are complete: 40"));
    }

    @Test public void onlyForItsOwnVideo() throws Exception {
        previews.found(ID, address);
        previews.update(state("843/64", 200, 260, SECONDS));
        Thread.sleep(200);
        assertTrue(asked.isEmpty());
        previews.update(state(ID, 20, 80, 1000));
        until("another length", () -> said("no previews: "));
        assertFalse(previews.isReady(state(ID, 20, 80, 1000)));
        assertTrue(asked.isEmpty());
    }

    @Test public void whatIsLoadedStays() throws Exception {
        previews.found(ID, address);
        previews.update(state(ID, 0, 60, SECONDS));
        until("some", () -> asked.size() >= 5);
        previews.stop();
        Thread.sleep(200);
        int before = asked.size();
        Thread.sleep(200);
        assertEquals("nothing while the app is away", before, asked.size());
        assertNotNull(previews.get(0));
        previews.update(state(ID, 0, 60, SECONDS));
        until("the rest", () -> said("previews are complete: 40"));
        assertTrue("not everything again: " + asked.size(), asked.size() <= 41);
    }

    /** On 25 December 2026 one "Connection reset" while the list was loading cost all pictures of the video. */
    @Test public void triesAgainAfterAnError() throws Exception {
        broken = 6; // Java itself tries again once, unnoticed
        previews.found(ID, address);
        previews.update(state(ID, 200, 260, SECONDS));
        until("the list", () -> previews.count() == 40);
        assertTrue(said("no previews yet: "));
        until("some", () -> asked.size() >= 5);
        answer = 503;
        until("an error", () -> said("no preview "));
        answer = 206;
        until("all", () -> said("previews are complete: 40"));
        for (int i = 0; i < 40; i++) assertNotNull("" + i, previews.get(i));
    }

    @Test public void givesUp() throws Exception {
        answer = 403;
        previews.found(ID, address);
        previews.update(state(ID, 0, 60, SECONDS));
        until("failures", () -> asked.size() >= 8);
        Thread.sleep(200);
        previews.update(state(ID, 1, 61, SECONDS));
        Thread.sleep(200);
        assertEquals(8, asked.size());
        assertNull(previews.get(0));
    }

    /** Built like the site's: a picture starts and ends in the middle of the groups (PES) of packets. */
    @Test public void takesThePictureOutOfThePackets() throws Exception {
        byte[] picture = new byte[400];
        for (int i = 0; i < picture.length; i++) picture[i] = (byte) (i * 31 + 1);
        System.arraycopy(new byte[] { 0, 0, 0, 1, 9, (byte) 0xF0 }, 0, picture, 0, 6);
        ByteArrayOutputStream piece = new ByteArrayOutputStream();
        piece.write(packet(0x11, true, new byte[] { 0, 0x42 }));                    // something else
        piece.write(packet(0x100, true, group(new byte[] { 7, 7, 7, 7, 7 }, Arrays.copyOf(picture, 165)))); // the end of the one before
        piece.write(packet(0x101, true, new byte[] { 0, 0, 1, (byte) 0xC0, 9, 9, 9, 9, 0, 9 })); // sound
        piece.write(packet(0x100, false, Arrays.copyOfRange(picture, 165, 349)));
        piece.write(packet(0x100, false, Arrays.copyOfRange(picture, 349, 370)));   // with filling
        byte[] end = Arrays.copyOfRange(picture, 370, 400);
        byte[] before = piece.toByteArray();
        piece.write(packet(0x100, true, group(end, Arrays.copyOf(picture, 100))));  // the next picture
        assertArrayEquals(picture, FrameDecoder.unpack(piece.toByteArray()));

        piece.reset();
        piece.write(before);
        piece.write(packet(0x100, true, group(end, new byte[0])));                  // or the piece ends here
        assertArrayEquals(picture, FrameDecoder.unpack(piece.toByteArray()));
        try {
            FrameDecoder.unpack("<html>Not found</html>".repeat(20).getBytes());
            fail();
        } catch (IOException expected) { }
    }

    /** The beginning of a group of packets: its header, the end of one picture and the start of the next. */
    private static byte[] group(byte[] end, byte[] next) {
        byte[] header = { 0, 0, 1, (byte) 0xE0, 0, 0, (byte) 0x80, (byte) 0x80, 5, 1, 2, 3, 4, 5 };
        byte[] all = Arrays.copyOf(header, header.length + end.length + next.length);
        System.arraycopy(end, 0, all, header.length, end.length);
        System.arraycopy(next, 0, all, header.length + end.length, next.length);
        return all;
    }

    private static byte[] packet(int channel, boolean begins, byte[] content) {
        byte[] packet = new byte[188];
        int filling = 184 - content.length;
        packet[0] = 0x47;
        packet[1] = (byte) ((begins ? 0x40 : 0) | channel >> 8);
        packet[2] = (byte) channel;
        packet[3] = (byte) (filling > 0 ? 0x30 : 0x10);
        if (filling > 0) packet[4] = (byte) (filling - 1);
        System.arraycopy(content, 0, packet, 188 - content.length, content.length);
        return packet;
    }

    // ---- On the screen -------------------------------------------------------------------

    private WatchActivity activity;
    private final List<String> sent = new ArrayList<>();

    private void idle(long ms) { Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    private void onState(PlayerBridge.State state) {
        ReflectionHelpers.callInstanceMethod(activity, "onVideoState", ClassParameter.from(PlayerBridge.State.class, state));
    }

    private void open() throws Exception {
        activity = Robolectric.buildActivity(WatchActivity.class).setup().get();
        View strip = ReflectionHelpers.getField(activity, "filmstrip");
        previews = new Previews(FakeDecoder::new, notes::add,
                () -> ReflectionHelpers.callInstanceMethod(activity, "onPreviews"));
        ReflectionHelpers.setField(activity, "previews", previews);
        ReflectionHelpers.setField(strip, "previews", previews);
        ReflectionHelpers.setField(ReflectionHelpers.getField(activity, "bridge"), "frame",
                new androidx.webkit.JavaScriptReplyProxy() {
                    @Override public void postMessage(String message) { sent.add(message); }
                    @Override public void postMessage(byte[] bytes) { }
                });
        onState(state(ID, 200, 260, SECONDS));
        WebView web = ReflectionHelpers.getField(activity, "web");
        Shadows.shadowOf(web).getWebChromeClient().onShowCustomView(new FrameLayout(activity), () -> { });
        idle(6000);
    }

    private void press(int code) {
        View window = activity.getWindow().getDecorView();
        window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
        idle(400);
    }

    private boolean isShown(String field) {
        View view = ReflectionHelpers.getField(activity, field);
        return view.getVisibility() == View.VISIBLE;
    }

    @Test public void shownWhileSkipping() throws Exception {
        open();
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertFalse("without pictures as before", isShown("filmstrip"));
        assertTrue(isShown("centerControls"));
        idle(1500);

        previews.found(ID, address);
        onState(state(ID, 200, 260, SECONDS));
        until("all", () -> said("previews are complete"));
        assertFalse(isShown("filmstrip"));
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertTrue(isShown("filmstrip"));
        assertFalse("the buttons would be behind it", isShown("centerControls"));
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        draw("previews.png");
        idle(1500);
        assertFalse("the skip is over", isShown("filmstrip"));
        assertTrue(isShown("centerControls"));

        press(KeyEvent.KEYCODE_DPAD_LEFT);
        assertTrue(isShown("filmstrip"));
        press(KeyEvent.KEYCODE_BACK);
        idle(500);
        assertFalse("hidden with the controls", isShown("filmstrip"));
    }

    /** The first skip can come before the list. */
    @Test public void appearsAsSoonAsThereIsAList() throws Exception {
        open();
        previews.found(ID, address);
        broken = 4;
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        until("the row", () -> isShown("filmstrip"));
        assertFalse(isShown("centerControls"));
        press(KeyEvent.KEYCODE_BACK);
        previews.hurry(0);
        until("all", () -> said("previews are complete"));
        assertFalse("not without the controls", isShown("filmstrip"));
    }

    /** Skips from this time with one key, pressed or held, and says where the video goes on. */
    private double skip(double from, int code, int presses, int heldMs) throws Exception {
        onState(state("paused", ID, from, from + 60, SECONDS));
        idle(1500);
        sent.clear();
        View window = activity.getWindow().getDecorView();
        for (int i = 0; i < presses; i++) {
            long start = SystemClock.uptimeMillis();
            window.dispatchKeyEvent(new KeyEvent(start, start, KeyEvent.ACTION_DOWN, code, 0));
            for (int ms = 400, n = 1; ms <= heldMs; ms += 50, n++) {
                idle(ms == 400 ? 400 : 50);
                window.dispatchKeyEvent(new KeyEvent(start, start + ms, KeyEvent.ACTION_DOWN, code, n));
            }
            window.dispatchKeyEvent(new KeyEvent(start, start + heldMs, KeyEvent.ACTION_UP, code, 0));
            idle(200);
        }
        idle(1500);
        assertEquals("one jump: " + sent, 1, sent.stream().filter(m -> m.startsWith("seek:")).count());
        for (String message : sent) if (message.startsWith("seek:")) return Double.parseDouble(message.substring(5));
        return -1;
    }

    /** The video went on up to five seconds away from the picture that was shown. */
    @Test public void goesOnAtThePictureThatWasShown() throws Exception {
        open();
        previews.found(ID, address);
        onState(state(ID, 200, 260, SECONDS));
        until("all", () -> said("previews are complete"));
        int right = KeyEvent.KEYCODE_DPAD_RIGHT, left = KeyEvent.KEYCODE_DPAD_LEFT;
        // A moment after the start of the picture, so that it is surely the one seen first.
        assertEquals(210.1, skip(203.7, right, 1, 0), 0.01);
        assertEquals("then exactly ten seconds each", 230.1, skip(203.7, right, 3, 0), 0.01);
        assertEquals(190.1, skip(203.7, left, 1, 0), 0.01);
        assertEquals(170.1, skip(203.7, left, 3, 0), 0.01);
        for (double from = 100; from < 120; from += 0.7) {
            double to = skip(from, right, 1, 0), back = skip(from, left, 1, 0);
            assertEquals("from " + from, 0.1, to % 10, 0.01);
            assertEquals("from " + from, 0.1, back % 10, 0.01);
            assertTrue(from + " to " + to, to - from >= 5 && to - from <= 15.2);
            assertTrue(from + " back to " + back, from - back >= 4.8 && from - back <= 15);
        }
        double held = skip(52.3, right, 1, 1500);
        assertEquals("held", 0.1, held % 10, 0.01);
        assertTrue("held to " + held, held > 110 && held < 260);
        assertEquals("the beginning", 0, skip(3, left, 1, 0), 0.01);
        assertEquals("the end", SECONDS, skip(395, right, 1, 0), 0.01);
        assertEquals("held to the end", SECONDS, skip(300, right, 1, 4000), 0.01);
    }

    /** The list can come while an arrow is held. */
    @Test public void noJumpWhenTheListComesWhileSkipping() throws Exception {
        open();
        onState(state("paused", ID, 100, 160, SECONDS));
        View window = activity.getWindow().getDecorView();
        int right = KeyEvent.KEYCODE_DPAD_RIGHT;
        long start = SystemClock.uptimeMillis();
        window.dispatchKeyEvent(new KeyEvent(start, start, KeyEvent.ACTION_DOWN, right, 0));
        idle(400);
        window.dispatchKeyEvent(new KeyEvent(start, start + 400, KeyEvent.ACTION_DOWN, right, 1));
        previews.found(ID, address);
        previews.update(state("paused", ID, 100, 160, SECONDS));
        until("the list", () -> previews.count() == 40);
        for (int ms = 450, n = 2; ms <= 700; ms += 50, n++) {
            idle(50);
            window.dispatchKeyEvent(new KeyEvent(start, start + ms, KeyEvent.ACTION_DOWN, right, n));
        }
        window.dispatchKeyEvent(new KeyEvent(start, start + 700, KeyEvent.ACTION_UP, right, 0));
        idle(1500);
        double to = Double.parseDouble(sent.get(sent.size() - 1).substring(5));
        assertTrue("to " + to, to > 125 && to < 185);
        assertEquals(0.1, to % 10, 0.01);
    }

    private void draw(String name) throws IOException {
        View window = activity.getWindow().getDecorView();
        Bitmap bitmap = Bitmap.createBitmap(window.getWidth(), window.getHeight(), Bitmap.Config.ARGB_8888);
        for (int i = 0; i < 20; i++) window.draw(new Canvas(bitmap)); // the row glides to its place
        try (FileOutputStream out = new FileOutputStream(new File(System.getProperty("shots"), name))) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
}
