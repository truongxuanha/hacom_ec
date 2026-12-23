package vn.oks.platform.web.http;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import vn.oks.shared.error.DomainException;
import vn.oks.shared.error.PlatformErrorCode;

/**
 * The resource version a client has seen, taken from the {@code If-Match} header. A controller method that declares a
 * parameter of this type refuses requests without it: {@code 428} when the header is missing, {@code 412} when it is not
 * one of our entity tags. Whether the version is still current is for the use case to check, and a stale one is
 * {@code 412} too ({@link PlatformErrorCode#PRECONDITION_FAILED}).
 *
 * @param version the version named by the entity tag
 */
public record IfMatch(long version) {

    /** A strong entity tag holding a version; a weak one ({@code W/"3"}) never satisfies If-Match (RFC 9110). */
    private static final Pattern VERSION_TAG = Pattern.compile("^\"(\\d+)\"$");

    /** @param header the value of the {@code If-Match} header, or {@code null} when there is none */
    static IfMatch parse(@Nullable String header) {
        // "*" matches whatever is stored, which would switch the optimistic lock off.
        if (header == null || header.equals("*")) {
            throw new DomainException(
                    PlatformErrorCode.PRECONDITION_REQUIRED, "Send the ETag of the resource in the If-Match header.");
        }
        Matcher tag = VERSION_TAG.matcher(header);
        if (tag.matches()) {
            try {
                return new IfMatch(Long.parseLong(tag.group(1)));
            } catch (NumberFormatException e) {
                // More digits than a long holds: not a version we issued, so refused like any other value.
            }
        }
        throw new DomainException(
                PlatformErrorCode.PRECONDITION_FAILED,
                "If-Match does not match an ETag of this resource. Send the strong ETag exactly as received.");
    }
}
