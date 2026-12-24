package vn.oks.media;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import vn.oks.platform.security.Secrets;

/**
 * Settings of the media module ({@code oks.media.*}), as they were given. They are checked where they are used and not by
 * constraints here: Spring Boot prints a property that breaks one, with its value.
 *
 * @param publicBaseUrl the address the stored pictures are served at; empty when there is none
 */
@ConfigurationProperties("oks.media")
public record MediaProperties(@DefaultValue("") String publicBaseUrl) {

    /** Without the address, which may hold a password when it is wrong. */
    @Override
    public String toString() {
        return "MediaProperties[publicBaseUrl=" + Secrets.masked(publicBaseUrl) + "]";
    }
}
