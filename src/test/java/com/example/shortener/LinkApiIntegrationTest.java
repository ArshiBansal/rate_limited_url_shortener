package com.example.shortener;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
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

import java.util.UUID;
import java.time.LocalDate;
import java.time.ZoneOffset;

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
        properties.add("app.api-key", () -> API_KEY);
        properties.add("app.rate-limit.max-requests", () -> "100");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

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
                        .content("{\"name\":\"integration-owner\"}"))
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
                        .content("{\"name\":\"rotated\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        JsonNode replacement = objectMapper.readTree(newKeyResponse);
        String replacementKey = replacement.get("apiKey").asText();

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(
                        "/api/v1/keys/" + owner.get("keyId").asText())
                        .header("Authorization", "Bearer " + replacementKey))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/links").header("Authorization", "Bearer " + originalKey))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/links").header("Authorization", "Bearer " + replacementKey))
                .andExpect(status().isOk());

        org.junit.jupiter.api.Assertions.assertFalse(ownerId.isBlank());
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
}
