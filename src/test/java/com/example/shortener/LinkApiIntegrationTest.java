package com.example.shortener;

import com.example.shortener.repository.AbuseReportRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@AutoConfigureMockMvc
class LinkApiIntegrationTest {
    private static final String API_KEY = "test-api-key";

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    static final GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @DynamicPropertySource
    static void configureServices(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
        properties.add("spring.data.redis.host", redis::getHost);
        properties.add("spring.data.redis.port", redis::getFirstMappedPort);
        properties.add("app.api-key.value", () -> API_KEY);
        properties.add("app.rate-limit.max-requests", () -> "100");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private AbuseReportRepository abuseReports;

    @Test
    void acceptsBearerSchemeCaseInsensitively() throws Exception {
        mockMvc.perform(get("/api/v1/links")
                        .header("Authorization", "bEaReR " + API_KEY))
                .andExpect(status().isOk());
    }

    @Test
    void redirectNeverMovesLastClickedAtBackward() throws Exception {
        String alias = "it-" + UUID.randomUUID().toString().substring(0, 8);
        String request = """
                {"originalUrl":"https://example.com/monotonic-click","customAlias":"%s"}
                """.formatted(alias);
        mockMvc.perform(post("/api/v1/links")
                        .header("Authorization", "Bearer " + API_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isCreated());

        Instant laterClick = Instant.now().plus(Duration.ofHours(1)).truncatedTo(ChronoUnit.MICROS);
        jdbcTemplate.update("UPDATE short_links SET last_clicked_at = ? WHERE alias = ?",
                Timestamp.from(laterClick), alias);

        mockMvc.perform(get("/" + alias)).andExpect(status().isFound());

        Timestamp persisted = jdbcTemplate.queryForObject(
                "SELECT last_clicked_at FROM short_links WHERE alias = ?",
                Timestamp.class,
                alias);
        assertEquals(laterClick, persisted.toInstant());
    }

    @Test
    void createsRedirectsAndRecordsAnalytics() throws Exception {
        String alias = "it-" + UUID.randomUUID().toString().substring(0, 8);
        String request = """
                {"originalUrl":"https://example.com/integration","customAlias":"%s"}
                """.formatted(alias);

        mockMvc.perform(post("/api/v1/links")
                        .header("Authorization", "Bearer " + API_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.alias").value(alias));

        mockMvc.perform(get("/" + alias))
                .andExpect(status().isFound())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Location", "https://example.com/integration"));

        mockMvc.perform(get("/" + alias))
                .andExpect(status().isFound());

        mockMvc.perform(get("/api/v1/links/" + alias + "/stats")
                        .header("Authorization", "Bearer " + API_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalClicks").value(2))
                .andExpect(jsonPath("$.clicksByDay[0].clicks").value(2));

        String from = LocalDate.now(ZoneOffset.UTC).minusDays(1).toString();
        String to = LocalDate.now(ZoneOffset.UTC).toString();
        mockMvc.perform(get("/api/v1/links/" + alias + "/stats")
                        .param("from", from)
                        .param("to", to)
                        .header("Authorization", "Bearer " + API_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.from").value(from))
                .andExpect(jsonPath("$.to").value(to))
                .andExpect(jsonPath("$.clicksByDay[0].clicks").value(2));

        mockMvc.perform(get("/api/v1/links/" + alias + "/stats.csv")
                        .param("from", from)
                        .param("to", to)
                        .header("Authorization", "Bearer " + API_KEY))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString(",2")));
    }

    @Test
    void protectsLinkManagementEndpointsWithApiKey() throws Exception {
        mockMvc.perform(get("/api/v1/links"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void ownerKeysAreIsolatedAndCanBeRotated() throws Exception {
        String ownerResponse = mockMvc.perform(post("/api/v1/users")
                        .header("Authorization", "Bearer " + API_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"integration-owner","scopes":["links:read","links:write","keys:manage"]}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        JsonNode owner = objectMapper.readTree(ownerResponse);
        String originalKey = owner.get("apiKey").asText();
        String ownerId = owner.get("ownerId").asText();
        String alias = "own-" + UUID.randomUUID().toString().substring(0, 8);

        mockMvc.perform(post("/api/v1/users")
                        .header("Authorization", "Bearer " + originalKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"not-an-admin\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/links")
                        .header("Authorization", "Bearer " + originalKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"originalUrl":"https://example.com/owned","customAlias":"%s"}
                                """.formatted(alias)))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/v1/links/" + alias).header("Authorization", "Bearer " + API_KEY))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/links/" + alias).header("Authorization", "Bearer " + originalKey))
                .andExpect(status().isOk());

        String newKeyResponse = mockMvc.perform(post("/api/v1/keys")
                        .header("Authorization", "Bearer " + originalKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"rotated","scopes":["links:read","links:write","keys:manage"]}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        JsonNode replacement = objectMapper.readTree(newKeyResponse);
        String replacementKey = replacement.get("apiKey").asText();
        org.junit.jupiter.api.Assertions.assertNotNull(replacement.get("expiresAt"));
        org.junit.jupiter.api.Assertions.assertEquals(3, replacement.get("scopes").size());

        mockMvc.perform(get("/api/v1/keys").header("Authorization", "Bearer " + replacementKey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].lastUsedAt").exists());
        mockMvc.perform(get("/api/v1/keys/audit").header("Authorization", "Bearer " + replacementKey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(
                        "/api/v1/keys/" + owner.get("keyId").asText())
                        .header("Authorization", "Bearer " + replacementKey))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/keys/audit").header("Authorization", "Bearer " + replacementKey))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].eventType").value("REVOKED"));
        mockMvc.perform(get("/api/v1/links").header("Authorization", "Bearer " + originalKey))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/links").header("Authorization", "Bearer " + replacementKey))
                .andExpect(status().isOk());
        jdbcTemplate.update(
                "UPDATE api_keys SET expires_at = CURRENT_TIMESTAMP - INTERVAL '1 second' WHERE id = ?",
                replacement.get("keyId").asText());
        mockMvc.perform(get("/api/v1/links").header("Authorization", "Bearer " + replacementKey))
                .andExpect(status().isUnauthorized());

        org.junit.jupiter.api.Assertions.assertFalse(ownerId.isBlank());
    }

    @Test
    void defaultOwnerKeyScopesExcludeKeyManagement() throws Exception {
        String ownerResponse = mockMvc.perform(post("/api/v1/users")
                        .header("Authorization", "Bearer " + API_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"limited-owner\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String ownerKey = objectMapper.readTree(ownerResponse).get("apiKey").asText();

        mockMvc.perform(get("/api/v1/keys").header("Authorization", "Bearer " + ownerKey))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/keys")
                        .header("Authorization", "Bearer " + ownerKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"not-allowed\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/links")
                        .header("Authorization", "Bearer " + ownerKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalUrl\":\"https://example.com/scoped\"}"))
                .andExpect(status().isCreated());
    }

    @Test
    void paginationUsesAliasAsStableSecondarySortKey() throws Exception {
        String aliasA = "tie-a-" + UUID.randomUUID().toString().substring(0, 8);
        String aliasB = "tie-b-" + UUID.randomUUID().toString().substring(0, 8);
        for (String alias : java.util.List.of(aliasA, aliasB)) {
            mockMvc.perform(post("/api/v1/links")
                            .header("Authorization", "Bearer " + API_KEY)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"originalUrl":"https://example.com/tie","customAlias":"%s"}
                                    """.formatted(alias)))
                    .andExpect(status().isCreated());
        }
        java.sql.Timestamp sameCreatedAt = java.sql.Timestamp.from(java.time.Instant.now().plusSeconds(60));
        jdbcTemplate.update("UPDATE short_links SET created_at = ? WHERE alias IN (?, ?)",
                sameCreatedAt, aliasA, aliasB);
        String expectedFirst = aliasA.compareTo(aliasB) < 0 ? aliasA : aliasB;

        mockMvc.perform(get("/api/v1/links")
                        .param("page", "0")
                        .param("size", "1")
                        .header("Authorization", "Bearer " + API_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].alias").value(expectedFirst));
    }

    @Test
    void explicitPurgeRemovesClickHistoryAndIdempotencyState() throws Exception {
        String idempotencyKey = "purge-" + UUID.randomUUID();
        String request = "{\"originalUrl\":\"https://example.com/purge\"}";
        String first = mockMvc.perform(post("/api/v1/links")
                        .header("Authorization", "Bearer " + API_KEY)
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String alias = objectMapper.readTree(first).get("alias").asText();

        mockMvc.perform(get("/" + alias)).andExpect(status().isFound());
        mockMvc.perform(get("/" + alias)).andExpect(status().isFound());
        mockMvc.perform(get("/api/v1/links/" + alias + "/stats")
                        .header("Authorization", "Bearer " + API_KEY))
                .andExpect(jsonPath("$.totalClicks").value(2));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/api/v1/links/" + alias + "/data")
                        .header("Authorization", "Bearer " + API_KEY))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/links/" + alias + "/stats")
                        .header("Authorization", "Bearer " + API_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalClicks").value(0))
                .andExpect(jsonPath("$.lastClickedAt").doesNotExist())
                .andExpect(jsonPath("$.clicksByDay").isEmpty());

        mockMvc.perform(post("/api/v1/links")
                        .header("Authorization", "Bearer " + API_KEY)
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.alias").value(org.hamcrest.Matchers.not(alias)));
    }

    @Test
    void publicAbuseReportsWaitForAdministratorReview() throws Exception {
        String ownerResponse = mockMvc.perform(post("/api/v1/users")
                        .header("Authorization", "Bearer " + API_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"reported-owner","scopes":["links:read","links:write","keys:manage"]}
                                """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String ownerKey = objectMapper.readTree(ownerResponse).get("apiKey").asText();
        String alias = "rep-" + UUID.randomUUID().toString().substring(0, 8);
        mockMvc.perform(post("/api/v1/links")
                        .header("Authorization", "Bearer " + ownerKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"originalUrl":"https://example.com/reported","customAlias":"%s"}
                                """.formatted(alias)))
                .andExpect(status().isCreated());

        String reportResponse = mockMvc.perform(post("/abuse/reports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"alias":"%s","reason":"Malicious destination"}
                                """.formatted(alias)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        long reportId = objectMapper.readTree(reportResponse).get("reportId").asLong();
        mockMvc.perform(get("/" + alias)).andExpect(status().isFound());

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/v1/admin/abuse-reports/" + reportId + "/disable")
                        .header("Authorization", "Bearer " + API_KEY))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/" + alias)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/admin/abuse-reports")
                        .header("Authorization", "Bearer " + API_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value("RESOLVED"))
                .andExpect(jsonPath("$.content[0].resolution").value("ADMIN_DISABLED"));

        mockMvc.perform(post("/abuse/reports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"alias":"%s","reason":"Second review"}
                                """.formatted(alias)))
                .andExpect(status().isAccepted());
        String secondReportResponse = mockMvc.perform(get("/api/v1/admin/abuse-reports")
                        .header("Authorization", "Bearer " + API_KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        long secondReportId = objectMapper.readTree(secondReportResponse)
                .get("content").get(0).get("reportId").asLong();
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/v1/admin/abuse-reports/" + secondReportId + "/reactivate")
                        .header("Authorization", "Bearer " + API_KEY))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/" + alias)).andExpect(status().isFound());

        mockMvc.perform(post("/abuse/reports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"alias":"%s","reason":"Dismissed review"}
                                """.formatted(alias)))
                .andExpect(status().isAccepted());
        String thirdReportResponse = mockMvc.perform(get("/api/v1/admin/abuse-reports")
                        .header("Authorization", "Bearer " + API_KEY))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        long thirdReportId = objectMapper.readTree(thirdReportResponse)
                .get("content").get(0).get("reportId").asLong();
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/v1/admin/abuse-reports/" + thirdReportId + "/dismiss")
                        .header("Authorization", "Bearer " + API_KEY))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/" + alias)).andExpect(status().isFound());

        String ownerAlias = "own-" + UUID.randomUUID().toString().substring(0, 8);
        mockMvc.perform(post("/api/v1/links")
                        .header("Authorization", "Bearer " + ownerKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"originalUrl":"https://example.com/owner-reactivation","customAlias":"%s"}
                                """.formatted(ownerAlias)))
                .andExpect(status().isCreated());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/abuse/reports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"alias":"%s","reason":"Owner reactivation review"}
                                """.formatted(ownerAlias)))
                .andExpect(status().isAccepted());
        String ownerReportResponse = mockMvc.perform(get("/api/v1/admin/abuse-reports")
                        .header("Authorization", "Bearer " + API_KEY))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        long ownerReportId = objectMapper.readTree(ownerReportResponse)
                .get("content").get(0).get("reportId").asLong();
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/v1/admin/abuse-reports/" + ownerReportId + "/disable")
                        .header("Authorization", "Bearer " + API_KEY))
                .andExpect(status().isNoContent());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/v1/links/" + ownerAlias + "/reactivate")
                        .header("Authorization", "Bearer " + ownerKey))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/" + ownerAlias)).andExpect(status().isFound());
    }

    @Test
    void abuseReportRetentionDeletesResolvedReportsButPreservesPendingReports() throws Exception {
        String resolvedAlias = "old-" + UUID.randomUUID().toString().substring(0, 8);
        String pendingAlias = "new-" + UUID.randomUUID().toString().substring(0, 8);
        createLink(resolvedAlias);
        createLink(pendingAlias);

        long resolvedReportId = submitAbuseReport(resolvedAlias);
        long pendingReportId = submitAbuseReport(pendingAlias);
        mockMvc.perform(post("/api/v1/admin/abuse-reports/" + resolvedReportId + "/reactivate")
                        .header("Authorization", "Bearer " + API_KEY))
                .andExpect(status().isNoContent());
        jdbcTemplate.update(
                "UPDATE abuse_reports SET resolved_at = ? WHERE id = ?",
                Timestamp.from(Instant.now().minus(Duration.ofDays(30))),
                resolvedReportId);

        assertEquals(1, abuseReports.deleteResolvedBefore(Instant.now().minus(Duration.ofDays(1))));

        assertFalse(abuseReports.existsById(resolvedReportId));
        assertEquals("PENDING", abuseReports.findById(pendingReportId).orElseThrow().getStatus());
    }

    @Test
    void idempotentAndBulkCreationWorkThroughTheApi() throws Exception {
        String idempotencyKey = "api-" + UUID.randomUUID();
        String request = "{\"originalUrl\":\"https://example.com/retry\"}";

        String first = mockMvc.perform(post("/api/v1/links")
                        .header("Authorization", "Bearer " + API_KEY)
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String alias = objectMapper.readTree(first).get("alias").asText();

        mockMvc.perform(post("/api/v1/links")
                        .header("Authorization", "Bearer " + API_KEY)
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.alias").value(alias));

        mockMvc.perform(post("/api/v1/links")
                        .header("Authorization", "Bearer " + API_KEY)
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"originalUrl\":\"https://example.com/different\"}"))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/v1/links/bulk")
                        .header("Authorization", "Bearer " + API_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"links":[
                                  {"originalUrl":"https://example.com/bulk-a"},
                                  {"originalUrl":"https://example.com/bulk-b"}
                                ]}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.length()").value(2));
    }

    private void createLink(String alias) throws Exception {
        mockMvc.perform(post("/api/v1/links")
                        .header("Authorization", "Bearer " + API_KEY)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"originalUrl":"https://example.com/retention","customAlias":"%s"}
                                """.formatted(alias)))
                .andExpect(status().isCreated());
    }

    private long submitAbuseReport(String alias) throws Exception {
        String response = mockMvc.perform(post("/abuse/reports")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"alias":"%s","reason":"Retention test"}
                                """.formatted(alias)))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response).get("reportId").asLong();
    }
}
