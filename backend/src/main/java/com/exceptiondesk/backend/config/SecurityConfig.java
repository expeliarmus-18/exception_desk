package com.exceptiondesk.backend.config;

import com.exceptiondesk.backend.auth.AuthService;
import com.exceptiondesk.backend.entity.UserRole;
import com.exceptiondesk.backend.error.ApiProblems;
import com.exceptiondesk.backend.repository.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Qualifier;
import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.*;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.*;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {
    @Bean
    PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(); }

    @Bean
    SecretKey jwtSecretKey(@Value("${app.security.jwt-secret}") String secret) {
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (secret.isBlank() || bytes.length < 32) {
            throw new IllegalStateException("JWT_SECRET must contain at least 32 UTF-8 bytes");
        }
        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey key) { return new NimbusJwtEncoder(new ImmutableSecret<>(key)); }

    @Bean
    JwtDecoder jwtDecoder(SecretKey key) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key)
                .macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtIssuerValidator(AuthService.ISSUER),
                new JwtTimestampValidator(Duration.ZERO),
                SecurityConfig::validateAccessClaims));
        return decoder;
    }

    private static OAuth2TokenValidatorResult validateAccessClaims(Jwt jwt) {
        try {
            UUID id = UUID.fromString(jwt.getSubject());
            UserRole.valueOf(jwt.getClaimAsString("role"));
            if (id.toString().equals(jwt.getSubject()) && jwt.getExpiresAt() != null
                    && jwt.getIssuedAt() != null && jwt.getExpiresAt().isAfter(jwt.getIssuedAt())
                    && jwt.getAudience() != null && jwt.getAudience().contains(AuthService.AUDIENCE)
                    && "access".equals(jwt.getClaimAsString("token_use"))) {
                return OAuth2TokenValidatorResult.success();
            }
        } catch (RuntimeException ignored) {
            // Missing or malformed claims are invalid, not internal server errors.
        }
        return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Invalid access claims", null));
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, JwtDecoder decoder,
            UserRepository users, @Qualifier("corsConfigurationSource") CorsConfigurationSource cors, ObjectMapper mapper) throws Exception {
        JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName("role");
        roles.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);

        var unauthorized = (org.springframework.security.web.AuthenticationEntryPoint) (req, res, ex) -> {
            res.setHeader("WWW-Authenticate", "Bearer");
            ApiProblems.write(mapper, req, res, HttpStatus.UNAUTHORIZED,
                    "Valid authentication is required");
        };
        var forbidden = (org.springframework.security.web.access.AccessDeniedHandler) (req, res, ex) ->
                ApiProblems.write(mapper, req, res, HttpStatus.FORBIDDEN,
                        "You do not have permission to perform this operation");

        http.csrf(csrf -> csrf.disable()) // Bearer header only; no cookie authentication.
                .cors(c -> c.configurationSource(cors))
                .formLogin(form -> form.disable())
                .httpBasic(basic -> basic.disable())
                .logout(logout -> logout.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(unauthorized).accessDeniedHandler(forbidden))
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/health").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
                        .requestMatchers("/v3/api-docs", "/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/me").hasAnyRole("ADMIN", "ANALYST", "MANAGER")
                        .requestMatchers(HttpMethod.GET, "/api/admin/users").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/orders", "/api/orders/{id}", "/api/cases", "/api/cases/{id}")
                                .hasAnyRole("ADMIN", "ANALYST", "MANAGER")
                        .requestMatchers(HttpMethod.POST, "/api/cases").hasRole("ANALYST")
                        .requestMatchers(HttpMethod.GET, "/api/cases/{id}/investigations", "/api/cases/{id}/audit")
                                .hasAnyRole("ADMIN", "ANALYST", "MANAGER")
                        .requestMatchers(HttpMethod.GET, "/api/assignees").hasRole("MANAGER")
                        .requestMatchers(HttpMethod.POST, "/api/cases/{id}/assign", "/api/cases/{id}/approve", "/api/cases/{id}/reject")
                                .hasRole("MANAGER")
                        .requestMatchers(HttpMethod.POST, "/api/cases/{id}/investigate", "/api/cases/{id}/submit")
                                .hasRole("ANALYST")
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth -> oauth.authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler(forbidden)
                        .jwt(jwt -> jwt.decoder(decoder).jwtAuthenticationConverter(token -> {
                            // Check live account status and role, not only the signed snapshot.
                            var user = users.findById(UUID.fromString(token.getSubject())).orElse(null);
                            if (user == null || !user.isActive() ||
                                    !user.getRole().name().equals(token.getClaimAsString("role"))) {
                                throw new OAuth2AuthenticationException(new OAuth2Error("invalid_token"));
                            }
                            return converter.convert(token);
                        })));
        return http.build();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(@Value("${app.security.allowed-origins}") String configured) {
        List<String> origins = Arrays.stream(configured.split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).toList();
        if (origins.stream().anyMatch(origin -> origin.contains("*"))) {
            throw new IllegalStateException("ALLOWED_ORIGINS must contain explicit origins, not wildcards");
        }
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(origins);
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept", "Idempotency-Key"));
        cors.setAllowCredentials(false);
        cors.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", cors);
        return source;
    }
}
