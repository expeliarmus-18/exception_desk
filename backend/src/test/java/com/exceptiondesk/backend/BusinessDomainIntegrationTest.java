package com.exceptiondesk.backend;

import com.exceptiondesk.backend.entity.Shipment;

import com.exceptiondesk.backend.seeder.DemoBusinessSeeder;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "app.demo.enabled=true",
        "app.demo.business-enabled=true",
        "app.demo.admin-password=Fixture_Admin_Only_42",
        "app.demo.analyst-password=Fixture_Analyst_Only_42",
        "app.demo.manager-password=Fixture_Manager_Only_42",
        "app.security.allowed-origins=http://localhost:5173"
})
@AutoConfigureMockMvc
@Transactional // Roll back every test's writes; startup fixtures remain in the separate test DB.
class BusinessDomainIntegrationTest {
    @DynamicPropertySource
    static void testProperties(DynamicPropertyRegistry registry) {
        SecurityIntegrationTest.testProperties(registry); // Same strict test DB guard, no real credentials committed.
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired DemoBusinessSeeder seeder;

    private record Actor(String token, UUID id) {}
    private Actor login(String role) throws Exception {
        String label = role.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + role.substring(1);
        return loginAs(role + "@exceptiondesk.local", "Fixture_" + label + "_Only_42");
    }
    private Actor loginAs(String email, String password) throws Exception {
        var response = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode data = json.readTree(response);
        return new Actor(data.get("accessToken").asText(), UUID.fromString(data.get("user").get("id").asText()));
    }
    private String bearer(Actor actor) { return "Bearer " + actor.token(); }
    private UUID orderId(String suffix) {
        return jdbc.queryForObject("SELECT id FROM business.orders WHERE order_number = ?", UUID.class, "ED-DEMO-" + suffix);
    }
    private String request(UUID order) throws Exception {
        return json.writeValueAsString(Map.of("orderId", order, "category", "DELAYED_SHIPMENT",
                "description", "Customer reports shipment is late."));
    }
    private JsonNode create(Actor actor, UUID order) throws Exception {
        var response = mvc.perform(post("/api/cases").header("Idempotency-Key", UUID.randomUUID().toString()).header("Authorization", bearer(actor))
                        .contentType(MediaType.APPLICATION_JSON).content(request(order)))
                .andExpect(status().isCreated()).andReturn().getResponse();
        JsonNode result = json.readTree(response.getContentAsString());
        assertEquals("/api/cases/" + result.get("id").asText(), response.getHeader("Location"));
        return result;
    }

    @Test void migrationAndIdempotentSyntheticData() {
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM business.flyway_schema_history WHERE version='2' AND success", Integer.class));
        Long orders = jdbc.queryForObject("SELECT count(*) FROM business.orders", Long.class);
        Long events = jdbc.queryForObject("SELECT count(*) FROM business.shipment_events", Long.class);
        seeder.run(null);
        assertEquals(orders, jdbc.queryForObject("SELECT count(*) FROM business.orders", Long.class));
        assertEquals(events, jdbc.queryForObject("SELECT count(*) FROM business.shipment_events", Long.class));
        assertNotNull(orderId("001"));
        assertNotNull(orderId("002"));
        assertNotNull(orderId("003"));
    }

    @Test void allRolesReadOrdersAndAnonymousCannot() throws Exception {
        mvc.perform(get("/api/orders")).andExpect(status().isUnauthorized());
        for (String role : new String[]{"admin","analyst","manager"}) {
            Actor actor = login(role);
            mvc.perform(get("/api/orders").header("Authorization", bearer(actor)).param("size","2"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(2))
                    .andExpect(jsonPath("$.size").value(2));
        }
    }

    @Test void detailContainsItemsShipmentEvidenceAndChronologicalEvents() throws Exception {
        var actor = login("analyst");
        mvc.perform(get("/api/orders/{id}", orderId("002")).header("Authorization", bearer(actor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.order.orderNumber").value("ED-DEMO-002"))
                .andExpect(jsonPath("$.items[0].sku").value("SKU-KEYBOARD"))
                .andExpect(jsonPath("$.shipments[0].status").value("DELIVERED"))
                .andExpect(jsonPath("$.shipments[0].deliveryEvidence").isString())
                .andExpect(jsonPath("$.shipments[0].events[0].eventType").value("PENDING"))
                .andExpect(jsonPath("$.shipments[0].events[2].eventType").value("DELIVERED"))
                .andExpect(jsonPath("$.totalAmount").value(3499.0));
    }

    @Test void paginationAndMissingResourcesReturnExpectedErrors() throws Exception {
        Actor actor = login("analyst");
        mvc.perform(get("/api/orders").param("size","101").header("Authorization", bearer(actor)))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/cases").param("page","-1").header("Authorization", bearer(actor)))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/orders/{id}",UUID.randomUUID()).header("Authorization", bearer(actor)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/cases/{id}",UUID.randomUUID()).header("Authorization", bearer(actor)))
                .andExpect(status().isNotFound());
    }

    @Test void analystCreatesOpenCaseAndServerControlsCreatorStatusAndAssignment() throws Exception {
        Actor analyst = login("analyst");
        var body = json.writeValueAsString(Map.of("orderId", orderId("001"), "category","DELAYED_SHIPMENT",
                "description","  Shipment is overdue.  ", "status","RESOLVED","createdBy",UUID.randomUUID(),
                "assignedTo",UUID.randomUUID()));
        var response = mvc.perform(post("/api/cases").header("Idempotency-Key", UUID.randomUUID().toString()).header("Authorization",bearer(analyst))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.description").value("Shipment is overdue."))
                .andExpect(jsonPath("$.createdBy").value(analyst.id().toString()))
                .andExpect(jsonPath("$.assignedTo").isEmpty())
                .andExpect(jsonPath("$.version").value(0)).andReturn().getResponse();
        UUID id = UUID.fromString(json.readTree(response.getContentAsString()).get("id").asText());
        assertEquals("OPEN", jdbc.queryForObject("SELECT status FROM business.exception_cases WHERE id=?", String.class,id));
        assertEquals(analyst.id(), jdbc.queryForObject("SELECT created_by FROM business.exception_cases WHERE id=?",UUID.class,id));
        mvc.perform(get("/api/cases/{id}",id).header("Authorization",bearer(analyst)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id.toString()));
    }

    @Test void caseCreationRejectsOtherRolesAndBadInput() throws Exception {
        String body = request(orderId("001"));
        mvc.perform(post("/api/cases").header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        for (String role : new String[]{"admin","manager"}) {
            mvc.perform(post("/api/cases").header("Idempotency-Key", UUID.randomUUID().toString()).header("Authorization",bearer(login(role)))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isForbidden());
        }
        Actor analyst = login("analyst");
        for (String invalid : new String[]{"{}", "{\"category\":\"UNSUPPORTED\"}",
                json.writeValueAsString(Map.of("orderId",orderId("001"),"category","DELAYED_SHIPMENT","description"," "))}) {
            mvc.perform(post("/api/cases").header("Idempotency-Key", UUID.randomUUID().toString()).header("Authorization",bearer(analyst))
                            .contentType(MediaType.APPLICATION_JSON).content(invalid))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(post("/api/cases").header("Idempotency-Key", UUID.randomUUID().toString()).header("Authorization",bearer(analyst))
                        .contentType(MediaType.APPLICATION_JSON).content(request(UUID.randomUUID())))
                .andExpect(status().isNotFound());
    }

    @Test void analystCaseVisibilityIsCreatorOrAssigneeAndManagersAdminsCanReview() throws Exception {
        Actor analyst = login("analyst");
        UUID otherId = UUID.randomUUID();
        String email = "other-" + otherId + "@example.test";
        jdbc.update("""
                INSERT INTO business.app_users(id,email,password_hash,role,active,created_at)
                SELECT ?, ?, password_hash, 'ANALYST', TRUE, now()
                FROM business.app_users WHERE id=?
                """, otherId,email,analyst.id());
        Actor other = loginAs(email,"Fixture_Analyst_Only_42");
        UUID caseId = UUID.fromString(create(other,orderId("001")).get("id").asText());
        mvc.perform(get("/api/cases/{id}",caseId).header("Authorization",bearer(analyst)))
                .andExpect(status().isNotFound());
        // Use isolated test fixture with no cases of its own for list filtering in either direction.
        UUID analystCase = UUID.fromString(create(analyst,orderId("003")).get("id").asText());
        mvc.perform(get("/api/cases").header("Authorization",bearer(other)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].id").value(caseId.toString()));
        for (String role : new String[]{"admin","manager"}) {
            mvc.perform(get("/api/cases/{id}",caseId).header("Authorization",bearer(login(role))))
                    .andExpect(status().isOk());
        }
        // Direct fixture update only: the real manager assignment endpoint arrives on Day 4.
        jdbc.update("UPDATE business.exception_cases SET assigned_to=? WHERE id=?",other.id(),analystCase);
        // Remove managed entities so JPA cannot reuse stale pre-update assignment values.
        entityManager.clear();
        mvc.perform(get("/api/cases/{id}",analystCase).header("Authorization",bearer(other)))
                .andExpect(status().isOk());
        mvc.perform(get("/api/cases").header("Authorization",bearer(other)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2));
    }
    @Autowired jakarta.persistence.EntityManager entityManager;

    @Test void databaseRejectsInvalidItemQuantity() {
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
                INSERT INTO business.order_items(id,order_id,sku,product_name,quantity,unit_price)
                VALUES (?,?,?,'Invalid fixture',0,1)
                """, UUID.randomUUID(),orderId("001"),"INVALID-"+UUID.randomUUID()));
    }

    @Test void databaseRejectsOrphanOrderItem() {
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
                INSERT INTO business.order_items(id,order_id,sku,product_name,quantity,unit_price)
                VALUES (?,?,?,'Invalid fixture',1,1)
                """, UUID.randomUUID(),UUID.randomUUID(),"INVALID-"+UUID.randomUUID()));
    }
}
