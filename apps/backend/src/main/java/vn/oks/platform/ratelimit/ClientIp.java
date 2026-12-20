package vn.oks.platform.ratelimit;

import jakarta.servlet.http.HttpServletRequest;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.nio.ByteBuffer;

/** The client a request is counted under. */
public final class ClientIp {

    private ClientIp() {}

    /**
     * The peer address for IPv4. For IPv6, its /64 network, written {@code 2001:db8:1:2:0:0:0:0/64}: one subscriber is
     * usually given a whole /64 and can change address inside it at will, which would otherwise bring a fresh bucket each
     * time. An IPv4-mapped IPv6 address counts as its IPv4 address. What is not an address literal is returned as it is.
     * <p>
     * No header is read here: behind a trusted proxy, Tomcat has already put the address the proxy saw in place of the
     * peer's ({@code server.forward-headers-strategy: native}), and from anyone else the headers are ignored.
     */
    public static String of(HttpServletRequest request) {
        return network(request.getRemoteAddr());
    }

    private static String network(String address) {
        // Only IPv6, IPv4-mapped included, is written with colons.
        if (address.indexOf(':') < 0) {
            return address;
        }
        // The zone ("%eth0") names an interface of this machine, not the client's network.
        int zone = address.indexOf('%');
        InetAddress parsed;
        try {
            // Reads a literal only: it never asks DNS.
            parsed = InetAddress.ofLiteral(zone < 0 ? address : address.substring(0, zone));
        } catch (IllegalArgumentException e) {
            return address;
        }
        // An IPv4-mapped literal is read as an IPv4 address.
        if (parsed instanceof Inet4Address) {
            return parsed.getHostAddress();
        }
        // The first four of the eight groups.
        ByteBuffer prefix = ByteBuffer.wrap(parsed.getAddress());
        return "%x:%x:%x:%x:0:0:0:0/64"
                .formatted(prefix.getShort(), prefix.getShort(), prefix.getShort(), prefix.getShort());
    }
}
