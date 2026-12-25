package tv.family.che;

import android.net.Uri;
import android.webkit.WebResourceResponse;

import java.io.ByteArrayInputStream;

/** Leaves out banners and pop-overs from well-known ad networks. */
final class AdBlocker {
    private static final String[] HOSTS = {
            "an.yandex.ru", "adfox.ru", "adfox.yandex.ru", "yandexadexchange.net", "adriver.ru",
            "betweendigital.com", "betweendigital.ru", "buzzoola.com", "relap.io", "mgid.com",
            "smi2.ru", "smi2.net", "24smi.net", "24smi.org", "lentainform.com", "infox.sg",
            "adhigh.net", "ad.mail.ru", "target.my.com", "otm-r.com", "hybrid.ai", "rtbsape.com",
            "digitalcaramel.com", "utraff.com", "gnezdo.ru", "gnezdo2.ru", "admixer.net", "soloway.ru",
            "adsniper.ru", "bidvol.com", "doubleclick.net", "googlesyndication.com",
            "googleadservices.com", "criteo.com", "criteo.net", "adnxs.com", "rubiconproject.com",
            "pubmatic.com", "taboola.com", "outbrain.com",
    };
    private static final String[] TRACKERS = {
            "mc.yandex.ru", "mc.yandex.com", "top-fwz1.mail.ru", "tns-counter.ru", "digitaltarget.ru",
            "google-analytics.com", "googletagmanager.com",
    };
    private static final String[] PATHS = { "yandex.ru/ads/", "yastatic.net/pcode/", "yastatic.net/partner-code" };

    static boolean isAd(Uri uri) {
        String host = uri.getHost();
        if (host == null) return false;
        String address = (host + uri.getPath()).toLowerCase();
        // The player asks for its video ads itself and can hang without an answer.
        if (address.contains("vast") || address.contains("vmap") || address.contains("getcode")
                || address.contains("video")) return false;
        for (String ad : HOSTS) if (host.equals(ad) || host.endsWith("." + ad)) return true;
        for (String ad : PATHS) if (address.contains(ad)) return true;
        return false;
    }

    /** Services that only count visitors. Without them a video starts about two seconds earlier. */
    static boolean isTracker(Uri uri) {
        String host = String.valueOf(uri.getHost());
        for (String tracker : TRACKERS) if (host.equals(tracker) || host.endsWith("." + tracker)) return true;
        return false;
    }

    static boolean isPicture(Uri uri) {
        String host = String.valueOf(uri.getHost()), path = String.valueOf(uri.getPath());
        return (host.equals("chetv.ru") || host.endsWith(".chetv.ru")) && path.startsWith("/uploads/");
    }

    static WebResourceResponse nothing() {
        return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
    }
}
