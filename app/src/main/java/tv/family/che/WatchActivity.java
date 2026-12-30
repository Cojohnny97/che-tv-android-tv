package tv.family.che;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.SystemClock;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.PixelCopy;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SslErrorHandler;
import android.webkit.WebBackForwardList;
import android.webkit.WebChromeClient;
import android.webkit.WebHistoryItem;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.ui.DefaultTimeBar;
import androidx.media3.ui.PlayerControlView;
import androidx.media3.ui.TimeBar;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;

/**
 * The website and the standard player controls for full screen videos. On the site the arrows
 * either jump from object to object (nav.js) or move a pointer; holding OK switches.
 */
@OptIn(markerClass = UnstableApi.class)
public final class WatchActivity extends Activity {
    static final String EXTRA_URL = "url";
    /** The page is opened to look around, not to play its video. */
    static final String EXTRA_BROWSE = "browse";
    /** Instead of a page: the channel's programme, from the item with this id or, if empty, from now. */
    static final String EXTRA_STREAM = "stream";
    /** With EXTRA_URL: the video's number. The site stays covered until it runs in full screen, see {@link #watch}. */
    static final String EXTRA_DIRECT = "direct";
    private static final String EXTRA_SHOW = "show", EXTRA_TITLE = "title", EXTRA_IMAGE = "image", EXTRA_PICTURE = "picture";

    /** Shorter videos are ads and teasers; they are neither remembered nor resumed. */
    private static final long MIN_DURATION_MS = 90_000;
    private static final long MIN_POSITION_MS = 10_000;
    /** The player is where it should be: it begins up to six seconds before (PlayerPage). */
    private static final long NEAR_MS = 7000;
    private static final long SAVE_EVERY_MS = 10_000;
    private static final long THUMBNAIL_EVERY_MS = 60_000;
    private static final int CONTROLS_TIMEOUT_MS = 4000;
    /** The next programme if a video of the stream has not started by then, and how often in a row. */
    private static final long START_WITHIN_MS = 45_000;
    private static final int MAX_FAILURES = 4;
    /** The full screen comes at the latest so long after it was asked for. */
    private static final long EARLY_MS = 4000;
    /** Whoever was away longer than this gets what is on now. */
    private static final long AWAY_MS = 2 * 60_000;

    private final PlayerBridge bridge = new PlayerBridge();
    private final WebPlayer player = new WebPlayer(bridge);
    private History history;
    private CursorLayout root;
    private WebView web;
    private PlayerControlView controls;
    private DefaultTimeBar timeBar;
    private View topBar, centerControls;
    private Previews previews;
    private Filmstrip filmstrip;
    private TextView title, skipHint;
    private Report report;

    private View fullscreenView;
    private WebChromeClient.CustomViewCallback fullscreenCallback;
    private boolean siteUi, adMode, running, scrubbing;
    /** The app is on the screen. Otherwise no video may run. */
    private boolean resumed;
    private boolean skipOffered;
    private float skipX, skipY;
    private boolean left, right, up, down;

    private SharedPreferences settings;
    private boolean jumpBetweenObjects, jumpUnavailable, okPressed, holdExplained;
    /** Where the time bar is while skipping, and where it would be if it did not go from picture to picture. */
    private long skipTo, skipWish;
    private long jumpSent, lastSkip;

    /** Where the player will be pressed as soon as it knows that this means full screen. */
    private float pressX, pressY;
    private boolean pressPending;
    private final Runnable pressPlayer = () -> {
        boolean press = pressPending && fullscreenView == null;
        pressPending = false;
        if (press) root.press(pressX * root.getWidth(), pressY * root.getHeight());
    };
    /** A video was chosen: it goes to full screen by itself, unless it is still the one before. */
    private boolean fullscreenWanted;
    private String videoBefore;
    private long wantedSince, enlargedEarly = -EARLY_MS;

    private final LatePictures pictures = new LatePictures();
    private PlayerBridge.State lastState;
    private History.Entry episode;
    /** The video has been watched in full screen. On its page the site also starts videos nobody has chosen. */
    private boolean seenLarge;
    private String lookedUp, resumeChecked;
    private long lastSave, lastThumbnail;

    /** Only if the channel's programme is played. */
    private Stream stream;
    private Stream.Program program;
    /** The video comes from one of the app's own lists and leads back there, without the site being seen. */
    private boolean direct;
    /** The video that was chosen there. */
    private History.Entry chosen;
    /** Videos are opened without the site's page around the player, see {@link PlayerPage}; and one is open that way now. */
    private boolean alone, bare;
    private View allEpisodes;

    /** Covers the site until the video is running in full screen: in the programme, and for a chosen video. */
    private FrameLayout curtain;
    /** It is fading away just now. */
    private boolean opening;
    private Hero announcement;
    private ProgressBar loading;
    /** The programme's video was sent to its place; no programme could be found. */
    private boolean placed, nothingFound;
    private boolean leftRunning;
    private long placeMs, leftAt;
    private int failures;
    private final Runnable giveUp = () -> {
        if (bare) onNoPlayer("did not start");
        else if (stream != null) skipProgram("did not start"); else showSite("the video did not start");
    };

    /** Plays a video of the app's own lists: from where it was left, if it has been watched before. */
    static void watch(Activity from, History.Entry video, File picture) {
        from.startActivity(new Intent(from, WatchActivity.class).putExtra(EXTRA_URL, video.address())
                .putExtra(EXTRA_DIRECT, video.id).putExtra(EXTRA_SHOW, video.show).putExtra(EXTRA_TITLE, video.title)
                .putExtra(EXTRA_IMAGE, video.image).putExtra(EXTRA_PICTURE, picture.getPath())
                .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION));
    }

    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(Language.wrap(base)); }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Pictures.forget();
        history = new History(this);
        report = new Report(this);
        settings = getSharedPreferences("settings", MODE_PRIVATE);
        jumpBetweenObjects = settings.getBoolean("jump", true);
        holdExplained = settings.getBoolean("backHeld", false);
        report.add("version " + BuildConfig.VERSION_NAME + ", Android " + Build.VERSION.RELEASE + ", " + Build.MODEL);
        root = new CursorLayout(this);
        root.setBackgroundColor(Color.BLACK);
        setContentView(root);
        createControls();
        createWebView();
        report.add("WebView is there");
        WarmUp.release();
        alone = HomeActivity.isDirect(this);
        String url = getIntent().getStringExtra(EXTRA_URL), item = getIntent().getStringExtra(EXTRA_STREAM);
        if (item != null) {
            createStream();
            stream.join(item.isEmpty() ? null : item);
            return;
        }
        boolean play = url != null && !getIntent().getBooleanExtra(EXTRA_BROWSE, false);
        if (play && getIntent().hasExtra(EXTRA_DIRECT)) {
            coverSite();
            open(chosen, placeMs);
        } else {
            if (play) pictures.hold(web);
            web.loadUrl(url != null ? url : BuildConfig.START_URL);
        }
        if (play) wantFullscreen("");
        if (!direct) explainKeys();
    }

    /** Opens a video's page, with or without what is around the player. It begins there; -1 is up to the site. */
    private void open(History.Entry video, long positionMs) { open(video, positionMs, 0); }

    private void open(History.Entry video, long positionMs, float over) {
        bare = alone;
        pictures.hold(web);
        web.loadUrl(bare ? PlayerPage.address(video.id, video.page, positionMs, over) : video.address());
    }

    private void explainKeys() { if (!settings.contains("jump")) setJumping(true); }

    private void createControls() {
        float dp = getResources().getDisplayMetrics().density;
        controls = new PlayerControlView(this);
        controls.setPlayer(player);
        controls.setShowPreviousButton(false);
        controls.setShowNextButton(false);
        controls.setShowTimeoutMs(CONTROLS_TIMEOUT_MS);
        timeBar = controls.findViewById(androidx.media3.ui.R.id.exo_progress);
        timeBar.addListener(new TimeBar.OnScrubListener() {
            @Override public void onScrubStart(TimeBar bar, long position) {
                scrubbing = true;
                showPreviews(position);
            }
            @Override public void onScrubMove(TimeBar bar, long position) { showPreviews(position); }
            @Override public void onScrubStop(TimeBar bar, long position, boolean canceled) {
                scrubbing = false;
                hidePreviews();
            }
        });
        centerControls = controls.findViewById(androidx.media3.ui.R.id.exo_center_controls);
        previews = new Previews(FrameDecoder::new, report::add, this::onPreviews);
        filmstrip = new Filmstrip(this, previews);
        controls.hideImmediately();

        title = new TextView(this);
        title.setTextColor(Color.WHITE);
        title.setTextSize(20);
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding((int) (48 * dp), (int) (24 * dp), (int) (48 * dp), (int) (24 * dp));
        bar.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] { 0xAA000000, 0x00000000 }));
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        if (getIntent().hasExtra(EXTRA_STREAM)) {
            addButton(bar, R.string.next_program, this::nextProgram);
        }
        if (getIntent().hasExtra(EXTRA_DIRECT)) {
            allEpisodes = addButton(bar, R.string.all_episodes, this::openEpisodes);
            allEpisodes.setVisibility(View.GONE);
        }
        addButton(bar, R.string.site_player, () -> setSiteUi(true));
        bar.setVisibility(View.GONE);
        topBar = bar;
        controls.addVisibilityListener(visibility -> {
            topBar.setVisibility(visibility);
            if (visibility != View.VISIBLE) hidePreviews();
        });

        skipHint = new TextView(this);
        skipHint.setText(R.string.skip_hint);
        skipHint.setTextColor(Color.WHITE);
        skipHint.setTextSize(20);
        skipHint.setPadding((int) (20 * dp), (int) (10 * dp), (int) (20 * dp), (int) (10 * dp));
        skipHint.setBackgroundColor(0xCC000000);
        skipHint.setVisibility(View.GONE);
        FrameLayout.LayoutParams bottom = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bottom.bottomMargin = (int) (40 * dp);

        root.addView(controls, new FrameLayout.LayoutParams(-1, -1));
        root.addView(filmstrip, new FrameLayout.LayoutParams(-1, -1));
        root.addView(skipHint, bottom);
        root.addView(topBar, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
    }

    private View addButton(LinearLayout bar, int label, Runnable action) {
        float dp = getResources().getDisplayMetrics().density;
        View button = BrowseActivity.button(this, getString(label), 15, action);
        LinearLayout.LayoutParams beside = new LinearLayout.LayoutParams(-2, (int) (BrowseActivity.BUTTON_HEIGHT * dp));
        beside.leftMargin = (int) (12 * dp);
        bar.addView(button, beside);
        return button;
    }

    @SuppressLint("SetJavaScriptEnabled")
    static void configure(WebView web) {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        // Embedded players keep their session in third-party cookies.
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
    }

    private void createWebView() {
        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        root.addView(web, 0, new FrameLayout.LayoutParams(-1, -1));
        root.setTarget(web);

        configure(web);
        web.getSettings().setSupportMultipleWindows(true); // see onCreateWindow

        web.setWebViewClient(new Pages());
        web.setWebChromeClient(new Chrome());
        bridge.reset();
        bridge.attach(web, new PlayerBridge.Listener() {
            @Override public void onState(PlayerBridge.State state) { onVideoState(state); }
            @Override public void onSkip(boolean offered, float x, float y) {
                skipOffered = offered;
                skipX = x;
                skipY = y;
                updateAdMode();
            }
            @Override public void onReady() { pressPlayer.run(); }
            @Override public void onNote(String note) { report.add(note); }
            @Override public void onPreviews(String id, String address) { previews.found(id, address); }
            @Override public void onBlocked(String id) { onVideoBlocked(id); }
            @Override public void onPlayer() { enlargeEarly(); }
            @Override public void onOver() {
                report.add("nothing follows");
                if (direct && !isCovered()) finish(); // back to where it was chosen
            }
            @Override public void onNext(String id, String page, String name) { openNext(id, page, name); }
        });
    }

    // ---- Remote control ------------------------------------------------------------------

    /** The native controls are in charge: a video is full screen and reports its state. */
    private boolean nativeControls() {
        return fullscreenView != null && bridge.hasVideo() && !siteUi && !adMode;
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if (holdsBack(e)) return true;
        if (stream != null && channelKey(e)) return true;
        if (isCovered()) return curtainKey(e) || super.dispatchKeyEvent(e); // the volume
        return nativeControls() ? playerKey(e) : pageKey(e);
    }

    private boolean holdsBack(KeyEvent e) {
        boolean leaving = isFinishing();
        if (!HomeActivity.isCalled(this, e)) return false;
        if (!leaving) report.add("Back is held: start screen");
        return true;
    }

    private boolean playerKey(KeyEvent e) {
        int code = e.getKeyCode();
        boolean isDown = e.getAction() == KeyEvent.ACTION_DOWN;
        if (code == KeyEvent.KEYCODE_BACK) {
            if (!isDown && !e.isCanceled()) {
                if (controls.isVisible() && running) controls.hide();
                else if (stream != null || direct) finish(); // back to where it was chosen
                else leaveFullscreen();
            }
            return true;
        }
        if (code == KeyEvent.KEYCODE_MENU) {
            if (!isDown) setSiteUi(true);
            return true;
        }
        if (controls.dispatchMediaKeyEvent(e)) {
            showControls();
            return true;
        }
        boolean ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER;
        boolean sideways = code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT;
        boolean vertical = code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN;
        if (!ok && !sideways && !vertical) return super.dispatchKeyEvent(e);

        // OK pauses and the side arrows seek, wherever the focus is, except on another button. The
        // arrows also do so on the round buttons in the middle: one of them is always selected at first.
        View focus = root.findFocus();
        boolean onButton = controls.isFullyVisible() && focus != timeBar
                && (isInside(focus, controls) || isInside(focus, topBar))
                && !(sideways && isInside(focus, centerControls));
        if (onButton || ok && scrubbing) {
            boolean handled = super.dispatchKeyEvent(e);
            if (nativeControls()) showControls(); // restart the auto-hide timer
            return handled;
        }
        if (ok) {
            if (isDown && e.getRepeatCount() == 0) {
                if (player.getPlayWhenReady()) player.pause(); else player.play();
                showControls();
            }
            return true;
        }
        if (sideways) {
            if (isDown) {
                controls.show();
                timeBar.requestFocus();
                skip(e);
            }
            return true;
        }
        if (!controls.isFullyVisible()) {
            if (isDown) reveal();
            return true;
        }
        if (focus != timeBar) return !isDown || controls.findViewById(androidx.media3.ui.R.id.exo_play_pause).requestFocus();
        controls.show();
        return super.dispatchKeyEvent(e);
    }

    /**
     * While paused the controls stay on the screen. That has to be set before they appear: until they
     * are fully visible, a change would come too late for the timer that hides them.
     */
    private void showControls() {
        controls.setShowTimeoutMs(player.getPlayWhenReady() ? CONTROLS_TIMEOUT_MS : 0);
        reveal();
    }

    /** While the controls fade out, Android selects a button that is still there, the settings. */
    private void reveal() {
        if (!controls.isFullyVisible()) timeBar.requestFocus();
        controls.show();
    }

    /**
     * Moves the time bar. If there are pictures, it goes from one to the next, so that the video goes on
     * exactly with what was shown. The first press then skips 5 to 15 seconds, each further one 10.
     */
    private void skip(KeyEvent e) {
        int direction = e.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1;
        long step = skipStep(e), duration = player.getDuration();
        long from = scrubbing ? skipTo : player.getCurrentPosition();
        if (!scrubbing || e.getRepeatCount() == 0) skipWish = from;
        skipWish = Math.max(0, skipWish + direction * step);
        if (duration > 0) skipWish = Math.min(duration, skipWish);
        if (isEpisode(lastState) && previews.isReady(lastState)) {
            boolean limit = skipWish == 0 || skipWish == duration;
            long to = limit ? skipWish : Math.min(duration, previews.start(skipWish));
            if ((to - from) * direction <= 0) {
                if (e.getRepeatCount() > 0) return; // held: not yet at the next picture
                to = skipWish;
            }
            step = Math.max(1, Math.abs(to - from)); // the time bar refuses 0
            if (!scrubbing) timeBar.setPosition(from); // it is only told now and then
        }
        timeBar.setKeyTimeIncrement(step);
        timeBar.onKeyDown(e.getKeyCode(), e);
    }

    /**
     * A press skips 10 seconds. While the key is held it gets faster, from about one minute of video
     * per second to five, no matter how often the remote control repeats the key.
     */
    private long skipStep(KeyEvent e) {
        long since = Math.min(250, e.getEventTime() - lastSkip);
        lastSkip = e.getEventTime();
        if (e.getRepeatCount() == 0) return WebPlayer.SEEK_MS;
        float held = (e.getEventTime() - e.getDownTime()) / 1000f;
        return Math.max(1, (long) (Math.min(300, 40 + 60 * held) * since)); // the time bar refuses 0
    }

    /** There is a list or another picture. The first skip can come before the list. */
    private void onPreviews() {
        if (scrubbing && controls.isVisible() && filmstrip.getVisibility() != View.VISIBLE) showPreviews(skipTo);
        filmstrip.invalidate();
    }

    /** Shows where the skip leads. Without pictures the time bar has to do, as before. */
    private void showPreviews(long position) {
        skipTo = position;
        if (!isEpisode(lastState)) return;
        previews.update(lastState);
        previews.hurry(position);
        if (!previews.isReady(lastState)) return;
        filmstrip.show(position);
        centerControls.setVisibility(View.INVISIBLE);
    }

    private void hidePreviews() {
        previews.relax();
        filmstrip.hide();
        centerControls.setVisibility(View.VISIBLE);
    }

    private static boolean isInside(View view, View parent) {
        for (Object v = view; v instanceof View; v = ((View) v).getParent()) if (v == parent) return true;
        return false;
    }

    private boolean pageKey(KeyEvent e) {
        boolean isDown = e.getAction() == KeyEvent.ACTION_DOWN;
        boolean first = isDown && e.getRepeatCount() == 0;
        if (first) {
            fullscreenWanted = false; // the person has something else in mind
            pictures.load();
        }
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (jumping()) return jump("left", isDown);
                left = isDown; return move();
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (jumping()) return jump("right", isDown);
                right = isDown; return move();
            case KeyEvent.KEYCODE_DPAD_UP:
                if (jumping()) return jump("up", isDown);
                up = isDown; return move();
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (jumping()) return jump("down", isDown);
                down = isDown; return move();
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                if (first) {
                    okPressed = true;
                } else if (isDown && okPressed && e.isLongPress() && fullscreenView == null) {
                    okPressed = false;
                    setJumping(!jumpBetweenObjects);
                } else if (!isDown && okPressed) {
                    okPressed = false;
                    pressOk();
                }
                return true;
            case KeyEvent.KEYCODE_PAGE_UP:
            case KeyEvent.KEYCODE_CHANNEL_UP:
                if (isDown) root.scroll(root.getHeight() / 2f);
                return true;
            case KeyEvent.KEYCODE_PAGE_DOWN:
            case KeyEvent.KEYCODE_CHANNEL_DOWN:
                if (isDown) root.scroll(-root.getHeight() / 2f);
                return true;
            case KeyEvent.KEYCODE_BACK:
                if (!isDown && !e.isCanceled()) goBack();
                return true;
            default:
                return controls.dispatchMediaKeyEvent(e) || super.dispatchKeyEvent(e);
        }
    }

    private void pressOk() {
        if (jumping()) jump("ok", true);
        else if (fullscreenView == null || root.isCursorVisible()) root.click();
        else if (skipOffered) root.press(skipX * root.getWidth(), skipY * root.getHeight());
        else root.showCursor(); // no blind click on an ad
    }

    private boolean jumping() {
        return jumpBetweenObjects && !jumpUnavailable && fullscreenView == null;
    }

    private void setJumping(boolean on) {
        if (!on) jump("off", true);
        jumpBetweenObjects = on;
        jumpUnavailable = false;
        settings.edit().putBoolean("jump", on).apply();
        releaseArrows();
        if (on) {
            root.hideCursor();
            jump("on", true);
        } else {
            root.showCursor();
        }
        Toast.makeText(this, on ? R.string.mode_objects : R.string.mode_pointer, Toast.LENGTH_LONG).show();
    }

    /** Asks nav.js to select the next object, or where to press the selected one. */
    private boolean jump(String command, boolean isDown) {
        long now = SystemClock.uptimeMillis();
        boolean key = "ok".equals(command);
        boolean arrow = !key && !"on".equals(command) && !"off".equals(command) && !"player".equals(command)
                && !"early".equals(command);
        // A held key repeats faster than the page can follow.
        if (!isDown || arrow && now - jumpSent < 140) return true;
        jumpSent = now;
        WebView asked = web;
        asked.evaluateJavascript("window.__cheNav ? window.__cheNav('" + command + "') : null", answer -> {
            if (asked != web || fullscreenView != null) return;
            try {
                JSONObject json = new JSONObject(answer), tap = json.optJSONObject("tap");
                if (tap == null) return;
                pressX = (float) tap.optDouble("x");
                pressY = (float) tap.optDouble("y");
                pressPending = true;
                root.removeCallbacks(pressPlayer);
                if (json.optBoolean("player")) {
                    // nav.js has told the player that its video is meant and not the pause button
                    // in the middle. Its answer is onReady; a player without player.js has none.
                    root.postDelayed(pressPlayer, 2500);
                } else {
                    pressPlayer.run();
                }
                if (json.optBoolean("episode")) wantFullscreen(lastState == null ? "" : lastState.id);
            } catch (JSONException e) {
                // The other commands may come before the page is there; that says nothing about it.
                if (!jumping() || !key && !arrow) return;
                // The page does not have the script or it failed: use the pointer here.
                report.add("no object navigation: " + answer);
                jumpUnavailable = true;
                root.showCursor();
            }
        });
        return true;
    }

    private void wantFullscreen(String notThis) {
        fullscreenWanted = true;
        videoBefore = notThis;
        wantedSince = SystemClock.elapsedRealtime();
    }

    /** While the video is still loading behind the cover, there is time for the full screen. */
    private void enlargeEarly() {
        if (!bare || !resumed || !fullscreenWanted || !isCovered() || fullscreenView != null) return;
        enlargedEarly = SystemClock.elapsedRealtime();
        jump("early", true);
    }

    private void enlargeIfWanted(PlayerBridge.State state) {
        if (!resumed || !fullscreenWanted || !"playing".equals(state.name)) return;
        // A second press while the first one is taking effect would pause the video.
        if (SystemClock.elapsedRealtime() - enlargedEarly < EARLY_MS) return;
        long waited = SystemClock.elapsedRealtime() - wantedSince;
        if (state.id.equals(videoBefore) && waited < 3000) return;
        fullscreenWanted = false;
        if (waited < 60_000 && fullscreenView == null) jump("player", true);
    }

    private boolean move() {
        root.setDirection((right ? 1 : 0) - (left ? 1 : 0), (down ? 1 : 0) - (up ? 1 : 0));
        return true;
    }

    private void releaseArrows() {
        left = right = up = down = false;
        move();
    }

    private void goBack() {
        if (siteUi) setSiteUi(false);
        else if (stream != null || direct) finish();
        else if (fullscreenView != null) leaveFullscreen();
        else if (web.canGoBack() && !cameFromPlayer()) {
            web.goBack();
            explainHolding();
        } else finish(); // back to the start screen
    }

    /** The page before this one is the app's own: the site was only opened because a video did not start there. */
    private boolean cameFromPlayer() {
        WebBackForwardList list = web.copyBackForwardList();
        WebHistoryItem before = list.getItemAtIndex(list.getCurrentIndex() - 1);
        return before != null && PlayerPage.isMeant(Uri.parse(before.getUrl()));
    }

    /** Someone goes back page by page: tells once per visit that there is a shorter way, until it was used. */
    private void explainHolding() {
        if (holdExplained) return;
        holdExplained = true;
        Toast.makeText(this, R.string.hold_back, Toast.LENGTH_LONG).show();
    }

    // ---- Video state, resume and history -------------------------------------------------

    private void onVideoState(PlayerBridge.State state) {
        boolean otherVideo = lastState != null && !lastState.id.equals(state.id);
        if (otherVideo) {
            saveHistory();
            episode = null;
            lookedUp = null;
            seenLarge = false;
        }
        boolean firstState = lastState == null;
        boolean newVideo = firstState || otherVideo || lastState.durationMs != state.durationMs;
        if (lastState == null || !lastState.name.equals(state.name)) {
            report.add("video is " + state.name + " at " + state.positionMs / 1000 + " s");
        }
        lastState = state;
        if (fullscreenView != null && isEpisode(state) && state.isRunning()) seenLarge = true;
        // The app was left while the video was still loading: there was nothing to pause yet.
        if (!resumed && state.isRunning()) bridge.send("pause");
        player.update(state);
        updateAdMode();
        // Full screen was opened while the video was still loading.
        if (firstState && fullscreenView != null) applyControls();
        if (running != state.isRunning()) {
            running = !running;
            if (running) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            // While paused the controls stay on the screen.
            controls.setShowTimeoutMs(running ? CONTROLS_TIMEOUT_MS : 0);
            if (!running) saveHistory();
        }
        if (newVideo) {
            if (episode == null && stream == null) title.setText(bare ? chosen.show : web.getTitle());
            report.add("VIDEO " + state.durationMs / 1000 + " s, live " + state.live + ", " + state.name);
        }
        // Not while it is still loading, that is exactly when they would be in the way.
        if ("playing".equals(state.name) && isEpisode(state)) pictures.load();
        if (stream != null) {
            followProgram(state);
        } else {
            lookUp(state);
            resumeIfKnown(state);
            if (direct) uncover(state);
        }
        enlargeIfWanted(state);
        if (resumed && isEpisode(state)) previews.update(state);
        long now = SystemClock.elapsedRealtime();
        if (running && now - lastSave > SAVE_EVERY_MS) saveHistory();
        if (running && now - lastThumbnail > THUMBNAIL_EVERY_MS) takeThumbnail(now);
    }

    private static boolean isEpisode(PlayerBridge.State state) {
        return state != null && !state.live && state.durationMs >= MIN_DURATION_MS;
    }

    /** Asks the page which show and episode this is, see episodes.js. */
    private void lookUp(PlayerBridge.State state) {
        String known = state.id + " " + state.title;
        if (!isEpisode(state) || state.id.isEmpty() || known.equals(lookedUp)) return;
        if (episode != null && state.title.isEmpty()) return; // the player has only hidden its title
        lookedUp = known;
        WebView asked = web;
        asked.evaluateJavascript("window.__cheEpisode ? window.__cheEpisode(" + JSONObject.quote(state.id) + ", "
                + JSONObject.quote(state.title) + ") : null", answer -> {
            if (asked != web || lastState == null || !lastState.id.equals(state.id)) return;
            History.Entry found = new History.Entry();
            try {
                JSONObject json = new JSONObject(answer);
                found.id = state.id;
                found.page = json.getString("page");
                // The page's heading changes with the season; the player always has the plain name.
                found.show = History.showName(firstOf(state.show, json.optString("show"), bare ? chosen.show : web.getTitle()));
                found.title = firstOf(json.optString("episode"), state.title);
                found.image = json.optString("image");
                History.Entry before = history.find(state.id);
                if (found.title.isEmpty() && before != null) {
                    // The page has no card for this episode, and only a picture of the show.
                    found.title = before.title;
                    found.image = firstOf(before.image, found.image);
                }
                if (chosen != null && chosen.id.equals(state.id)) { // the list knows it better than the page
                    found.title = firstOf(chosen.title, found.title);
                    found.image = firstOf(chosen.image, found.image);
                }
                found.title = firstOf(found.title, found.show);
            } catch (JSONException e) {
                report.add("no page for video " + state.id);
                return;
            }
            episode = found;
            onEpisode();
            if (bare && !found.id.equals(chosen.id)) lookUpInList(found);
        });
    }

    private void onEpisode() {
        title.setText(episode.show.equals(episode.title) ? episode.show
                : episode.show + " – " + Language.episode(this, episode.title));
        report.add("video " + episode.id + " is " + title.getText() + ", picture " + episode.image);
        saveHistory();
        Pictures.fetch(episode.image, history.thumbnail(episode.id), result -> report.add("picture " + result));
    }

    /** The player alone only knows which episode follows. What it is called there and its picture are in the show's list. */
    private void lookUpInList(History.Entry following) {
        new Thread(() -> {
            Shows.Episode listed = Shows.find(following);
            if (listed != null) runOnUiThread(() -> {
                if (episode != following || isDestroyed()) return;
                following.title = firstOf(listed.title, following.title);
                following.image = firstOf(listed.image, following.image);
                onEpisode();
            });
        }).start();
    }

    /** As if it had been chosen in the list. */
    private void openNext(String id, String page, String name) {
        if (!hasEnded()) return;
        report.add("the player does not go on to " + id);
        History.Entry next = new History.Entry();
        next.id = id;
        next.page = page;
        next.show = (episode != null ? episode : chosen).show;
        next.title = name;
        next.image = chosen.image;
        new Thread(() -> {
            Shows.Episode listed = Shows.find(next);
            runOnUiThread(() -> {
                if (!hasEnded()) return;
                if (listed != null) {
                    next.title = firstOf(listed.title, next.title);
                    next.image = firstOf(listed.image, next.image);
                }
                watch(this, next, Pictures.in(Pictures.folder(this, "shows"), next.image));
                finish();
            });
        }).start();
    }

    private boolean hasEnded() {
        return direct && resumed && !isCovered() && !isFinishing() && lastState != null && "ended".equals(lastState.name);
    }

    private static String firstOf(String... texts) {
        for (String text : texts) if (!TextUtils.isEmpty(text)) return text.trim();
        return "";
    }

    private void resumeIfKnown(PlayerBridge.State state) {
        if (!isEpisode(state) || state.id.isEmpty()) return;
        String key = state.id + " " + state.durationMs / 1000;
        if (key.equals(resumeChecked)) return;
        // The next episode is known before it runs, and the site then starts it at 0 whatever was set.
        if (!"playing".equals(state.name)) return;
        resumeChecked = key;
        History.Entry entry = history.find(state.id);
        // The same length means it is the same episode and not something shown before it.
        if (entry == null || entry.isFinished() || state.positionMs > MIN_POSITION_MS
                || entry.positionMs - state.positionMs < NEAR_MS || Math.abs(entry.durationMs - state.durationMs) > 2000) return;
        bridge.send("seek:" + entry.positionMs / 1000f);
        placeMs = entry.positionMs;
        if (isCovered()) return; // it is said there
        Toast.makeText(this, getString(R.string.resume_at,
                DateUtils.formatElapsedTime(entry.positionMs / 1000)), Toast.LENGTH_LONG).show();
    }

    // ---- Straight from the app's own lists -----------------------------------------------

    /** The list's picture and texts stay until the video runs. */
    private void coverSite() {
        Intent intent = getIntent();
        direct = true;
        chosen = new History.Entry();
        chosen.id = intent.getStringExtra(EXTRA_DIRECT);
        chosen.page = intent.getStringExtra(EXTRA_URL).replaceAll("#.*", "");
        chosen.show = intent.getStringExtra(EXTRA_SHOW);
        chosen.title = intent.getStringExtra(EXTRA_TITLE);
        chosen.image = intent.getStringExtra(EXTRA_IMAGE);
        allEpisodes.setVisibility(View.VISIBLE);
        createCurtain();
        File picture = new File(intent.getStringExtra(EXTRA_PICTURE));
        History.Entry before = history.find(chosen.id);
        placeMs = before == null ? -1 : before.isFinished() ? 0 : before.positionMs;
        if (placeMs > 0) {
            announcement.select(before, picture);
        } else {
            announcement.select(chosen.id, chosen.show, chosen.title, getString(R.string.stream_loading), 0, -1, chosen.image, picture);
        }
        root.postDelayed(giveUp, START_WITHIN_MS);
    }

    /** The site goes on by itself, so it may be another show by now. */
    private void openEpisodes() {
        History.Entry shown = episode != null ? episode : chosen;
        ShowActivity.open(this, Shows.pageOf(shown.page), shown.show, shown.image);
        finish();
    }

    /** Shows the video once it runs in full screen where it was left, or an ad, perhaps with a button to skip it. */
    private void uncover(PlayerBridge.State state) {
        if (!isCovered() || fullscreenView == null || !state.isRunning()) return;
        boolean there = "playing".equals(state.name) && isEpisode(state) && state.positionMs >= placeMs - NEAR_MS;
        if (!there && !adMode) return;
        if (there) new Availability(this).remember(chosen.page, Availability.State.PLAYS);
        root.removeCallbacks(giveUp);
        openCurtain();
    }

    /** From here on everything is as if the page had been opened: if the video does not start, the site may say why. */
    private void showSite(String why) {
        if (!direct || isFinishing()) return;
        boolean started = !isCovered();
        History.Entry video = episode != null ? episode : chosen;
        uncoverSite(why);
        if (!bare) return;
        alone = false;
        open(video, -1);
        if (!started) wantFullscreen("");
    }

    private void uncoverSite(String why) {
        if (!direct || isFinishing()) return;
        direct = false;
        report.add("the site is shown: " + why);
        root.removeCallbacks(giveUp);
        allEpisodes.setVisibility(View.GONE);
        leaveFullscreen();
        openCurtain();
        explainKeys();
    }

    /** The player did not come. With the site's page around it, it may; if not, the page says why. */
    private void onNoPlayer(String why) {
        if (!bare || isFinishing()) return;
        report.add("no player: " + why);
        if (stream == null) { showSite(why); return; }
        if (program == null) return;
        alone = false;
        playProgram(program);
    }

    private boolean isCovered() { return curtain != null && curtain.getVisibility() == View.VISIBLE; }

    private void createCurtain() {
        curtain = new FrameLayout(this);
        curtain.setBackgroundColor(Hero.BACKGROUND);
        announcement = new Hero(this);
        curtain.addView(announcement);
        loading = new ProgressBar(this);
        loading.setIndeterminateTintList(ColorStateList.valueOf(Hero.ACCENT));
        float dp = getResources().getDisplayMetrics().density;
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams((int) (32 * dp), (int) (32 * dp));
        place.leftMargin = (int) (48 * dp);
        place.topMargin = (int) (256 * dp);
        curtain.addView(loading, place);
        root.addView(curtain, new FrameLayout.LayoutParams(-1, -1));
    }

    // ---- The channel's programme ---------------------------------------------------------

    private void createStream() {
        createCurtain();
        stream = new Stream(this, new Stream.Listener() {
            @Override public void onTrying(Schedule.Item item) { announce(item, item.episode, null); }
            @Override public void onProgram(Stream.Program found) { playProgram(found); }
            @Override public void onNothing(String reason) { showNothing(reason); }
        });
        announcement.message(getString(R.string.stream_loading));
    }

    private void announce(Schedule.Item item, String name, Schedule.Item missed) {
        String line = missed == null ? getString(R.string.stream_loading) : getString(R.string.stream_missed, missed.show);
        announcement.select(item.id, item.show, name, line, 0, -1, item.image,
                Pictures.in(new File(getCacheDir(), "schedule"), item.image));
    }

    private void playProgram(Stream.Program found) {
        report.add("PROGRAM " + found.item.show + " " + found.name + ", part " + (found.part + 1) + " of " + found.parts
                + ", " + found.video + " " + found.address + (found.missed == null ? "" : ", instead of " + found.missed.show));
        program = found;
        placed = false;
        announce(found.item, found.name, found.missed);
        title.setText(found.name.isEmpty() ? found.item.show
                : found.item.show + " – " + Language.episode(this, found.name));
        History.Entry video = new History.Entry();
        video.id = found.video;
        video.page = found.address;
        open(video, found.lengthMs > 0 || found.leftAtMs >= 0 ? found.startAt(found.lengthMs) : -1, found.over());
        wantFullscreen("");
        root.removeCallbacks(giveUp);
        if (resumed) root.postDelayed(giveUp, START_WITHIN_MS);
    }

    /** Between two programmes, and while the first one is loading. */
    private void closeCurtain() {
        program = null;
        placed = nothingFound = false;
        root.removeCallbacks(giveUp);
        bridge.send("pause");
        leaveFullscreen();
        controls.hideImmediately();
        loading.setVisibility(View.VISIBLE);
        curtain.animate().cancel();
        opening = false;
        curtain.setAlpha(1);
        curtain.setVisibility(View.VISIBLE);
    }

    private void openCurtain() {
        if (!isCovered() || opening) return;
        opening = true;
        curtain.animate().alpha(0).setDuration(300).withEndAction(() -> {
            curtain.setVisibility(View.GONE);
            announcement.clear(); // the video needs the memory
        });
        if (nativeControls()) showControls(); // says what is on
        report.add("the cover is gone");
    }

    private void nextProgram() {
        closeCurtain();
        stream.next();
    }

    private void skipProgram(String why) {
        report.add("program skipped: " + why);
        closeCurtain();
        if (++failures >= MAX_FAILURES) showNothing(why); else stream.next();
    }

    private void showNothing(String reason) {
        report.add("no program: " + reason);
        closeCurtain();
        failures = 0;
        nothingFound = true;
        loading.setVisibility(View.GONE);
        announcement.select("", getString(R.string.stream_nothing), getString(R.string.stream_again), "", 0, -1, "", new File(""));
    }

    private void onVideoBlocked(String id) {
        report.add("video " + id + " is not shown here");
        if (isFinishing()) return;
        boolean first = isCovered() && chosen != null && chosen.id.equals(id);
        if (first) new Availability(this).remember(chosen.page, Availability.State.BLOCKED); // the list marks it from now on
        if (first || direct && bare) { // without the site's page nothing would say why
            Toast.makeText(this, R.string.blocked_here, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        showSite("it says why");
        if (stream == null || program == null || !id.equals(program.video)) return;
        closeCurtain();
        stream.blocked();
    }

    /** Brings the programme's video to its place, shows it, and goes on to the next one at the end. */
    private void followProgram(PlayerBridge.State state) {
        // An ad can come from a frame without a number.
        if (program == null || !state.id.isEmpty() && !state.id.equals(program.video)) {
            // The site goes on by itself. Its next episode is not what comes next in the schedule.
            if (program != null && placed) nextProgram();
            else if (state.isRunning()) bridge.send("pause");
            return;
        }
        if (!isEpisode(state)) {
            if (!adMode || fullscreenView == null || !state.isRunning()) return;
            openCurtain(); // an ad, perhaps with a button to skip it
            root.removeCallbacks(giveUp);
            root.postDelayed(giveUp, START_WITHIN_MS);
            return;
        }
        if (state.id.isEmpty()) return;
        if (!placed) {
            if (!"playing".equals(state.name)) return; // too early, the site would start it at 0 again
            placed = true;
            placeMs = program.startAt(state.durationMs);
            if (Math.abs(state.positionMs - placeMs) > NEAR_MS) bridge.send("seek:" + placeMs / 1000f);
        }
        if ("ended".equals(state.name)) {
            stream.watched(state.durationMs, state.durationMs);
            nextProgram();
        } else if ("playing".equals(state.name) && fullscreenView != null && state.positionMs >= placeMs - NEAR_MS) {
            failures = 0;
            placeMs = 0; // from here on it is up to the person
            root.removeCallbacks(giveUp);
            openCurtain();
            if (SystemClock.elapsedRealtime() - lastSave < SAVE_EVERY_MS) return;
            lastSave = SystemClock.elapsedRealtime();
            stream.watched(state.positionMs, state.durationMs);
        }
    }

    /** The channel keys change the programme. */
    private boolean channelKey(KeyEvent e) {
        int code = e.getKeyCode();
        boolean first = e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0;
        boolean next = code == KeyEvent.KEYCODE_CHANNEL_UP || code == KeyEvent.KEYCODE_PAGE_UP || code == KeyEvent.KEYCODE_MEDIA_NEXT;
        boolean previous = code == KeyEvent.KEYCODE_CHANNEL_DOWN || code == KeyEvent.KEYCODE_PAGE_DOWN
                || code == KeyEvent.KEYCODE_MEDIA_PREVIOUS;
        if (next || previous) {
            if (!first) return true;
            closeCurtain();
            if (next) stream.next(); else stream.previous();
            return true;
        }
        return false;
    }

    /** While the site is covered, there is nothing to press except Back. */
    private boolean curtainKey(KeyEvent e) {
        int code = e.getKeyCode();
        boolean first = e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0;
        boolean ok = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER;
        if (code == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled()) finish();
            return true;
        }
        if (ok && first && nothingFound) rejoin();
        return ok || code >= KeyEvent.KEYCODE_DPAD_UP && code <= KeyEvent.KEYCODE_DPAD_RIGHT;
    }

    private void rejoin() {
        closeCurtain();
        announcement.message(getString(R.string.stream_loading));
        stream.join(null);
    }

    private void saveHistory() {
        if (!isEpisode(lastState) || lastState.positionMs < MIN_POSITION_MS) return;
        if (episode == null || lastState.muted) return; // not a known video, or only a silent preview
        if (!seenLarge) return; // it runs by itself on the show's page
        lastSave = SystemClock.elapsedRealtime();
        episode.positionMs = lastState.positionMs;
        episode.durationMs = lastState.durationMs;
        history.save(episode);
    }

    /** Only if the site has no picture: uses a frame of the video. Many TVs give only black here. */
    private void takeThumbnail(long now) {
        if (Build.VERSION.SDK_INT < 26 || !nativeControls() || controls.isVisible() || isCovered()) return;
        if (episode == null || lastState.positionMs < MIN_POSITION_MS) return;
        lastThumbnail = now;
        String id = episode.id;
        if (history.thumbnail(id).exists()) return;
        Bitmap bitmap = Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888);
        PixelCopy.request(getWindow(), bitmap, result -> {
            if (result == PixelCopy.SUCCESS && !isBlack(bitmap)) history.saveThumbnail(id, bitmap);
        }, new Handler(Looper.getMainLooper()));
    }

    private static boolean isBlack(Bitmap bitmap) {
        for (int x = 20; x < bitmap.getWidth(); x += 40) {
            for (int y = 15; y < bitmap.getHeight(); y += 30) {
                int c = bitmap.getPixel(x, y);
                if (Color.red(c) + Color.green(c) + Color.blue(c) > 60) return false;
            }
        }
        return true;
    }

    // ---- Fullscreen video ----------------------------------------------------------------

    /** During ads the site's own buttons stay visible, so that they can be skipped. */
    private void updateAdMode() {
        boolean ad = skipOffered || lastState != null && !lastState.live
                && lastState.durationMs > 0 && lastState.durationMs < MIN_DURATION_MS;
        if (ad != adMode) {
            adMode = ad;
            report.add(ad ? "AD begins" : "AD over");
            if (fullscreenView != null && !siteUi) applyControls();
        }
        skipHint.setVisibility(fullscreenView != null && skipOffered ? View.VISIBLE : View.GONE);
    }

    private void applyControls() {
        boolean site = siteUi || adMode || !bridge.hasVideo();
        bridge.send(site ? "siteui:on" : "siteui:off");
        letPageHaveFocus(site);
        releaseArrows();
        root.hideCursor();
        if (site) controls.hideImmediately(); else controls.show();
    }

    /** With the native controls the page must not take the keys: it would react to them itself. */
    private void letPageHaveFocus(boolean allowed) {
        if (fullscreenView == null) return;
        if (fullscreenView instanceof ViewGroup) {
            ((ViewGroup) fullscreenView).setDescendantFocusability(
                    allowed ? ViewGroup.FOCUS_AFTER_DESCENDANTS : ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        }
        fullscreenView.setFocusable(allowed);
        if (!allowed && isInside(root.findFocus(), fullscreenView)) root.findFocus().clearFocus();
    }

    /** Switches between the native controls and the site's own player with the pointer. */
    private void setSiteUi(boolean on) {
        siteUi = on;
        applyControls();
        if (on) root.showCursor();
    }

    private void leaveFullscreen() {
        if (fullscreenView == null) return;
        View view = fullscreenView;
        WebChromeClient.CustomViewCallback callback = fullscreenCallback;
        fullscreenView = null;
        fullscreenCallback = null;
        siteUi = false;
        saveHistory();
        controls.hideImmediately();
        skipHint.setVisibility(View.GONE);
        root.removeView(view);
        web.setVisibility(View.VISIBLE);
        web.requestFocus();
        root.setTarget(web);
        releaseArrows();
        callback.onCustomViewHidden();
    }

    private final class Chrome extends WebChromeClient {
        @Override public void onShowCustomView(View view, CustomViewCallback callback) {
            if (fullscreenView != null) { callback.onCustomViewHidden(); return; }
            report.add("full screen");
            fullscreenView = view;
            fullscreenCallback = callback;
            siteUi = fullscreenWanted = false;
            view.setBackgroundColor(Color.BLACK);
            root.addView(view, 1, new FrameLayout.LayoutParams(-1, -1));
            web.setVisibility(View.INVISIBLE);
            root.setTarget(view);
            releaseArrows();
            root.hideCursor();
            applyControls();
            updateAdMode();
            if (lastState == null) return;
            if (stream != null) followProgram(lastState); else if (direct) uncover(lastState); // not only with the next message
        }

        /**
         * Links that want a new window. On this site that is mostly advertising, so only pages of
         * the site itself are opened, in the same window.
         */
        @Override public boolean onCreateWindow(WebView view, boolean dialog, boolean userGesture, Message result) {
            WebView probe = new WebView(WatchActivity.this);
            probe.setWebViewClient(new WebViewClient() {
                @Override public boolean shouldOverrideUrlLoading(WebView popup, WebResourceRequest request) {
                    Uri uri = request.getUrl();
                    boolean own = sameSite(uri);
                    report.add("new window " + (own ? "opened " : "ignored ") + uri.getHost() + uri.getPath());
                    if (own) web.loadUrl(uri.toString());
                    popup.post(popup::destroy);
                    return true;
                }
            });
            ((WebView.WebViewTransport) result.obj).setWebView(probe);
            result.sendToTarget();
            return true;
        }

        @Override public void onHideCustomView() {
            leaveFullscreen();
            if (stream != null ? program != null : isCovered()) wantFullscreen("");
            else showSite("it has closed the full screen");
        }

        @Override public void onPermissionRequest(PermissionRequest request) {
            // Only DRM playback; never camera or microphone.
            for (String resource : request.getResources()) {
                if (PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID.equals(resource)) {
                    request.grant(new String[] { resource });
                    return;
                }
            }
            request.deny();
        }
    }

    // ---- Page loading --------------------------------------------------------------------

    private static boolean sameSite(Uri uri) {
        String host = uri.getHost(), own = Uri.parse(BuildConfig.START_URL).getHost();
        return host != null && (host.equals(own) || host.endsWith("." + own));
    }

    private void forgetVideo() {
        saveHistory();
        skipOffered = adMode = jumpUnavailable = false;
        lastState = null;
        episode = null;
        seenLarge = false;
        lookedUp = resumeChecked = null;
        pressPending = false;
        running = false;
        lastThumbnail = 0;
        bridge.reset();
        player.reset();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private final class Pages extends WebViewClient {
        @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            if (AdBlocker.isAd(request.getUrl())) return true;
            String scheme = request.getUrl().getScheme();
            // Ignore links that want to open other apps (tg:, intent:, market:, mailto:).
            return !("http".equals(scheme) || "https".equals(scheme) || "file".equals(scheme));
        }

        @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            Uri uri = request.getUrl();
            if (request.isForMainFrame() && PlayerPage.isMeant(uri)) return PlayerPage.answer(WatchActivity.this);
            boolean blocked = !request.isForMainFrame() && (AdBlocker.isAd(uri) || AdBlocker.isTracker(uri));
            report.request(uri, blocked);
            return blocked ? AdBlocker.nothing() : pictures.answer(uri);
        }

        @Override public void onPageStarted(WebView view, String url, Bitmap icon) {
            Uri uri = Uri.parse(url);
            report.add("PAGE " + uri.getHost() + uri.getPath());
            forgetVideo();
        }

        @Override public void onPageFinished(WebView view, String url) {
            if (jumping()) jump("on", true);
        }

        @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            String reason = String.valueOf(error.getDescription());
            if (request.isForMainFrame()) showError(view, request.getUrl().toString(), reason);
            else if (bare && PlayerPage.isPlayer(request.getUrl())) onNoPlayer(reason); // then the site's page says it
        }

        @Override public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse answer) {
            if (PlayerPage.isPlayer(request.getUrl())) onNoPlayer("answer " + answer.getStatusCode());
        }

        /** Android reports a bad certificate only here. Without a message the screen would stay black. */
        @Override public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
            handler.cancel();
            Uri uri = Uri.parse(error.getUrl());
            report.add("bad certificate " + uri.getHost() + ", error " + error.getPrimaryError());
            // It does not say whether this is the page itself; ads and pictures come from other addresses.
            if (Uri.parse(BuildConfig.START_URL).getHost().equals(uri.getHost())) {
                showError(view, error.getUrl(), "SSL " + error.getPrimaryError());
            } else if (PlayerPage.isPlayer(uri)) onNoPlayer("SSL " + error.getPrimaryError());
        }

        private void showError(WebView view, String url, String reason) {
            uncoverSite("no connection");
            view.loadUrl("file:///android_asset/offline.html?url=" + Uri.encode(url) + "&err=" + Uri.encode(reason)
                    + "&lang=" + Language.current(WatchActivity.this));
        }

        @Override public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            // The TV ran out of memory: open the page again instead of closing the app.
            String url = view.getUrl();
            History.Entry video = episode != null ? episode : chosen;
            pictures.cancel();
            leaveFullscreen();
            forgetVideo();
            root.removeView(view);
            view.destroy();
            createWebView();
            report.add("out of memory");
            if (stream != null) {
                skipProgram("out of memory");
            } else if (direct && bare) {
                if (++failures >= MAX_FAILURES) { finish(); return true; }
                History.Entry saved = history.find(video.id);
                open(video, saved == null ? -1 : saved.positionMs);
                wantFullscreen("");
            } else {
                uncoverSite("out of memory");
                web.loadUrl(url != null ? url : BuildConfig.START_URL);
            }
            return true;
        }
    }

    // ---- Lifecycle -----------------------------------------------------------------------

    @Override protected void onPause() {
        resumed = false;
        releaseArrows();
        saveHistory();
        leftAt = SystemClock.elapsedRealtime();
        leftRunning = running;
        root.removeCallbacks(giveUp);
        bridge.send("pause");
        previews.stop();
        web.onPause();
        CookieManager.getInstance().flush();
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        web.onResume();
        if (leftAt == 0) return;
        if (direct && isCovered()) { // left while it was loading: whatever came since then was paused
            wantFullscreen("");
            bridge.send("play");
            root.postDelayed(giveUp, START_WITHIN_MS);
        }
        if (stream == null) return;
        if (!placed || SystemClock.elapsedRealtime() - leftAt > AWAY_MS) rejoin();
        else if (leftRunning) bridge.send("play");
    }

    @Override protected void onDestroy() {
        if (stream != null) stream.close();
        root.removeCallbacks(giveUp);
        leaveFullscreen();
        controls.setPlayer(null);
        root.removeView(web);
        web.destroy();
        pictures.cancel();
        super.onDestroy();
    }
}
