package com.tradebotai;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Phase1FoundationIntegrationTest {

    @DynamicPropertySource
    static void registerPgProperties(DynamicPropertyRegistry registry) {
        String url = System.getenv().getOrDefault("TRADEBOT_TEST_DB_URL", "jdbc:postgresql://localhost:5432/tradebotai_test");
        String user = System.getenv().getOrDefault("TRADEBOT_TEST_DB_USER", "tradebotai");
        String pass = System.getenv().getOrDefault("TRADEBOT_TEST_DB_PASSWORD", "tradebotai_local_dev");
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.username", () -> user);
        registry.add("spring.datasource.password", () -> pass);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void schemaSeedAndSecurityFlowWorkEndToEnd() throws Exception {
        Integer slotCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM trading_slot", Integer.class);
        assertThat(slotCount).isEqualTo(3);

        Integer gateCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM owner_decision_gate", Integer.class);
        assertThat(gateCount).isEqualTo(15);

        // Unauthenticated protected health endpoint must return 401
        mockMvc.perform(get("/api/v1/health/system"))
                .andExpect(status().isUnauthorized());

        // Public health endpoint must return UP without exposing secrets
        mockMvc.perform(get("/api/v1/health/public"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        // Login with CSRF and access system health
        MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "testadmin",
                                "password", "TestOnlyPassword!2026"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("testadmin"))
                .andReturn();

        MockHttpSession session = (MockHttpSession) loginResult.getRequest().getSession(false);
        assertThat(session).isNotNull();

        mockMvc.perform(get("/api/v1/health/system").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.overallStatus").value("UP"))
                .andExpect(jsonPath("$.botEnabled").value(false))
                .andExpect(jsonPath("$.activeEnvironment").value("SPOT_TESTNET"))
                .andExpect(jsonPath("$.liveReady").value(false));

        // Update Build Strategy (must flush previous is_active=false before inserting new active row)
        mockMvc.perform(put("/api/v1/strategy")
                        .session(session)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"level1AmountUsdt\": 10}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.level1AmountUsdt").value(10))
                .andExpect(jsonPath("$.totalPrincipal40xUsdt").value(400));

        // Verify immutable audit log protection
        UUID corr = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO trade_event (event_type, environment, correlation_id, actor, message) VALUES (?, ?, ?, ?, ?)",
                "TEST_EVENT", "SPOT_TESTNET", corr, "SYSTEM", "Immutability check"
        );
        Long eventId = jdbcTemplate.queryForObject(
                "SELECT id FROM trade_event WHERE correlation_id = ?",
                Long.class,
                corr
        );
        assertThatThrownBy(() -> jdbcTemplate.update("DELETE FROM trade_event WHERE id = ?", eventId))
                .hasMessageContaining("immutable");
    }
}
