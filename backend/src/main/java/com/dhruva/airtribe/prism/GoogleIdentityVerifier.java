package com.dhruva.airtribe.prism;

/**
 * Verifies a Google-issued ID token and returns only the identity claims the
 * application needs. Implementations must validate signature, issuer,
 * audience, expiry and email verification before returning a value.
 *
 * <p>SRP/DIP: authentication transports depend on this narrow contract rather
 * than on a concrete Google client or on the token contents themselves.</p>
 */
public interface GoogleIdentityVerifier {
    GoogleIdentity verify(String credential);

    record GoogleIdentity(String subject, String email, String name, boolean emailVerified) {}
}
