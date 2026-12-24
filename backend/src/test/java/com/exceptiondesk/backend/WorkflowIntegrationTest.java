package com.exceptiondesk.backend;

import com.exceptiondesk.backend.entity.Shipment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "app.demo.enabled=true",
        "app.demo.business-enabled=true",
        "app.workflow.mock-investigation-enabled=true",
        "app.demo.admin-password=Fixture_Admin_Only_42",
        "app.demo.analyst-password=Fixture_Analyst_Only_42",
        "app.demo.manager-password=Fixture_Manager_Only_42",
        "app.security.allowed-origins=http://localhost:5173"
})
@org.springframework.test.context.ActiveProfiles("workflow-fixture")
@AutoConfigureMockMvc
@Transactional
class WorkflowIntegrationTest {
    @DynamicPropertySource
    static void testProperties(DynamicPropertyRegistry registry) {
        SecurityIntegrationTest.testProperties(registry);
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    private record Actor(String token, UUID id) {}
    private Actor login(String role) throws Exception {
        String label = role.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + role.substring(1);
        return loginAs(role + "@exceptiondesk.local", "Fixture_" + label + "_Only_42");
    }
    private Actor loginAs(String email, String password) throws Exception {
        var response = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isOk()).andReturn();
        JsonNode data = body(response);
        return new Actor(data.get("accessToken").asText(), UUID.fromString(data.get("user").get("id").asText()));
    }
    private Actor otherAnalyst(Actor existing) throws Exception {
        UUID id = UUID.randomUUID();
        String email = "workflow-" + id + "@example.test";
        jdbc.update("""
                INSERT INTO business.app_users(id,email,password_hash,role,active,created_at)
                SELECT ?,?,password_hash,'ANALYST',TRUE,now() FROM business.app_users WHERE id=?
                """, id, email, existing.id());
        return loginAs(email, "Fixture_Analyst_Only_42");
    }
    private JsonNode body(MvcResult r) throws Exception { return json.readTree(r.getResponse().getContentAsString()); }
    private String key() { return UUID.randomUUID().toString(); }
    private String bearer(Actor a) { return "Bearer " + a.token(); }
    private UUID order() {
        return jdbc.queryForObject("SELECT id FROM business.orders WHERE order_number='ED-DEMO-001'", UUID.class);
    }
    private Map<String, Object> createBody(UUID order, String description) {
        return Map.of("orderId", order, "category", "DELAYED_SHIPMENT", "description", description);
    }
    private MvcResult send(Actor a, String route, String key, Object payload) throws Exception {
        return mvc.perform(post(route).header("Authorization", bearer(a)).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(payload))).andReturn();
    }
    private JsonNode ok(Actor a, String route, String key, Object payload, int status) throws Exception {
        MvcResult result = send(a, route, key, payload);
        assertEquals(status, result.getResponse().getStatus(), result.getResponse().getContentAsString());
        return body(result);
    }
    private JsonNode create(Actor a) throws Exception {
        return ok(a, "/api/cases", key(), createBody(order(),"Shipment is late"), 201);
    }
    private String route(JsonNode c, String action) { return "/api/cases/" + c.get("id").asText() + "/" + action; }
    private long version(JsonNode c) { return c.get("version").asLong(); }
    private JsonNode assign(Actor manager, Actor analyst, JsonNode c) throws Exception {
        return ok(manager, route(c,"assign"), key(),
                Map.of("analystId",analyst.id(),"expectedVersion",version(c)), 200);
    }
    private JsonNode investigate(Actor analyst, JsonNode c) throws Exception {
        return ok(analyst, route(c,"investigate"), key(), Map.of("expectedVersion",version(c)), 200);
    }
    private JsonNode submit(Actor analyst, JsonNode result) throws Exception {
        JsonNode c = result.get("caseData");
        return ok(analyst, route(c,"submit"), key(), Map.of("expectedVersion",version(c),
                "investigationId",result.get("investigation").get("id").asText()), 200);
    }
    private Map<String,Object> decision(JsonNode result, String reason) {
        return Map.of("expectedVersion",version(result.get("caseData")),
                "investigationId",result.get("investigation").get("id").asText(),"reason",reason);
    }
    private UUID id(JsonNode c) { return UUID.fromString(c.get("id").asText()); }
    private int auditCount(UUID id) {
        return jdbc.queryForObject("SELECT count(*) FROM business.audit_logs WHERE case_id=?", Integer.class,id);
    }

    @Test void migrationAndManagerCanListActiveAnalysts() throws Exception {
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM business.flyway_schema_history WHERE version='3' AND success", Integer.class));
        Actor manager = login("manager");
        mvc.perform(get("/api/assignees").header("Authorization",bearer(manager)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].role").value("ANALYST"))
                .andExpect(jsonPath("$.items[0].passwordHash").doesNotExist());
        mvc.perform(get("/api/assignees").header("Authorization",bearer(login("admin"))))
                .andExpect(status().isForbidden());
    }

    @Test void createRequiresKeyAndReplaysExactlyOneCaseAndAudit() throws Exception {
        Actor analyst = login("analyst");
        var input = createBody(order(),"Idempotent complaint");
        String k = key();
        JsonNode first = ok(analyst,"/api/cases",k,input,201);
        JsonNode replay = ok(analyst,"/api/cases",k,input,201);
        assertEquals(first,replay);
        assertEquals(1,auditCount(id(first)));
        mvc.perform(post("/api/cases").header("Authorization",bearer(analyst)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(input))).andExpect(status().isBadRequest());
        assertEquals(409,send(analyst,"/api/cases",k,createBody(order(),"Different complaint")).getResponse().getStatus());
    }

    @Test void fullWorkflowApproveAndReplayDecision() throws Exception {
        Actor analyst=login("analyst"), manager=login("manager");
        JsonNode c=assign(manager,analyst,create(analyst));
        assertEquals(analyst.id().toString(),c.get("assignedTo").asText());
        assertEquals("OPEN",c.get("status").asText());
        JsonNode findings=investigate(analyst,c);
        assertEquals("RECOMMENDATION_READY",findings.get("caseData").get("status").asText());
        assertEquals("LOCAL_WORKFLOW_MOCK",findings.get("investigation").get("provider").asText());
        assertEquals("SUCCEEDED",findings.get("investigation").get("status").asText());
        assertEquals("MANUAL_REVIEW",findings.get("investigation").get("recommendation").get("action").asText());
        assertTrue(findings.get("investigation").get("evidence").get("orderSnapshot").has("shipments"));
        JsonNode pending=submit(analyst,findings);
        assertEquals("PENDING_APPROVAL",pending.get("caseData").get("status").asText());
        String endpoint=route(pending.get("caseData"),"approve"), k=key();
        var request=decision(pending,"Reviewed the synthetic evidence");
        JsonNode resolved=ok(manager,endpoint,k,request,200);
        assertEquals("RESOLVED",resolved.get("caseData").get("status").asText());
        assertEquals("APPROVED",resolved.get("investigation").get("approval").get("decision").asText());
        assertEquals(manager.id().toString(),resolved.get("investigation").get("approval").get("decidedBy").asText());
        assertEquals(resolved,ok(manager,endpoint,k,request,200));
        List<String> actions=jdbc.queryForList("SELECT action FROM business.audit_logs WHERE case_id=? ORDER BY id",String.class,id(c));
        assertEquals(List.of("CASE_CREATED","CASE_ASSIGNED","INVESTIGATION_STARTED","INVESTIGATION_COMPLETED",
                "RECOMMENDATION_SUBMITTED","APPROVAL_GRANTED"),actions);
        mvc.perform(get(route(c,"investigations")).header("Authorization",bearer(manager)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].approval.decision").value("APPROVED"));
        mvc.perform(get(route(c,"audit")).header("Authorization",bearer(analyst)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(6));
    }

    @Test void rejectRequiresNewRevisionAndPreservesPriorDecision() throws Exception {
        Actor analyst=login("analyst"),manager=login("manager");
        JsonNode first=submit(analyst,investigate(analyst,assign(manager,analyst,create(analyst))));
        JsonNode rejected=ok(manager,route(first.get("caseData"),"reject"),key(),decision(first,"Need further evidence"),200);
        assertEquals("REJECTED",rejected.get("caseData").get("status").asText());
        JsonNode second=investigate(analyst,rejected.get("caseData"));
        assertEquals(2,second.get("investigation").get("attempt").asInt());
        assertNotEquals(first.get("investigation").get("id"),second.get("investigation").get("id"));
        JsonNode pending=submit(analyst,second);
        JsonNode resolved=ok(manager,route(pending.get("caseData"),"approve"),key(),decision(pending,"Revised review"),200);
        assertEquals("RESOLVED",resolved.get("caseData").get("status").asText());
        mvc.perform(get(route(resolved.get("caseData"),"investigations")).header("Authorization",bearer(manager)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.items[0].approval.decision").value("APPROVED"))
                .andExpect(jsonPath("$.items[1].approval.decision").value("REJECTED"));
    }

    @Test void staleRecommendationCannotBeSubmitted() throws Exception {
        Actor analyst=login("analyst"),manager=login("manager");
        JsonNode first=submit(analyst,investigate(analyst,assign(manager,analyst,create(analyst))));
        JsonNode rejected=ok(manager,route(first.get("caseData"),"reject"),key(),decision(first,"Revise"),200);
        JsonNode second=investigate(analyst,rejected.get("caseData"));
        JsonNode c=second.get("caseData");
        assertEquals(409,send(analyst,route(c,"submit"),key(),Map.of("expectedVersion",version(c),
                "investigationId",first.get("investigation").get("id").asText())).getResponse().getStatus());
    }

    @Test void versionGuardAndAssignmentIdempotency() throws Exception {
        Actor analyst=login("analyst"),manager=login("manager");
        JsonNode c=create(analyst);
        var request=Map.of("analystId",analyst.id(),"expectedVersion",version(c));
        String k=key();
        JsonNode assigned=ok(manager,route(c,"assign"),k,request,200);
        assertEquals(assigned,ok(manager,route(c,"assign"),k,request,200));
        assertTrue(version(assigned)>version(c));
        assertEquals(409,send(manager,route(c,"assign"),key(),request).getResponse().getStatus());
        assertEquals(2,auditCount(id(c)));
    }

    @Test void otherRolesAndInvalidAssigneesCannotAssign() throws Exception {
        Actor analyst=login("analyst"),manager=login("manager"),admin=login("admin");
        JsonNode c=create(analyst);
        var request=Map.of("analystId",analyst.id(),"expectedVersion",version(c));
        assertEquals(403,send(admin,route(c,"assign"),key(),request).getResponse().getStatus());
        assertEquals(403,send(analyst,route(c,"assign"),key(),request).getResponse().getStatus());
        assertEquals(400,send(manager,route(c,"assign"),key(),Map.of("analystId",admin.id(),
                "expectedVersion",version(c))).getResponse().getStatus());
        assertEquals(1,auditCount(id(c)));
    }

    @Test void creatorWithoutAssignmentCannotInvestigateAndOutsiderCannotReadAudit() throws Exception {
        Actor analyst=login("analyst"),manager=login("manager"),other=otherAnalyst(analyst);
        JsonNode c=create(analyst);
        mvc.perform(get(route(c,"audit")).header("Authorization",bearer(other))).andExpect(status().isNotFound());
        mvc.perform(get(route(c,"investigations")).header("Authorization",bearer(other))).andExpect(status().isNotFound());
        JsonNode assigned=assign(manager,other,c);
        assertEquals(403,send(analyst,route(assigned,"investigate"),key(),
                Map.of("expectedVersion",version(assigned))).getResponse().getStatus());
        mvc.perform(get(route(c,"audit")).header("Authorization",bearer(other))).andExpect(status().isOk());
        mvc.perform(get(route(c,"audit")).header("Authorization",bearer(login("admin")))).andExpect(status().isOk());
    }

    @Test void rejectAndApproveCannotSkipPendingApprovalOrUseAdminRole() throws Exception {
        Actor analyst=login("analyst"),manager=login("manager"),admin=login("admin");
        JsonNode result=investigate(analyst,assign(manager,analyst,create(analyst)));
        JsonNode c=result.get("caseData");
        assertEquals(403,send(admin,route(c,"approve"),key(),decision(result,"Admin must not approve")).getResponse().getStatus());
        assertEquals(403,send(analyst,route(c,"reject"),key(),decision(result,"Analyst must not reject")).getResponse().getStatus());
        assertEquals(409,send(manager,route(c,"approve"),key(),decision(result,"Not submitted")).getResponse().getStatus());
        assertEquals(4,auditCount(id(c)));
    }

    @Test void failedInvestigationRetainsAttemptAndCanRetry() throws Exception {
        Actor analyst=login("analyst"),manager=login("manager");
        UUID order=UUID.randomUUID();
        jdbc.update("""
                INSERT INTO business.orders(id,order_number,customer_reference,status,currency,placed_at)
                VALUES (?,?,'TEST','PLACED','INR',now())
                """,order,"T-"+order);
        JsonNode c=ok(analyst,"/api/cases",key(),createBody(order,"Missing fixture items"),201);
        JsonNode failure=investigate(analyst,assign(manager,analyst,c));
        assertEquals("INVESTIGATION_FAILED",failure.get("caseData").get("status").asText());
        assertEquals("MISSING_ORDER_ITEMS",failure.get("investigation").get("errorCode").asText());
        assertEquals("FAILED",failure.get("investigation").get("status").asText());
        jdbc.update("""
                INSERT INTO business.order_items(id,order_id,sku,product_name,quantity,unit_price)
                VALUES (?,?,'FIXTURE','Fixture',1,50)
                """,UUID.randomUUID(),order);
        JsonNode retry=investigate(analyst,failure.get("caseData"));
        assertEquals("RECOMMENDATION_READY",retry.get("caseData").get("status").asText());
        assertEquals(2,retry.get("investigation").get("attempt").asInt());
    }

    /** Actual committed transactions, not the surrounding rollback-only test transaction. */
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentSameKeyCreatesOnceAndConcurrentAssignmentsHaveOneWinner() throws Exception {
        Actor analyst=login("analyst"),manager=login("manager");
        String createKey=key(), assignOne=key(), assignTwo=key();
        UUID caseId=null;
        ExecutorService pool=Executors.newFixedThreadPool(2);
        try {
            var payload=createBody(order(),"Concurrent create");
            CountDownLatch start=new CountDownLatch(1);
            Future<MvcResult> a=pool.submit(() -> { start.await(); return send(analyst,"/api/cases",createKey,payload); });
            Future<MvcResult> b=pool.submit(() -> { start.await(); return send(analyst,"/api/cases",createKey,payload); });
            start.countDown();
            MvcResult r1=a.get(30,TimeUnit.SECONDS), r2=b.get(30,TimeUnit.SECONDS);
            assertEquals(201,r1.getResponse().getStatus(),r1.getResponse().getContentAsString());
            JsonNode c=body(r1);
            caseId=id(c);
            assertEquals(201,r2.getResponse().getStatus(),r2.getResponse().getContentAsString());
            assertEquals(c,body(r2));
            assertEquals(1,auditCount(caseId));
            var assignRequest=Map.of("analystId",analyst.id(),"expectedVersion",version(c));
            String endpoint=route(c,"assign");
            CountDownLatch secondStart=new CountDownLatch(1);
            Future<MvcResult> x=pool.submit(() -> { secondStart.await(); return send(manager,endpoint,assignOne,assignRequest); });
            Future<MvcResult> y=pool.submit(() -> { secondStart.await(); return send(manager,endpoint,assignTwo,assignRequest); });
            secondStart.countDown();
            int status1=x.get(30,TimeUnit.SECONDS).getResponse().getStatus();
            int status2=y.get(30,TimeUnit.SECONDS).getResponse().getStatus();
            assertEquals(List.of(200,409),java.util.stream.Stream.of(status1,status2).sorted().toList());
            assertEquals(2,auditCount(caseId));
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(30,TimeUnit.SECONDS);
            if (caseId == null) {
                List<String> recorded=jdbc.queryForList("""
                        SELECT response_json->>'id' FROM business.idempotency_records
                        WHERE actor_id=? AND request_key=? AND response_json IS NOT NULL
                        """,String.class,analyst.id(),createKey);
                if (!recorded.isEmpty()) caseId=UUID.fromString(recorded.getFirst());
            }
            if (caseId!=null) {
                jdbc.update("DELETE FROM business.audit_logs WHERE case_id=?",caseId);
                jdbc.update("DELETE FROM business.exception_cases WHERE id=?",caseId);
            }
            jdbc.update("DELETE FROM business.idempotency_records WHERE actor_id=? AND request_key=?",analyst.id(),createKey);
            jdbc.update("DELETE FROM business.idempotency_records WHERE actor_id=? AND request_key IN (?,?)",manager.id(),assignOne,assignTwo);
        }
    }
}
