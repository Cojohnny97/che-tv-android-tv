package android.webkit;

/** What Android says without a connection. Its class can only be extended from this package. */
public final class NoConnection extends WebResourceError {
    @Override public int getErrorCode() { return -2; }
    @Override public CharSequence getDescription() { return "net::ERR_INTERNET_DISCONNECTED"; }
}
