package com.dhruva.airtribe.prism;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.DependsOn;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
@DependsOn("prismService")
public class AuthService {
    private static final Logger LOGGER = LoggerFactory.getLogger(AuthService.class);
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private final JdbcTemplate db;
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder(12);
    private final JwtTokenService tokens;
    private final String adminEmail;
    private final boolean singleAdmin;

    @Autowired
    public AuthService(JdbcTemplate db,
                       JwtTokenService tokens,
                       @Value("${prism.auth.admin-email:dhruvabhattacharya130102@gmail.com}") String adminEmail,
                       @Value("${prism.auth.single-admin:true}") boolean singleAdmin) {
        this.db = db;
        this.tokens = tokens;
        this.adminEmail = adminEmail == null ? "" : adminEmail.trim().toLowerCase(Locale.ROOT);
        this.singleAdmin = singleAdmin;
    }

    /** Legacy constructor used by isolated unit tests that do not enforce a sole admin. */
    public AuthService(JdbcTemplate db, JwtTokenService tokens) { this(db, tokens, "", false); }

    /**
     * The sole-admin rule is enforced in the database too: a deployment can
     * never leave an older test administrator with live ADMIN privileges.
     * Emails are never logged here.
     */
    @PostConstruct
    public void enforceSoleAdministrator() {
        if (!singleAdmin || adminEmail.isBlank()) return;
        for (String sql : List.of(
                "ALTER TABLE auth_users ADD COLUMN IF NOT EXISTS google_sub TEXT",
                "ALTER TABLE auth_users ADD COLUMN google_sub TEXT")) {
            try { db.execute(sql); break; } catch (Exception ignored) { }
        }
        try {
            db.update("UPDATE auth_users SET role='USER' WHERE role='ADMIN' AND lower(email)<>?", adminEmail);
        } catch (Exception ex) {
            LOGGER.warn("sole_admin_enforcement_deferred reason={}", ex.getClass().getSimpleName());
        }
    }

    public AuthResponse signUp(String name, String email, String password) {
        return signUp(name,email,null,password);
    }

    public AuthResponse signUp(String name, String email, String username, String password) {
        String cleanName = name == null ? "" : name.trim();
        String cleanEmail = email == null ? "" : email.trim().toLowerCase(java.util.Locale.ROOT);
        if (singleAdmin && !adminEmail.equals(cleanEmail)) {
            throw new AuthException(403, "This control plane has a single administrator account.");
        }
        if (cleanName.length() < 2 || cleanName.length() > 100) throw new AuthException(400, "Enter a name between 2 and 100 characters.");
        if (!EMAIL.matcher(cleanEmail).matches() || cleanEmail.length() > 254) throw new AuthException(400, "Enter a valid email address.");
        String cleanUsername = username == null || username.isBlank() ? cleanEmail.substring(0,cleanEmail.indexOf('@')) : username.trim().toLowerCase(java.util.Locale.ROOT);
        if (!cleanUsername.matches("[a-z0-9._-]{3,32}")) throw new AuthException(400, "Username must be 3–32 characters using letters, numbers, dot, underscore, or hyphen.");
        if (password == null || password.length() < 8 || password.length() > 72) throw new AuthException(400, "Password must be between 8 and 72 characters.");
        if (singleAdmin && hasAdmins()) throw new AuthException(409, "The administrator account already exists. Sign in with Google instead.");
        AuthUser user = new AuthUser(UUID.randomUUID().toString(), cleanName, cleanEmail, "ADMIN");
        try {
            db.update("INSERT INTO auth_users(id,name,email,username,password_hash,role,created_at) VALUES(?,?,?,?,?,?,?)",
                    user.id(), user.name(), user.email(), cleanUsername, passwords.encode(password), user.role(), Instant.now().toString());
        } catch (DuplicateKeyException e) {
            throw new AuthException(409, "An account with this email or username already exists.");
        }
        LOGGER.info("auth_signup userId={} role=ADMIN", user.id());
        return response(user);
    }

    /**
     * Signs in (or first provisions) the one administrator from a Google ID
     * token that has already been verified against Google's servers.
     */
    public AuthResponse googleSignIn(GoogleIdentityVerifier.GoogleIdentity identity) {
        if (identity == null || identity.subject() == null || identity.subject().isBlank()) {
            throw new AuthException(401, "Google sign-in was not completed.");
        }
        if (!identity.emailVerified()) throw new AuthException(403, "Verify your Google email address before signing in.");
        String email = identity.email() == null ? "" : identity.email().trim().toLowerCase(Locale.ROOT);
        if (!EMAIL.matcher(email).matches()) throw new AuthException(401, "Google did not return a usable identity.");
        if (singleAdmin && !adminEmail.equals(email)) {
            throw new AuthException(403, "This Google account is not the administrator of this workspace.");
        }

        List<Map<String, Object>> matches = db.queryForList(
                "SELECT id,name,email,role FROM auth_users WHERE google_sub=? OR lower(email)=? "
                        + "ORDER BY CASE WHEN google_sub=? THEN 0 ELSE 1 END LIMIT 1",
                identity.subject(), email, identity.subject());
        if (!matches.isEmpty()) {
            Map<String, Object> row = matches.get(0);
            String existingEmail = String.valueOf(row.get("email")).toLowerCase(Locale.ROOT);
            if (singleAdmin && !adminEmail.equals(existingEmail)) {
                throw new AuthException(403, "This Google account is not the administrator of this workspace.");
            }
            String id = String.valueOf(row.get("id"));
            String name = cleanGoogleName(identity.name(), email);
            db.update("UPDATE auth_users SET google_sub=?,name=?,role='ADMIN' WHERE id=?", identity.subject(), name, id);
            LOGGER.info("auth_google_signin userId={} role=ADMIN linked=true", id);
            return response(new AuthUser(id, name, existingEmail, "ADMIN"));
        }
        if (singleAdmin && hasAdmins()) {
            throw new AuthException(409, "The administrator account already exists. Sign in with Google instead.");
        }

        String id = UUID.randomUUID().toString();
        String name = cleanGoogleName(identity.name(), email);
        String username = uniqueUsername(email);
        try {
            db.update("INSERT INTO auth_users(id,name,email,username,password_hash,role,google_sub,created_at) VALUES(?,?,?,?,?,?,?,?)",
                    id, name, email, username, passwords.encode(UUID.randomUUID().toString()), "ADMIN",
                    identity.subject(), Instant.now().toString());
        } catch (DuplicateKeyException ex) {
            throw new AuthException(409, "An account with this email or username already exists.");
        }
        LOGGER.info("auth_google_signin userId={} role=ADMIN linked=false", id);
        return response(new AuthUser(id, name, email, "ADMIN"));
    }

    private String cleanGoogleName(String name, String email) {
        String clean = name == null ? "" : name.trim();
        if (clean.length() < 2 || clean.length() > 100) clean = email.substring(0, email.indexOf('@'));
        return clean.isEmpty() ? "Admin" : clean;
    }

    private String uniqueUsername(String email) {
        String base = email.substring(0, email.indexOf('@')).replaceAll("[^a-z0-9._-]", "").replaceAll("^[._-]+|[._-]+$", "");
        if (base.length() < 3) base = "admin";
        if (base.length() > 27) base = base.substring(0, 27);
        String username = base;
        int suffix = 1;
        while (db.queryForObject("SELECT COUNT(*) FROM auth_users WHERE lower(username)=?", Integer.class, username) > 0) {
            String tail = String.valueOf(++suffix);
            username = (base.length() + tail.length() > 32 ? base.substring(0, 32 - tail.length()) : base) + tail;
        }
        return username;
    }

    public AuthResponse signIn(String emailOrUsername, String password) {
        String login = emailOrUsername == null ? "" : emailOrUsername.trim();
        if (login.isEmpty() || password == null || password.isEmpty()) {
            LOGGER.warn("auth_signin_rejected reason=missing_credentials");
            throw new AuthException(401, "Username/email or password is incorrect.");
        }
        // An email and a username are different namespaces. Pick exactly one
        // column so one input can never match two accounts.
        String lookup = login.contains("@") ? "lower(email)" : "lower(username)";
        var matches = db.query("SELECT id,name,email,password_hash,role FROM auth_users WHERE " + lookup + "=?",
                (rs, row) -> new UserPassword(new AuthUser(rs.getString("id"), rs.getString("name"), rs.getString("email"), rs.getString("role")), rs.getString("password_hash")),
                login.toLowerCase(java.util.Locale.ROOT));
        if (matches.size() != 1 || !passwords.matches(password, matches.get(0).passwordHash())) {
            LOGGER.warn("auth_signin_rejected reason=invalid_credentials");
            throw new AuthException(401, "Username/email or password is incorrect.");
        }
        LOGGER.info("auth_signin userId={}", matches.get(0).user().id());
        return response(matches.get(0).user());
    }

    public boolean isValidToken(String token) { return tokens.isValid(token); }
    public boolean isAdminToken(String token) { return tokens.isAdmin(token); }
    /** Public signup is only used to bootstrap the very first administrator. */
    public boolean hasAdmins() {
        Integer count = db.queryForObject("SELECT COUNT(*) FROM auth_users WHERE role='ADMIN'", Integer.class);
        return count != null && count > 0;
    }
    public String issueChatToken(long userId,String username,String name) { return issueChatToken(userId,username,name,null); }
    public String issueChatToken(long userId,String username,String name,String email) {
        String resolved=email==null||email.isBlank()?username+"@prism.local":email.trim().toLowerCase(java.util.Locale.ROOT);
        return tokens.issue(new AuthUser(Long.toString(userId),name,resolved,"CHAT_USER"));
    }
    public String tokenSubject(String token) { return tokens.subject(token); }
    public String tokenEmail(String token) { return tokens.email(token); }
    private AuthResponse response(AuthUser user) { return new AuthResponse(tokens.issue(user), user); }
    private record UserPassword(AuthUser user, String passwordHash) {}
    public record AuthResponse(String token, AuthUser user) {}
    public static class AuthException extends RuntimeException {
        private final int status;
        public AuthException(int status, String message) { super(message); this.status = status; }
        public int status() { return status; }
    }
}
