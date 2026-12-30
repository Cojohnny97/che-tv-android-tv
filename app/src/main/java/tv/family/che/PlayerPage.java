package tv.family.che;

import android.content.Context;
import android.net.Uri;
import android.webkit.WebResourceResponse;

import java.io.IOException;
import java.util.Collections;
import java.util.Locale;

/**
 * A page that has nothing but the site's player. The site's own pages ask for more than a hundred other files,
 * most of them before the player. The app answers this one itself (assets/player.html), but at an address of
 * the site: there the player finds what it has remembered, and it does not play on pages of others.
 */
final class PlayerPage {
    private static final String PATH = "/che-tv-player";
    /**
     * The site's videos come in pieces of so many seconds, and only a piece's first picture stands for itself. For
     * a place further on the TV has to work through everything before it, which takes an old one some seconds.
     */
    private static final long PIECE_S = 6;

    private PlayerPage() { }

    /**
     * For a video, the page the site has for it, and the place to begin at; -1 leaves that to the player.
     * It begins with the piece that place is in, so up to six seconds before.
     * Instead of the place it can be the part of the video that is over, from 0 to 1.
     */
    static String address(String video, String page, long positionMs, float over) {
        Uri.Builder address = Uri.parse(BuildConfig.START_URL).buildUpon().path(PATH)
                .appendQueryParameter("video", video).appendQueryParameter("page", page);
        if (positionMs >= 0) address.appendQueryParameter("at", String.valueOf(positionMs / 1000 / PIECE_S * PIECE_S));
        else if (over > 0 && over < 1) address.appendQueryParameter("over", String.format(Locale.ROOT, "%.4f", over));
        return address.build().toString();
    }

    static boolean isMeant(Uri uri) {
        return PATH.equals(uri.getPath()) && String.valueOf(uri.getHost()).equals(Uri.parse(BuildConfig.START_URL).getHost());
    }

    /** The player itself, on whichever page. */
    static boolean isPlayer(Uri uri) { return String.valueOf(uri.getPath()).startsWith("/player/"); }

    static WebResourceResponse answer(Context context) {
        try {
            return new WebResourceResponse("text/html", "utf-8", 200, "OK",
                    Collections.singletonMap("Cache-Control", "no-store"), context.getAssets().open("player.html"));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
