package com.exceptiondesk.backend.repository;

import com.exceptiondesk.backend.enums.CaseStatus;

import com.exceptiondesk.backend.dto.BusinessDtos.PageResponse;
import com.exceptiondesk.backend.dto.WorkflowDtos.*;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
public class WorkflowStore {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public WorkflowStore(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    private static final String INVESTIGATION_SELECT = """
            SELECT i.*, a.id AS approval_id, a.decided_by, a.decision, a.reason, a.decided_at
            FROM business.ai_investigations i
            LEFT JOIN business.approvals a ON a.investigation_id=i.id
            """;

    public UUID start(UUID caseId, UUID actor, String provider) {
        Integer attempt = jdbc.queryForObject("""
                SELECT COALESCE(max(attempt),0)+1 FROM business.ai_investigations WHERE case_id=?
                """, Integer.class, caseId);
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO business.ai_investigations(id, case_id, attempt, requested_by, provider, status, started_at)
                VALUES (?,?,?,?,?,'RUNNING',?)
                """, id, caseId, attempt, actor, provider, Timestamp.from(Instant.now()));
        return id;
    }

    public UUID startRemote(UUID caseId, UUID actor, Instant expiresAt) {
        UUID id = start(caseId, actor, "GROQ");
        jdbc.update("UPDATE business.ai_investigations SET lease_expires_at=? WHERE id=?",
                Timestamp.from(expiresAt), id);
        return id;
    }

    public boolean expired(UUID id) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT lease_expires_at <= clock_timestamp() FROM business.ai_investigations WHERE id=?
                """, Boolean.class, id));
    }

    public record ExpiredAttempt(UUID caseId, UUID investigationId) {}
    public List<ExpiredAttempt> expiredAttempts() {
        return jdbc.query("""
                SELECT case_id,id FROM business.ai_investigations
                WHERE status='RUNNING' AND lease_expires_at <= clock_timestamp()
                ORDER BY lease_expires_at LIMIT 50
                """, (rs,n) -> new ExpiredAttempt(uuid(rs,"case_id"), uuid(rs,"id")));
    }

    public void complete(UUID id, JsonNode evidence, JsonNode recommendation) {
        int changed = jdbc.update("""
                UPDATE business.ai_investigations SET status='SUCCEEDED', evidence=CAST(? AS jsonb),
                    recommendation=CAST(? AS jsonb), finished_at=?
                WHERE id=? AND status='RUNNING'
                """, encode(evidence), encode(recommendation), Timestamp.from(Instant.now()), id);
        if (changed != 1) throw new IllegalStateException("Investigation completion conflict");
    }

    public void fail(UUID id, String errorCode, JsonNode evidence) {
        int changed = jdbc.update("""
                UPDATE business.ai_investigations SET status='FAILED', error_code=?, evidence=CAST(? AS jsonb), finished_at=?
                WHERE id=? AND status='RUNNING'
                """, errorCode, encode(evidence), Timestamp.from(Instant.now()), id);
        if (changed != 1) throw new IllegalStateException("Investigation failure conflict");
    }

    public Optional<InvestigationResponse> latest(UUID caseId) {
        return jdbc.query(INVESTIGATION_SELECT + " WHERE i.case_id=? ORDER BY i.attempt DESC LIMIT 1",
                this::investigation, caseId).stream().findFirst();
    }

    public InvestigationResponse get(UUID caseId, UUID id) {
        return jdbc.query(INVESTIGATION_SELECT + " WHERE i.case_id=? AND i.id=?",
                this::investigation, caseId, id).stream().findFirst().orElseThrow();
    }

    public void decide(UUID investigationId, UUID actor, boolean approved, String reason) {
        jdbc.update("""
                INSERT INTO business.approvals(id, investigation_id, decided_by, decision, reason, decided_at)
                VALUES (?,?,?,?,?,?)
                """, UUID.randomUUID(), investigationId, actor, approved ? "APPROVED" : "REJECTED",
                reason.strip(), Timestamp.from(Instant.now()));
    }

    public void audit(UUID caseId, UUID actor, UUID investigationId, String action,
               CaseStatus before, CaseStatus after, Map<String, ?> detail) {
        jdbc.update("""
                INSERT INTO business.audit_logs(case_id, actor_id, investigation_id, action, from_status,
                                                to_status, details, occurred_at)
                VALUES (?,?,?,?,?,?,CAST(? AS jsonb),?)
                """, caseId, actor, investigationId, action, before == null ? null : before.name(), after.name(),
                encode(detail), Timestamp.from(Instant.now()));
    }

    public PageResponse<InvestigationResponse> investigations(UUID id, int page, int size) {
        long total = jdbc.queryForObject("SELECT count(*) FROM business.ai_investigations WHERE case_id=?", Long.class, id);
        List<InvestigationResponse> items = jdbc.query(INVESTIGATION_SELECT +
                " WHERE i.case_id=? ORDER BY i.attempt DESC LIMIT ? OFFSET ?", this::investigation,
                id, size, (long) page * size);
        return new PageResponse<>(items, page, size, total, pages(total, size));
    }

    public PageResponse<AuditResponse> audit(UUID id, int page, int size) {
        long total = jdbc.queryForObject("SELECT count(*) FROM business.audit_logs WHERE case_id=?", Long.class, id);
        List<AuditResponse> items = jdbc.query("""
                SELECT * FROM business.audit_logs WHERE case_id=? ORDER BY id ASC LIMIT ? OFFSET ?
                """, (rs, n) -> new AuditResponse(rs.getLong("id"), uuid(rs, "case_id"), uuid(rs, "actor_id"),
                        uuid(rs, "investigation_id"), rs.getString("action"), rs.getString("from_status"),
                        rs.getString("to_status"), node(rs.getString("details")), time(rs, "occurred_at")),
                id, size, (long) page * size);
        return new PageResponse<>(items, page, size, total, pages(total, size));
    }

    private static int pages(long n, int size) { return (int) Math.min(Integer.MAX_VALUE, n / size + (n % size == 0 ? 0 : 1)); }

    private InvestigationResponse investigation(ResultSet rs, int n) throws SQLException {
        UUID id = uuid(rs, "id"), approvalId = uuid(rs, "approval_id");
        ApprovalResponse approval = approvalId == null ? null : new ApprovalResponse(approvalId, id,
                uuid(rs, "decided_by"), rs.getString("decision"), rs.getString("reason"), time(rs, "decided_at"));
        return new InvestigationResponse(id, uuid(rs, "case_id"), rs.getInt("attempt"), uuid(rs, "requested_by"),
                rs.getString("provider"), rs.getString("status"), node(rs.getString("evidence")),
                node(rs.getString("recommendation")), rs.getString("error_code"), time(rs, "started_at"),
                time(rs, "finished_at"), approval);
    }

    private static UUID uuid(ResultSet rs, String column) throws SQLException { return rs.getObject(column, UUID.class); }
    private static Instant time(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
    private JsonNode node(String json) {
        if (json == null) return null;
        try { return mapper.readTree(json); }
        catch (JsonProcessingException ex) { throw new IllegalStateException("Invalid persisted workflow JSON", ex); }
    }
    private String encode(Object value) {
        if (value == null) return null;
        try { return mapper.writeValueAsString(value); }
        catch (JsonProcessingException ex) { throw new IllegalStateException("Cannot serialize workflow JSON", ex); }
    }
}
