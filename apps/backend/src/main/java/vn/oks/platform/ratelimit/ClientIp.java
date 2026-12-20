package vn.oks.platform.ratelimit;

import jakarta.servlet.http.HttpServletRequest;

/** The address a request is counted under. */
public final class ClientIp {

    private ClientIp() {}

    /**
     * The peer address. No header is read here: behind a trusted proxy, Tomcat has already put the address the proxy saw
     * in its place ({@code server.forward-headers-strategy: native}), and from anyone else the headers are ignored.
     */
    public static String of(HttpServletRequest request) {
        return request.getRemoteAddr();
    }
}
