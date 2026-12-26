package com.carbonwise.service;

import com.carbonwise.exception.UnauthorizedException;
import com.carbonwise.exception.UserAlreadyExistsException;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;
import java.util.Map;

/** Firebase Identity Toolkit verifies email/password on Google's servers.
 *  Only Google's successful response determines the Firebase UID. */
@Service
public class FirebaseIdentityService {
    private final RestTemplate client;
    private final String apiKey;
    private final boolean required;
    private final String projectId;
    private final String appId;

    public record Identity(String uid, String email, boolean verified) {}

    public FirebaseIdentityService(RestTemplateBuilder builder,
            @Value("${firebase.api-key:}") String apiKey,
            @Value("${firebase.required:false}") boolean required,
            @Value("${firebase.project-id:}") String projectId,
            @Value("${firebase.app-id:}") String appId) {
        this.client = builder.setConnectTimeout(Duration.ofSeconds(5))
            .setReadTimeout(Duration.ofSeconds(10)).build();
        this.apiKey = apiKey;
        this.required = required;
        this.projectId = projectId;
        this.appId = appId;
    }

    public boolean active() {
        if (required && apiKey.isBlank()) throw new IllegalStateException("Firebase authentication is not configured.");
        return !apiKey.isBlank();
    }

    public Map<String, String> webConfig() {
        if (!active() || projectId.isBlank() || appId.isBlank()) {
            throw new IllegalStateException("Google sign-in is not configured.");
        }
        // Firebase web app settings are public client identifiers, not service-account credentials.
        return Map.of("apiKey", apiKey, "projectId", projectId,
            "authDomain", projectId + ".firebaseapp.com", "appId", appId);
    }

    public Identity verifyGoogleToken(String token) {
        if (token == null || token.isBlank() || token.length() > 12000 || projectId.isBlank()) {
            throw new UnauthorizedException("Invalid Firebase ID token.");
        }
        // Identity Toolkit checks the token signature and account for this Firebase project.
        JsonNode account = post("lookup", Map.of("idToken", token), false).path("users").path(0);
        try {
            String[] parts = token.split("\\.");
            if (parts.length != 3) throw new IllegalArgumentException();
            JsonNode claims = new com.fasterxml.jackson.databind.ObjectMapper().readTree(
                java.util.Base64.getUrlDecoder().decode(parts[1]));
            String uid = account.path("localId").asText(), email = account.path("email").asText();
            long now = java.time.Instant.now().getEpochSecond();
            if (uid.isBlank() || email.isBlank() || account.path("disabled").asBoolean(false)
                    || !account.path("emailVerified").asBoolean(false)
                    || !uid.equals(claims.path("sub").asText())
                    || !projectId.equals(claims.path("aud").asText())
                    || !("https://securetoken.google.com/" + projectId).equals(claims.path("iss").asText())
                    || claims.path("exp").asLong(0) <= now || claims.path("iat").asLong(Long.MAX_VALUE) > now + 30
                    || !"google.com".equals(claims.path("firebase").path("sign_in_provider").asText())) {
                throw new UnauthorizedException("Invalid Google sign-in.");
            }
            return new Identity(uid, email, true);
        } catch (UnauthorizedException ex) { throw ex; }
        catch (Exception ex) { throw new UnauthorizedException("Invalid Firebase ID token."); }
    }

    public Identity login(String email, String password) {
        return identity(post("signInWithPassword", Map.of("email", email, "password", password, "returnSecureToken", true), false));
    }

    public Identity register(String email, String password) {
        try {
            return identity(post("signUp", Map.of("email", email, "password", password, "returnSecureToken", true), true));
        } catch (UserAlreadyExistsException conflict) {
            // A previous Firebase registration may have succeeded before PostgreSQL committed.
            // Resume only after verifying the password with Google; do not accept a claimed UID.
            return login(email, password);
        }
    }

    public void resetPassword(String email) {
        try {
            post("sendOobCode", Map.of("requestType", "PASSWORD_RESET", "email", email), false);
        } catch (UnauthorizedException ignored) {
            // Never disclose whether the supplied email exists.
        }
    }

    private Identity identity(JsonNode response) {
        String token = response.path("idToken").asText();
        String uid = response.path("localId").asText();
        String email = response.path("email").asText();
        JsonNode account = post("lookup", Map.of("idToken", token), false).path("users").path(0);
        if (uid.isBlank() || email.isBlank() || token.isBlank()
                || !uid.equals(account.path("localId").asText())
                || !email.equalsIgnoreCase(account.path("email").asText())
                || account.path("disabled").asBoolean(false)) {
            throw new UnauthorizedException("Invalid Firebase account.");
        }
        return new Identity(uid, email, account.path("emailVerified").asBoolean(false));
    }

    private JsonNode post(String action, Map<String, Object> body, boolean signup) {
        if (!active()) throw new IllegalStateException("Firebase authentication is not configured.");
        try {
            JsonNode result = client.postForObject(
                "https://identitytoolkit.googleapis.com/v1/accounts:" + action + "?key={apiKey}", body, JsonNode.class, apiKey);
            if (result == null) throw new IllegalStateException("Firebase authentication is temporarily unavailable.");
            return result;
        } catch (HttpClientErrorException ex) {
            // Do not propagate Google response bodies, credentials, or request URLs.
            if (signup && ex.getStatusCode() == HttpStatus.BAD_REQUEST && ex.getResponseBodyAsString().contains("EMAIL_EXISTS")) {
                throw new UserAlreadyExistsException("A Firebase account already exists.");
            }
            if (ex.getStatusCode() == HttpStatus.BAD_REQUEST || ex.getStatusCode() == HttpStatus.UNAUTHORIZED) {
                throw new UnauthorizedException("Unable to authenticate with Firebase. Check your credentials.");
            }
            throw new IllegalStateException("Firebase authentication is temporarily unavailable.");
        } catch (RestClientException ex) {
            throw new IllegalStateException("Firebase authentication is temporarily unavailable.");
        }
    }
}
