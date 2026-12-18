package com.exceptiondesk.backend;

import com.exceptiondesk.backend.auth.AuthService;
import com.exceptiondesk.backend.auth.DemoAccountSeeder;
import com.exceptiondesk.backend.entity.User;
import com.exceptiondesk.backend.repository.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import javax.crypto.spec.SecretKeySpec;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Real, separate PostgreSQL database required. Never point this suite at the application DB.
 * Fixed demo passwords below are synthetic test fixtures, not deployed credentials.
 */
@SpringBootTest(properties = {
        "app.demo.enabled=true",
        "app.demo.admin-password=Fixture_Admin_Only_42",
        "app.demo.analyst-password=Fixture_Analyst_Only_42",
        "app.demo.manager-password=Fixture_Manager_Only_42",
        "app.security.allowed-origins=http://localhost:5173",
        "springdoc.api-docs.enabled=true",
        "springdoc.swagger-ui.enabled=true"
})
@AutoConfigureMockMvc
class SecurityIntegrationTest {
    @DynamicPropertySource
    static void testProperties(DynamicPropertyRegistry registry) {
        String url = System.getenv().getOrDefault("TEST_DB_URL",
                "jdbc:postgresql://localhost:5432/exceptiondesk_test");
        if (!url.matches("jdbc:postgresql://[^/?]+/exceptiondesk_test")) {
            throw new IllegalStateException("TEST_DB_URL must target the separate exceptiondesk_test database");
        }
        String password = System.getenv("TEST_DB_PASSWORD");
        if (password == null || password.isBlank()) {
            throw new IllegalStateException("Set TEST_DB_PASSWORD before running integration tests");
        }
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.username",
                () -> System.getenv().getOrDefault("TEST_DB_USERNAME", "exceptiondesk_test_app"));
        registry.add("spring.datasource.password", () -> password);
        registry.add("app.security.jwt-secret", SecurityIntegrationTest::randomSecret);
    }

    // A single key for the entire test context.
    private static final String TEST_SECRET = generateSecret();
    private static String randomSecret() { return TEST_SECRET; }
    private static String generateSecret() {
        byte[] bytes = new byte[48];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwords;
    @Autowired JwtEncoder encoder;
    @Autowired JwtDecoder decoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired DemoAccountSeeder seeder;

    private String login(String role) throws Exception {
        String label = role.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + role.substring(1);
        String body = json.writeValueAsString(Map.of("email", role + "@exceptiondesk.local",
                "password", "Fixture_" + label + "_Only_42"));
        var response = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(3600))
                .andExpect(jsonPath("$.user.role").value(role.toUpperCase(java.util.Locale.ROOT)))
                .andExpect(jsonPath("$.user.passwordHash").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("accessToken").asText();
    }

    @Test void healthRemainsPublic() throws Exception {
        mvc.perform(get("/api/health")).andExpect(status().isOk())
                .andExpect(content().string("ExceptionDesk backend is running"));
    }

    @Test void loginNormalizesEmailAndIssuesValidClaims() throws Exception {
        String body = json.writeValueAsString(Map.of("email", " ADMIN@EXCEPTIONDESK.LOCAL ",
                "password", "Fixture_Admin_Only_42"));
        String response = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        Jwt jwt = decoder.decode(json.readTree(response).get("accessToken").asText());
        User user = users.findByEmail("admin@exceptiondesk.local").orElseThrow();
        assertEquals(user.getId().toString(), jwt.getSubject());
        assertEquals(AuthService.ISSUER, jwt.getClaimAsString("iss"));
        assertTrue(jwt.getAudience().contains(AuthService.AUDIENCE));
        assertEquals("ADMIN", jwt.getClaimAsString("role"));
        assertEquals("access", jwt.getClaimAsString("token_use"));
        assertEquals(3600, jwt.getExpiresAt().getEpochSecond() - jwt.getIssuedAt().getEpochSecond());
    }

    @Test void incorrectAndUnknownCredentialsHaveSameError() throws Exception {
        for (String email : List.of("admin@exceptiondesk.local", "unknown@exceptiondesk.local")) {
            mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(Map.of("email", email, "password", "wrong-password"))))
                    .andExpect(status().isUnauthorized())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.detail").value("Invalid email or password"));
        }
    }

    @Test void invalidInputAndOverlongUtf8PasswordReturn400() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"not-email\",\"password\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").isArray());
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", "admin@exceptiondesk.local",
                                "password", "é".repeat(40)))))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest());
    }

    @Test void persistedPasswordsAreHashedAndProvisioningIsIdempotent() {
        User before = users.findByEmail("admin@exceptiondesk.local").orElseThrow();
        long count = users.count();
        assertNotEquals("Fixture_Admin_Only_42", before.getPasswordHash());
        assertTrue(passwords.matches("Fixture_Admin_Only_42", before.getPasswordHash()));
        seeder.run(null);
        User after = users.findByEmail("admin@exceptiondesk.local").orElseThrow();
        assertEquals(before.getId(), after.getId());
        assertEquals(before.getPasswordHash(), after.getPasswordHash());
        assertEquals(count, users.count());
        Integer migration = jdbc.queryForObject(
                "SELECT count(*) FROM business.flyway_schema_history WHERE version = '1' AND success", Integer.class);
        assertEquals(1, migration);
    }

    @Test void eachRoleCanReadOwnProfileButOnlyAdminListsUsers() throws Exception {
        for (String role : List.of("admin", "analyst", "manager")) {
            String token = login(role);
            mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.email").value(role + "@exceptiondesk.local"))
                    .andExpect(jsonPath("$.role").value(role.toUpperCase(java.util.Locale.ROOT)));
            var result = mvc.perform(get("/api/admin/users").header("Authorization", "Bearer " + token));
            if (role.equals("admin")) {
                result.andExpect(status().isOk()).andExpect(jsonPath("$").isArray())
                        .andExpect(jsonPath("$[0].passwordHash").doesNotExist());
            } else {
                result.andExpect(status().isForbidden())
                        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                        .andExpect(jsonPath("$.status").value(403));
            }
        }
    }

    @Test void anonymousAndInvalidBearerAreRejected() throws Exception {
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.status").value(401));
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer not-a-jwt"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"hacker@example.com\",\"role\":\"ADMIN\"}"))
                .andExpect(status().isUnauthorized());
    }

    private String token(JwtEncoder signer, String issuer, Instant issued, Instant expires,
                         String role, String subject, String audience, String use) {
        var claims = JwtClaimsSet.builder().issuer(issuer).subject(subject)
                .audience(List.of(audience)).issuedAt(issued).claim("role", role)
                .claim("token_use", use);
        if (expires != null) claims.expiresAt(expires);
        return signer.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),
                claims.build())).getTokenValue();
    }

    @Test void badSignatureExpiredIssuerAndMalformedClaimsAreRejected() throws Exception {
        String id = users.findByEmail("admin@exceptiondesk.local").orElseThrow().getId().toString();
        Instant now = Instant.now();
        JwtEncoder other = new NimbusJwtEncoder(new ImmutableSecret<>(
                new SecretKeySpec(generateSecret().getBytes(java.nio.charset.StandardCharsets.UTF_8), "HmacSHA256")));
        for (String bad : List.of(
                token(other, AuthService.ISSUER, now, now.plusSeconds(300), "ADMIN", id, AuthService.AUDIENCE, "access"),
                token(encoder, AuthService.ISSUER, now.minusSeconds(120), now.minusSeconds(30), "ADMIN", id, AuthService.AUDIENCE, "access"),
                token(encoder, "versionwise", now, now.plusSeconds(300), "ADMIN", id, AuthService.AUDIENCE, "access"),
                token(encoder, AuthService.ISSUER, now, null, "ADMIN", id, AuthService.AUDIENCE, "access"),
                token(encoder, AuthService.ISSUER, now, now.plusSeconds(300), "SUPERUSER", id, AuthService.AUDIENCE, "access"),
                token(encoder, AuthService.ISSUER, now, now.plusSeconds(300), "ADMIN", UUID.randomUUID().toString(), AuthService.AUDIENCE, "access"),
                token(encoder, AuthService.ISSUER, now, now.plusSeconds(300), "ADMIN", id, "other-api", "access"),
                token(encoder, AuthService.ISSUER, now, now.plusSeconds(300), "ADMIN", id, AuthService.AUDIENCE, "investigation"))) {
            mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + bad))
                    .andExpect(status().isUnauthorized());
        }
    }

    @Test void disabledAccountAndChangedRoleInvalidateExistingToken() throws Exception {
        String token = login("analyst");
        String email = "analyst@exceptiondesk.local";
        try {
            jdbc.update("UPDATE business.app_users SET active = FALSE WHERE email = ?", email);
            mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
                    .andExpect(status().isUnauthorized());
            mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(Map.of("email", email,
                                    "password", "Fixture_Analyst_Only_42"))))
                    .andExpect(status().isUnauthorized());
            jdbc.update("UPDATE business.app_users SET active = TRUE, role = 'MANAGER' WHERE email = ?", email);
            mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
                    .andExpect(status().isUnauthorized());
        } finally {
            jdbc.update("UPDATE business.app_users SET active = TRUE, role = 'ANALYST' WHERE email = ?", email);
        }
    }

    @Test void corsAllowsConfiguredOriginOnly() throws Exception {
        mvc.perform(options("/api/auth/login").header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
        mvc.perform(options("/api/auth/login").header("Origin", "https://untrusted.example")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden());
    }

    @Test void swaggerIncludesBearerScheme() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"))
                .andExpect(jsonPath("$.paths['/api/auth/me'].get.security[0].bearerAuth").isArray());
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
    }
}
