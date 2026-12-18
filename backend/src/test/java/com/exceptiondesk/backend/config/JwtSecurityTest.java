package com.exceptiondesk.backend.config;

import com.exceptiondesk.backend.auth.AuthService;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class JwtSecurityTest {
    private static String secret() {
        byte[] bytes = new byte[48];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    @Test void bcryptAndSecretValidation() {
        SecurityConfig config = new SecurityConfig();
        var passwords = config.passwordEncoder();
        String raw = UUID.randomUUID().toString();
        String hash = passwords.encode(raw);
        assertNotEquals(raw, hash);
        assertTrue(passwords.matches(raw, hash));
        assertFalse(passwords.matches("incorrect", hash));
        assertThrows(IllegalStateException.class, () -> config.jwtSecretKey("too-short"));
    }

    @Test void signedTokenValidatesAndRoleMapsToAuthority() {
        SecurityConfig config = new SecurityConfig();
        var key = config.jwtSecretKey(secret());
        var encoder = config.jwtEncoder(key);
        var decoder = config.jwtDecoder(key);
        Instant now = Instant.now();
        String subject = UUID.randomUUID().toString();
        var claims = JwtClaimsSet.builder().issuer(AuthService.ISSUER).audience(List.of(AuthService.AUDIENCE))
                .subject(subject).issuedAt(now).expiresAt(now.plusSeconds(3600))
                .claim("token_use", "access").claim("role", "MANAGER").build();
        var header = JwsHeader.with(MacAlgorithm.HS256).build();
        Jwt token = decoder.decode(encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue());
        assertEquals(subject, token.getSubject());
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName("role");
        authorities.setAuthorityPrefix("ROLE_");
        assertTrue(authorities.convert(token).stream().anyMatch(a -> a.getAuthority().equals("ROLE_MANAGER")));
        assertThrows(JwtException.class, () -> config.jwtDecoder(config.jwtSecretKey(secret()))
                .decode(token.getTokenValue()));
    }
}
