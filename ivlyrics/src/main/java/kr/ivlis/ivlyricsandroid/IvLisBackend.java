package kr.ivlis.ivlyricsandroid;

import java.io.IOException;
import java.net.URL;
import java.net.URLConnection;
import java.util.Locale;

/**
 * Keeps this module off ivLis Studio's own servers (lyrics.api.ivl.is, discord.ivl.is, ivlis.kr's
 * OpenDB and video lookups), as ivLis Studio asked. Every connection the module opens goes through
 * {@link #open(URL)}, which refuses those hosts with an IOException the callers already treat as a
 * failed request, so the other sources carry on.
 */
public final class IvLisBackend {
    private IvLisBackend() {}

    /** Whether the host is one of ivLis Studio's servers. */
    public static boolean blocked(String host) {
        if (host == null) return false;
        String h = host.trim().toLowerCase(Locale.ROOT);
        while (h.endsWith(".")) h = h.substring(0, h.length() - 1);
        return isOrUnder(h, "ivl.is") || isOrUnder(h, "ivlis.kr");
    }

    public static boolean blocked(URL url) {
        return url != null && blocked(url.getHost());
    }

    /** {@code url.openConnection()}, refusing ivLis Studio's servers. */
    public static URLConnection open(URL url) throws IOException {
        if (blocked(url)) throw new IOException("ivLis Studio servers are not used: " + url.getHost());
        return url.openConnection();
    }

    private static boolean isOrUnder(String host, String domain) {
        return host.equals(domain) || host.endsWith("." + domain);
    }
}
