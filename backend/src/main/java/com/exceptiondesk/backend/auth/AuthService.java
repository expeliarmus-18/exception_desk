package com.exceptiondesk.backend.auth;

import com.exceptiondesk.backend.auth.dto.*;
import com.exceptiondesk.backend.entity.User;
import com.exceptiondesk.backend.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class AuthService {
    public static final String ISSUER = "exceptiondesk";
    public static final String AUDIENCE = "exceptiondesk-api";
    public static final long TOKEN_TTL_SECONDS = 3600;

    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final JwtEncoder encoder;
    private final String dummyHash;

    public AuthService(UserRepository users, PasswordEncoder passwords, JwtEncoder encoder) {
        this.users = users;
        this.passwords = passwords;
        this.encoder = encoder;
        // Perform comparable BCrypt work even for an unknown email.
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        if (request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Password must not exceed 72 UTF-8 bytes");
        }
        User user = users.findByEmail(request.email().toLowerCase(Locale.ROOT)).orElse(null);
        boolean matches = passwords.matches(request.password(),
                user == null ? dummyHash : user.getPasswordHash());
        if (user == null || !matches || !user.isActive()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
        }

        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(ISSUER).audience(List.of(AUDIENCE))
                .subject(user.getId().toString())
                .issuedAt(now).expiresAt(now.plusSeconds(TOKEN_TTL_SECONDS))
                .claim("role", user.getRole().name())
                .claim("token_use", "access")
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String token = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new AuthResponse(token, "Bearer", TOKEN_TTL_SECONDS, UserResponse.from(user));
    }

    @Transactional(readOnly = true)
    public UserResponse currentUser(UUID id) {
        return users.findById(id).filter(User::isActive).map(UserResponse::from)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED,
                        "Account is unavailable"));
    }

    @Transactional(readOnly = true)
    public List<UserResponse> listUsers() {
        return users.findAllByOrderByEmailAsc().stream().map(UserResponse::from).toList();
    }
}
