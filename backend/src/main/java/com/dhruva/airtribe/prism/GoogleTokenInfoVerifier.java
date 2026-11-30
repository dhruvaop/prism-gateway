package com.dhruva.airtribe.prism;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;

/**
 * Server-side Google ID-token verification using Google's own tokeninfo
 * endpoint. The browser sends only the short-lived credential; this service
 * asks Google to validate the signature and then checks audience, issuer,
 * expiry and verified-email claims. No OAuth client secret is required or held.
 */
@Component
public class GoogleTokenInfoVerifier implements GoogleIdentityVerifier {
    private static final Set<String> ISSUERS = Set.of("accounts.google.com", "https://accounts.google.com");

    private final String clientId;
    private final String tokenInfoUrl;
    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @Autowired
    public GoogleTokenInfoVerifier(@Value("${google.client-id:}") String clientId,
                                   @Value("${prism.google.token-info-url:https://oauth2.googleapis.com/tokeninfo}") String tokenInfoUrl) {
        this.clientId = clientId == null ? "" : clientId.trim();
        this.tokenInfoUrl = tokenInfoUrl == null || tokenInfoUrl.isBlank()
                ? "https://oauth2.googleapis.com/tokeninfo" : tokenInfoUrl.trim();
    }

    @Override
    public GoogleIdentity verify(String credential) {
        if (credential == null || credential.isBlank()) {
            throw new AuthService.AuthException(401, "Google sign-in was not completed.");
        }
        if (clientId.isBlank()) {
            throw new AuthService.AuthException(503, "Google sign-in is not configured on this gateway.");
        }
        Map<String, Object> claims;
        try {
            // The credential is never written to logs or returned to a client.
            String url = tokenInfoUrl + "?id_token=" + URLEncoder.encode(credential, StandardCharsets.UTF_8);
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(8))
                    .GET()
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new AuthService.AuthException(401, "Google could not verify this sign-in. Please try again.");
            }
            claims = json.readValue(response.body(), new TypeReference<>() {});
        } catch (AuthService.AuthException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new AuthService.AuthException(401, "Google could not verify this sign-in. Please try again.");
        }

        String audience = text(claims, "aud");
        String issuer = text(claims, "iss");
        String subject = text(claims, "sub");
        String email = text(claims, "email").toLowerCase(java.util.Locale.ROOT);
        String name = text(claims, "name");
        boolean emailVerified = Boolean.parseBoolean(text(claims, "email_verified"));
        long expiresAt;
        try { expiresAt = Long.parseLong(text(claims, "exp")); }
        catch (NumberFormatException ex) { throw new AuthService.AuthException(401, "Google could not verify this sign-in."); }

        if (!clientId.equals(audience)) throw new AuthService.AuthException(401, "This sign-in was issued for another application.");
        if (!ISSUERS.contains(issuer)) throw new AuthService.AuthException(401, "This sign-in was not issued by Google.");
        if (expiresAt <= Instant.now().getEpochSecond()) throw new AuthService.AuthException(401, "This Google sign-in has expired.");
        if (subject.isBlank() || !email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) {
            throw new AuthService.AuthException(401, "Google did not return a usable identity.");
        }
        if (!emailVerified) throw new AuthService.AuthException(403, "Verify your Google email address before signing in.");
        return new GoogleIdentity(subject, email, name.isBlank() ? email.substring(0, email.indexOf('@')) : name, true);
    }

    private static String text(Map<String, Object> claims, String key) {
        Object value = claims == null ? null : claims.get(key);
        return value == null ? "" : String.valueOf(value).trim();
    }
}
