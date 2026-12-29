package tv.family.che;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.res.XmlResourceParser;
import android.net.http.SslError;
import android.webkit.SslErrorHandler;
import android.webkit.WebView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;

/** Older TVs do not know the root of the site's certificate; the page stayed black without a message. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w960dp-h540dp-land-television")
public class CertificateTest {
    private final Context app = RuntimeEnvironment.getApplication();

    private static X509Certificate read(InputStream in) throws Exception {
        try (InputStream file = in) {
            return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(file);
        }
    }

    /** The certificate that signed the one of chetv.ru, as the site sends it. */
    private static X509Certificate issuer() throws Exception {
        return read(Files.newInputStream(Paths.get("src/test/resources/chetv-issuer.pem")));
    }

    @Test public void theAppBringsTheRootOfTheSite() throws Exception {
        int config = ApplicationInfo.class.getField("networkSecurityConfigRes").getInt(app.getApplicationInfo());
        assertNotEquals("named in the manifest", 0, config);
        boolean system = false;
        List<X509Certificate> own = new ArrayList<>();
        try (XmlResourceParser xml = app.getResources().getXml(config)) {
            for (int event; (event = xml.next()) != XmlResourceParser.END_DOCUMENT; ) {
                if (event != XmlResourceParser.START_TAG || !"certificates".equals(xml.getName())) continue;
                int file = xml.getAttributeResourceValue(null, "src", 0);
                if (file != 0) own.add(read(app.getResources().openRawResource(file)));
                else system |= "system".equals(xml.getAttributeValue(null, "src"));
            }
        }
        assertTrue("the TV's own roots stay valid, for the player and the updates", system);
        assertEquals(1, own.size());
        own.get(0).checkValidity();
        issuer().verify(own.get(0).getPublicKey()); // throws if another root signed it
    }

    private static WebView badCertificate(String url) throws Exception {
        WatchActivity a = Robolectric.buildActivity(WatchActivity.class, new Intent()).setup().get();
        WebView web = (WebView) WatchTest.f(WatchActivity.class, "web").get(a);
        SslErrorHandler handler = Shadow.newInstanceOf(SslErrorHandler.class);
        web.getWebViewClient().onReceivedSslError(web, handler, new SslError(SslError.SSL_UNTRUSTED, issuer(), url));
        assertTrue("never accepted", Shadows.shadowOf(handler).wasCancelCalled());
        assertFalse(Shadows.shadowOf(handler).wasProceedCalled());
        return web;
    }

    @Test public void aMessageInsteadOfABlackPage() throws Exception {
        String shown = Shadows.shadowOf(badCertificate("https://chetv.ru/show")).getLastLoadedUrl();
        assertTrue(shown, shown.startsWith("file:///android_asset/offline.html?url=https%3A%2F%2Fchetv.ru%2Fshow&err=SSL"));
    }

    @Test public void adsWithABadCertificateDoNotReplaceThePage() throws Exception {
        String shown = Shadows.shadowOf(badCertificate("https://ads.example/x.js")).getLastLoadedUrl();
        assertEquals(BuildConfig.START_URL, shown);
    }
}
