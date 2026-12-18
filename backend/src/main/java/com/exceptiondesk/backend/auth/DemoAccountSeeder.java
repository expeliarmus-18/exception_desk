package com.exceptiondesk.backend.auth;

import com.exceptiondesk.backend.entity.UserRole;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

@Component
@ConditionalOnProperty(name = "app.demo.enabled", havingValue = "true")
public class DemoAccountSeeder implements ApplicationRunner {
    private record Account(String email, UserRole role, String password) {}
    private final List<Account> accounts;
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwords;

    public DemoAccountSeeder(JdbcTemplate jdbc, PasswordEncoder passwords,
            @Value("${app.demo.admin-password}") String adminPassword,
            @Value("${app.demo.analyst-password}") String analystPassword,
            @Value("${app.demo.manager-password}") String managerPassword) {
        this.jdbc = jdbc;
        this.passwords = passwords;
        this.accounts = List.of(
                new Account("admin@exceptiondesk.local", UserRole.ADMIN, adminPassword),
                new Account("analyst@exceptiondesk.local", UserRole.ANALYST, analystPassword),
                new Account("manager@exceptiondesk.local", UserRole.MANAGER, managerPassword));
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        var distinct = new HashSet<String>();
        for (Account account : accounts) {
            int bytes = account.password().getBytes(StandardCharsets.UTF_8).length;
            if (account.password().isBlank() || bytes < 12 || bytes > 72 ||
                    !distinct.add(account.password())) {
                throw new IllegalStateException(
                        "Demo passwords must be distinct, nonblank and 12–72 UTF-8 bytes each");
            }
        }

        for (Account account : accounts) {
            // Unique email + ON CONFLICT make startup idempotent and concurrency-safe.
            jdbc.update("""
                    INSERT INTO business.app_users (id,email,password_hash,role,active,created_at)
                    VALUES (?, ?, ?, ?, TRUE, ?)
                    ON CONFLICT (email) DO NOTHING
                    """, UUID.randomUUID(), account.email(), passwords.encode(account.password()),
                    account.role().name(), Timestamp.from(Instant.now()));
            String role = jdbc.queryForObject("SELECT role FROM business.app_users WHERE email = ?",
                    String.class, account.email());
            if (!account.role().name().equals(role)) {
                throw new IllegalStateException("Existing demo account has a conflicting role");
            }
        }
    }
}
