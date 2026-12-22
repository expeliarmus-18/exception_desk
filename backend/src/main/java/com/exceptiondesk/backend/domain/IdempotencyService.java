package com.exceptiondesk.backend.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import java.util.function.Supplier;

@Service
public class IdempotencyService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public IdempotencyService(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    /** Reservation, mutation, audit and response commit (or roll back) together. */
    @Transactional(propagation = Propagation.MANDATORY)
    public <T> T execute(UUID actor, String key, String operation, Object payload,
                         Class<T> responseType, Supplier<T> mutation) {
        if (key == null || !key.matches("[A-Za-z0-9_.:-]{1,128}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Idempotency-Key must be 1–128 letters, digits, underscores, dots, colons or hyphens");
        }
        String hash = fingerprint(operation, payload);
        int inserted = jdbc.update("""
                INSERT INTO business.idempotency_records(actor_id, request_key, request_hash)
                VALUES (?,?,?) ON CONFLICT (actor_id, request_key) DO NOTHING
                """, actor, key, hash);
        if (inserted == 0) {
            // The unique index makes concurrent same-key requests wait for the winning transaction.
            var stored = jdbc.queryForMap("""
                    SELECT request_hash, response_json::text AS response
                    FROM business.idempotency_records WHERE actor_id=? AND request_key=?
                    """, actor, key);
            if (!hash.equals(stored.get("request_hash"))) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Idempotency-Key was already used for a different request");
            }
            String response = (String) stored.get("response");
            if (response == null) throw new IllegalStateException("Incomplete idempotency record");
            try { return mapper.readValue(response, responseType); }
            catch (JsonProcessingException ex) { throw new IllegalStateException("Cannot read stored response", ex); }
        }
        T result = mutation.get();
        jdbc.update("""
                UPDATE business.idempotency_records SET response_json=CAST(? AS jsonb)
                WHERE actor_id=? AND request_key=?
                """, serialize(result), actor, key);
        return result;
    }

    private String fingerprint(String operation, Object payload) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest((operation + "\n" + serialize(payload)).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) { throw new IllegalStateException("SHA-256 unavailable", ex); }
    }

    private String serialize(Object value) {
        try { return mapper.writeValueAsString(value); }
        catch (JsonProcessingException ex) { throw new IllegalStateException("Cannot serialize workflow data", ex); }
    }
}
