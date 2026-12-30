package tv.family.che;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.ComponentCallbacks2;
import android.content.Intent;
import android.os.Looper;
import android.view.KeyEvent;
import android.webkit.WebView;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.time.Duration;

/** Android's WebView is there before somebody chooses a video, and does not disturb before that. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w960dp-h540dp-land-television")
public class WarmUpTest {
    @After public void end() { WarmUp.release(); }

    private static WebView page() { return ReflectionHelpers.getStaticField(WarmUp.class, "page"); }

    private static void idle(long ms) throws Exception {
        for (int i = 0; i < 10; i++) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms / 10));
            Thread.sleep(5);
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @Test public void onceNobodyPressesAKey() throws Exception {
        ActivityController<HomeActivity> home = Robolectric.buildActivity(HomeActivity.class).setup();
        for (int i = 0; i < 5; i++) {
            idle(800);
            home.get().dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN));
            assertNull(page());
        }
        idle(1500);
        assertNotNull(page());

        home.get().onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW);
        assertNotNull("the app is still in front", page());
        WebView first = page();
        home.get().onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND);
        assertNull(page());
        assertTrue(Shadows.shadowOf(first).wasDestroyCalled());
    }

    @Test public void notWhileAVideoStarts() throws Exception {
        ActivityController<HomeActivity> home = Robolectric.buildActivity(HomeActivity.class).setup();
        idle(800);
        home.pause();
        idle(3000);
        assertNull(page());
        home.resume();
        idle(1500);
        WebView first = page();
        assertNotNull(first);
        ActivityController<WatchActivity> video = Robolectric.buildActivity(WatchActivity.class, new Intent()).setup();
        assertNull("the video has its own page", page());
        assertTrue(Shadows.shadowOf(first).wasDestroyCalled());
        assertFalse(video.get().isFinishing());
        video.pause().stop().destroy();
    }
}
