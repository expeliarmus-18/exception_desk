package com.exceptiondesk.backend;

import com.exceptiondesk.backend.service.InvestigationRecovery;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real HTTP client and test PostgreSQL. Only the external AI service is a deterministic test HTTP fixture. */
@SpringBootTest(properties={
        "app.demo.enabled=true", "app.demo.business-enabled=true",
        "app.demo.admin-password=Fixture_Admin_Only_42",
        "app.demo.analyst-password=Fixture_Analyst_Only_42",
        "app.demo.manager-password=Fixture_Manager_Only_42",
        "app.workflow.mock-investigation-enabled=false",
        "app.ai.recovery-delay-ms=600000",
        "app.ai.timeout-seconds=15"
})
@AutoConfigureMockMvc
class RemoteWorkflowIntegrationTest {
    private static final String SECRET="day07-test-only-internal-secret-000000000";
    private static HttpServer server;
    private static final ExecutorService serverExecutor=Executors.newCachedThreadPool();
    private static final ObjectMapper wire=new ObjectMapper();
    private static final AtomicInteger calls=new AtomicInteger();
    private static final AtomicReference<JsonNode> received=new AtomicReference<>();
    private static final AtomicReference<String> receivedSecret=new AtomicReference<>();
    private static volatile int status=200;
    private static volatile boolean corrupt=false;
    private static volatile CountDownLatch entered, release;
    private static volatile Runnable probe=()->{};
    private static volatile Throwable handlerError;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        SecurityIntegrationTest.testProperties(registry);
        try {
            if (server==null) {
                server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
                server.setExecutor(serverExecutor);
                server.createContext("/internal/v1/investigations", exchange -> {
                    try {
                        calls.incrementAndGet();
                        receivedSecret.set(exchange.getRequestHeaders().getFirst("X-Internal-Service-Secret"));
                        JsonNode input=wire.readTree(exchange.getRequestBody());
                        received.set(input);
                        probe.run();
                        if (entered!=null) entered.countDown();
                        if (release!=null && !release.await(10,TimeUnit.SECONDS)) throw new IllegalStateException("Test gate timed out");
                        int code=status;
                        byte[] body=code==200 ? wire.writeValueAsBytes(response(input,corrupt)) : "{}".getBytes();
                        exchange.getResponseHeaders().set("Content-Type","application/json");
                        exchange.sendResponseHeaders(code,body.length);
                        exchange.getResponseBody().write(body);
                    } catch (Throwable failure) {
                        handlerError=failure;
                        try { exchange.sendResponseHeaders(500,-1); } catch (Exception ignored) {}
                    } finally { exchange.close(); }
                });
                server.start();
            }
        } catch (Exception e) { throw new IllegalStateException(e); }
        registry.add("app.ai.url",()->"http://127.0.0.1:"+server.getAddress().getPort());
        registry.add("app.ai.internal-secret",()->SECRET);
    }
    @AfterAll static void stop() { if(server!=null) server.stop(0); serverExecutor.shutdownNow(); }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired InvestigationRecovery recovery;
    private Actor analyst, manager;
    private String prefix;
    private JsonNode assigned;
    private UUID caseId;
    record Actor(String token, String id) {}

    @BeforeEach void setup() throws Exception {
        calls.set(0); received.set(null); receivedSecret.set(null); status=200; corrupt=false;
        entered=null; release=null; handlerError=null; probe=()->{};
        prefix="day07-"+UUID.randomUUID()+"-";
        analyst=login("analyst"); manager=login("manager");
        String order=jdbc.queryForObject("SELECT id::text FROM business.orders WHERE order_number='ED-DEMO-001'",String.class);
        JsonNode created=ok(analyst,"/api/cases",key("create"),
                Map.of("orderId",order,"category","DELAYED_SHIPMENT","description","Shipment has not arrived past promised date"),201);
        caseId=UUID.fromString(created.path("id").asText());
        assigned=ok(manager,route("assign"),key("assign"),
                Map.of("analystId",analyst.id(),"expectedVersion",created.path("version").asLong()),200);
    }
    @AfterEach void cleanup() {
        if (release!=null) release.countDown();
        jdbc.update("DELETE FROM business.idempotency_records WHERE request_key LIKE ?",prefix+"%");
        if (caseId!=null) {
            jdbc.update("DELETE FROM business.audit_logs WHERE case_id=?",caseId);
            jdbc.update("DELETE FROM business.approvals WHERE investigation_id IN (SELECT id FROM business.ai_investigations WHERE case_id=?)",caseId);
            jdbc.update("DELETE FROM business.ai_investigations WHERE case_id=?",caseId);
            jdbc.update("DELETE FROM business.exception_cases WHERE id=?",caseId);
        }
    }
    private Actor login(String role) throws Exception {
        String label=role.substring(0,1).toUpperCase(Locale.ROOT)+role.substring(1);
        var r=mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email",role+"@exceptiondesk.local",
                        "password","Fixture_"+label+"_Only_42")))).andExpect(status().isOk()).andReturn();
        var data=body(r);
        return new Actor(data.path("accessToken").asText(),data.path("user").path("id").asText());
    }
    private String key(String suffix) { return prefix+suffix; }
    private String route(String action) { return "/api/cases/"+caseId+"/"+action; }
    private JsonNode body(MvcResult r) throws Exception { return json.readTree(r.getResponse().getContentAsString()); }
    private MvcResult send(Actor a,String route,String key,Object payload) throws Exception {
        return mvc.perform(post(route).header("Authorization","Bearer "+a.token())
                .header("Idempotency-Key",key).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(payload))).andReturn();
    }
    private JsonNode ok(Actor a,String route,String key,Object payload,int expected) throws Exception {
        MvcResult r=send(a,route,key,payload);
        assertEquals(expected,r.getResponse().getStatus(),r.getResponse().getContentAsString());
        return body(r);
    }
    private Map<String,Object> startPayload(JsonNode c) { return Map.of("expectedVersion",c.path("version").asLong()); }
    private JsonNode investigate(String key,JsonNode c) throws Exception { return ok(analyst,route("investigate"),key,startPayload(c),200); }

    @Test void scopedSnapshotCommittedBeforeHttpAndSuccessReplayApproval() throws Exception {
        probe=()->{
            assertEquals("INVESTIGATING",jdbc.queryForObject("SELECT status FROM business.exception_cases WHERE id=?",String.class,caseId));
            assertEquals("RUNNING",jdbc.queryForObject("SELECT status FROM business.ai_investigations WHERE case_id=?",String.class,caseId));
        };
        JsonNode result=investigate(key("start"),assigned);
        assertNull(handlerError);
        assertEquals(SECRET,receivedSecret.get());
        JsonNode request=received.get();
        assertEquals(caseId.toString(),request.path("case_id").asText());
        assertEquals(assigned.path("orderId"),request.path("order_id"));
        assertEquals(request.path("order_id"),request.path("snapshot").path("order").path("id"));
        assertEquals("",request.path("snapshot").path("order").path("customerReference").asText());
        assertEquals("",request.path("snapshot").path("shipments").get(0).path("trackingNumber").asText());
        assertEquals(result.path("investigation").path("id"),request.path("investigation_id"));
        assertEquals("RECOMMENDATION_READY",result.path("caseData").path("status").asText());
        assertEquals("GROQ",result.path("investigation").path("provider").asText());
        assertEquals(4,result.path("investigation").path("evidence").path("trace").size());
        assertTrue(result.path("investigation").path("evidence").path("requires_human_approval").asBoolean());
        assertEquals(result,investigate(key("start"),assigned));
        assertEquals(1,calls.get());
        JsonNode pending=ok(analyst,route("submit"),key("submit"),Map.of("expectedVersion",
                result.path("caseData").path("version").asLong(),"investigationId",result.path("investigation").path("id").asText()),200);
        JsonNode approved=ok(manager,route("approve"),key("approve"),Map.of("expectedVersion",
                pending.path("caseData").path("version").asLong(),"investigationId",result.path("investigation").path("id").asText(),
                "reason","Reviewed supplied evidence"),200);
        assertEquals("RESOLVED",approved.path("caseData").path("status").asText());
        assertEquals(List.of("CASE_CREATED","CASE_ASSIGNED","INVESTIGATION_STARTED","INVESTIGATION_COMPLETED",
                "RECOMMENDATION_SUBMITTED","APPROVAL_GRANTED"),jdbc.queryForList(
                "SELECT action FROM business.audit_logs WHERE case_id=? ORDER BY id",String.class,caseId));
    }
    @Test void mismatchedResponseIsPersistedAsFailure() throws Exception {
        corrupt=true;
        JsonNode result=investigate(key("start"),assigned);
        assertEquals("INVESTIGATION_FAILED",result.path("caseData").path("status").asText());
        assertEquals("AI_RESPONSE_INVALID",result.path("investigation").path("errorCode").asText());
        assertTrue(result.path("investigation").path("recommendation").isNull());
        assertEquals(result,investigate(key("start"),assigned));
        assertEquals(1,calls.get());
    }
    @Test void providerFailureCanRetryOnlyWithFreshKeyAndVersion() throws Exception {
        status=503;
        JsonNode failure=investigate(key("start"),assigned);
        assertEquals("AI_UNAVAILABLE",failure.path("investigation").path("errorCode").asText());
        assertEquals(failure,investigate(key("start"),assigned));
        assertEquals(1,calls.get());
        status=200;
        JsonNode retry=investigate(key("retry"),failure.path("caseData"));
        assertEquals(2,retry.path("investigation").path("attempt").asInt());
        assertEquals("SUCCEEDED",retry.path("investigation").path("status").asText());
        assertEquals(2,calls.get());
    }
    @Test void concurrentRequestDoesNotRepeatRemoteCall() throws Exception {
        entered=new CountDownLatch(1); release=new CountDownLatch(1);
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            Future<JsonNode> running=executor.submit(()->investigate(key("start"),assigned));
            try {
                assertTrue(entered.await(10,TimeUnit.SECONDS));
                assertEquals(409,send(analyst,route("investigate"),key("start"),startPayload(assigned)).getResponse().getStatus());
                assertEquals(409,send(analyst,route("investigate"),key("other"),startPayload(assigned)).getResponse().getStatus());
                assertEquals(1,calls.get());
            } finally { release.countDown(); }
            JsonNode result=running.get(10,TimeUnit.SECONDS);
            assertEquals(result,investigate(key("start"),assigned));
        }
    }
    @Test void expiredAttemptRecoversAndLateRemoteResultCannotOverwriteIt() throws Exception {
        entered=new CountDownLatch(1); release=new CountDownLatch(1);
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            Future<JsonNode> running=executor.submit(()->investigate(key("start"),assigned));
            try {
                assertTrue(entered.await(10,TimeUnit.SECONDS));
                jdbc.update("UPDATE business.ai_investigations SET lease_expires_at=now()-interval '1 second' WHERE case_id=?",caseId);
                recovery.recoverExpired();
                assertEquals("INVESTIGATION_FAILED",jdbc.queryForObject("SELECT status FROM business.exception_cases WHERE id=?",String.class,caseId));
            } finally { release.countDown(); }
            JsonNode outcome=running.get(10,TimeUnit.SECONDS);
            assertEquals("AI_ATTEMPT_EXPIRED",outcome.path("investigation").path("errorCode").asText());
            assertEquals(outcome,investigate(key("start"),assigned));
            assertEquals(1,calls.get());
        }
    }
    @Test void managerCannotInvokeRemoteAi() throws Exception {
        assertEquals(403,send(manager,route("investigate"),key("start"),startPayload(assigned)).getResponse().getStatus());
        assertEquals(0,calls.get());
    }

    private static ObjectNode response(JsonNode input,boolean corrupt) {
        var r=wire.createObjectNode();
        for(String k:List.of("investigation_id","case_id","order_id","category")) r.set(k,input.get(k));
        if(corrupt) r.put("order_id",UUID.randomUUID().toString());
        r.put("provider","groq");r.put("model","fixture-model");r.put("requires_human_approval",true);
        var classification=r.putObject("classification");
        classification.put("category",input.path("category").asText());classification.put("summary","Synthetic complaint");
        classification.putArray("selected_tools").add("order").add("shipments").add("shipment_events");
        var snapshot=input.path("snapshot"); var shipment=snapshot.path("shipments").get(0);
        var e=r.putObject("evidence");e.put("snapshot_source","SUPPLIED_SNAPSHOT");
        e.putArray("executed_tools").add("order").add("shipments").add("shipment_events");
        var facts=e.putArray("facts");
        facts.addObject().put("evidence_id","E1").put("tool","order").put("source_id",input.path("order_id").asText()).put("summary","Order record.");
        facts.addObject().put("evidence_id","E2").put("tool","shipments").put("source_id",shipment.path("id").asText()).put("summary","Shipment record.");
        facts.addObject().put("evidence_id","E3").put("tool","shipment_events").put("source_id",shipment.path("events").get(shipment.path("events").size()-1).path("id").asText()).put("summary","Tracking record.");
        e.putArray("blockers");e.putArray("findings").add("Overdue.");e.putArray("missing_information");
        e.put("as_of",java.time.Instant.now().toString());
        e.putArray("supporting_groups").addArray().add("E2").add("E3");
        String chunk=UUID.randomUUID().toString();
        r.putArray("policies").addObject().put("chunk_id",chunk).put("policy_id",UUID.randomUUID().toString())
                .put("category",input.path("category").asText()).put("policy_version",1).put("policy_code","FIXTURE_POLICY").put("text","Check carrier.");
        var rec=r.putObject("recommendation");rec.put("action","CHECK_CARRIER_STATUS");rec.put("source","GROQ");
        rec.put("summary","Check carrier.");rec.put("rationale","Review tracking.");
        rec.putArray("evidence_ids").add("E2").add("E3");rec.putArray("policy_chunk_ids").add(chunk);rec.putArray("missing_information");
        r.putArray("guardrail_reasons");
        var trace=r.putArray("trace");
        for(String name:List.of("classification","order_investigation","policy_retrieval","resolution"))
            trace.addObject().put("agent",name).put("status","COMPLETED").put("duration_ms",1)
                    .put("llm_calls",name.equals("classification")||name.equals("resolution")?1:0);
        r.put("llm_calls",2);
        return r;
    }
}
