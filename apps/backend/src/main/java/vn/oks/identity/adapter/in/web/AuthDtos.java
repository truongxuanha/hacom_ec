package vn.oks.identity.adapter.in.web;

import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.UUID;

/** The JSON of the auth endpoints. Types of the application layer are never sent as they are. */
public final class AuthDtos {

    private AuthDtos() {}

    /**
     * The sign-in form. Whether the address is well-formed is the use case's to say, and it says the same as for a wrong
     * password.
     */
    public record LoginRequest(
            @NotBlank String email, @NotBlank String password) {

        /** The password stays out of any log that prints the request. */
        @Override
        public String toString() {
            return "LoginRequest[email=" + email + ", password=<hidden>]";
        }
    }

    /**
     * The form for a new password. Whether the new one is good enough is the use case's to say; it is also what says that
     * the current one is wrong.
     */
    public record ChangePasswordRequest(
            @NotBlank String currentPassword, @NotBlank String newPassword) {

        /** The passwords stay out of any log that prints the request. */
        @Override
        public String toString() {
            return "ChangePasswordRequest[currentPassword=<hidden>, newPassword=<hidden>]";
        }
    }

    /** The signed-in user as shown to themselves. */
    public record MeResponse(
            UUID id,
            String email,
            String displayName,
            List<String> roles,
            List<String> permissions,
            boolean passwordChangeRequired) {}

    /** The CSRF token for the header of the next write. The same value is in the {@code XSRF-TOKEN} cookie. */
    public record CsrfResponse(String headerName, String token) {}
}
