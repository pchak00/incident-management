package com.incidentplatform.api;

import com.incidentplatform.Entity.EngineerRole;
import com.incidentplatform.Repository.AuthenticationAccountRepository;
import com.incidentplatform.Repository.EngineerRepository;
import com.incidentplatform.Repository.ServiceRepository;
import com.incidentplatform.application.incident.IncidentCaller;
import com.incidentplatform.support.PostgresTestConfiguration;
import com.incidentplatform.support.TestAccounts;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.CookieManager;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("local-management")
@Import({PostgresTestConfiguration.class, TestAccounts.class})
class ManagementApiTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String SERVICE = """
            {"serviceName":"Payments","serviceUrl":"https://example.com/health"}
            """;
    private static final String ENGINEER = """
            {"engineerName":"Alex","engineerPosition":"Engineer","email":"  ALEX@Example.Com  "}
            """;

    @LocalServerPort int port;
    @Autowired ServiceRepository services;
    @Autowired EngineerRepository engineers;
    @Autowired ApplicationContext context;
    @Autowired TestAccounts.Fixtures fixtures;
    @Autowired AuthenticationAccountRepository accounts;
    private HttpClient client;
    private JsonNode token;

    @BeforeEach
    void loginAdministrator() throws Exception {
        var admin = fixtures.create("Admin", EngineerRole.ADMIN);
        client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
        var initial = csrf(client);
        var request = HttpRequest.newBuilder(uri("/api/auth/login"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header(initial.get("headerName").asString(), initial.get("token").asString())
                .POST(HttpRequest.BodyPublishers.ofString("email=" + URLEncoder.encode(admin.email(), StandardCharsets.UTF_8)
                        + "&password=" + URLEncoder.encode(admin.password(), StandardCharsets.UTF_8))).build();
        assertThat(client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(204);
        token = csrf(client);
    }

    @AfterEach
    void cleanUp() {
        client.close();
        services.deleteAll();
        accounts.deleteAll();
        engineers.deleteAll();
    }

    @Test
    void servesTheCompleteServiceManagementWorkflow() throws Exception {
        var created = send("POST", "/api/services", SERVICE);
        var body = expect(created, 201);
        long id = body.get("id").asLong();
        String path = "/api/services/" + id;
        assertThat(created.headers().firstValue("Location")).contains(path);
        assertThat(body.get("serviceName").asString()).isEqualTo("Payments");
        assertThat(body.get("serviceUrl").asString()).isEqualTo("https://example.com/health");
        assertThat(body.get("checkIntervalSeconds").asInt()).isEqualTo(30);
        assertThat(body.get("status").asString()).isEqualTo("UNKNOWN");
        assertThat(body.get("consecutiveFailures").asInt()).isZero();
        assertThat(body.get("active").asBoolean()).isTrue();
        assertThat(expect(send("GET", path, null), 200)).isEqualTo(body);

        var custom = expect(send("POST", "/api/services", """
                {"serviceName":"Catalog","serviceUrl":"https://example.org","checkIntervalSeconds":90}
                """), 201);
        assertThat(custom.get("checkIntervalSeconds").asInt()).isEqualTo(90);

        var patched = expect(send("PATCH", path, """
                {"serviceName":"Checkout","checkIntervalSeconds":45}
                """), 200);
        assertThat(patched.get("serviceName").asString()).isEqualTo("Checkout");
        assertThat(patched.get("checkIntervalSeconds").asInt()).isEqualTo(45);
        assertThat(patched.get("serviceUrl")).isEqualTo(body.get("serviceUrl"));
        assertThat(expect(send("PATCH", path, "{}"), 200)).isEqualTo(patched);

        assertThat(expect(send("POST", path + "/deactivate", null), 200).get("active").asBoolean()).isFalse();
        assertThat(expect(send("POST", path + "/deactivate", null), 200).get("active").asBoolean()).isFalse();
        var page = expect(send("GET", "/api/services?page=0&size=1&sort=id,desc&active=false&status=UNKNOWN", null), 200);
        assertThat(page.get("items").get(0).get("id").asLong()).isEqualTo(id);
        assertThat(page.get("size").asInt()).isEqualTo(1);
        assertThat(page.get("page").asInt()).isZero();
        assertThat(page.get("totalElements").asLong()).isEqualTo(1);
        assertThat(page.get("totalPages").asInt()).isEqualTo(1);
        assertThat(expect(send("POST", path + "/activate", null), 200).get("active").asBoolean()).isTrue();
        assertThat(expect(send("POST", path + "/activate", null), 200).get("active").asBoolean()).isTrue();

        var descending = expect(send("GET", "/api/services?size=1&sort=id,desc", null), 200);
        assertThat(descending.get("items").get(0).get("id")).isEqualTo(custom.get("id"));
        assertThat(descending.get("totalElements").asInt()).isEqualTo(2);
    }

    @Test
    void rejectsInvalidServiceInputsAndMissingResources() throws Exception {
        var invalidFields = assertProblem(send("POST", "/api/services", """
                {"serviceName":" ","serviceUrl":"","checkIntervalSeconds":0}
                """), 400, "validation");
        assertThat(invalidFields.get("errors").size()).isEqualTo(3);
        assertProblem(send("POST", "/api/services", """
                {"serviceName":"Payments","serviceUrl":"ftp://example.com"}
                """), 400, "invalid-input");
        assertProblem(send("POST", "/api/services", """
                {"serviceName":42,"serviceUrl":"https://example.com/health"}
                """), 400, "malformed-json");
        assertProblem(send("POST", "/api/services", """
                {"serviceName":"Payments","serviceUrl":"https://example.com/health","checkIntervalSeconds":1.5}
                """), 400, "malformed-json");
        assertProblem(send("POST", "/api/services", "{"), 400, "malformed-json");

        long id = expect(send("POST", "/api/services", SERVICE), 201).get("id").asLong();
        String path = "/api/services/" + id;
        for (String field : List.of("serviceName", "serviceUrl", "checkIntervalSeconds")) {
            assertProblem(send("PATCH", path, "{\"" + field + "\":null}"), 400, "malformed-json");
        }
        assertProblem(send("PATCH", path, """
                {"serviceName":"Partial update","serviceUrl":"bad-url"}
                """), 400, "invalid-input");
        assertThat(expect(send("GET", path, null), 200).get("serviceName").asString()).isEqualTo("Payments");
        assertProblem(send("PATCH", path, """
                {"active":false}
                """), 400, "malformed-json");
        assertProblem(send("GET", "/api/services/999999", null), 404, "not-found");
        assertProblem(send("GET", "/api/services/0", null), 400, "validation");
        assertProblem(send("GET", "/api/services?size=101", null), 400, "validation");
        assertProblem(send("GET", "/api/services?status=INVALID", null), 400, "validation");
        assertProblem(send("GET", "/api/services?sort=status,asc", null), 400, "invalid-input");
    }

    @Test
    void servesEngineerRegistrationReadsAndRoleReplacement() throws Exception {
        var created = send("POST", "/api/engineers", ENGINEER);
        var body = expect(created, 201);
        String path = "/api/engineers/" + body.get("id").asLong();
        assertThat(created.headers().firstValue("Location")).contains(path);
        assertThat(body.get("email").asString()).isEqualTo("alex@example.com");
        assertThat(body.get("roles").size()).isZero();
        assertThat(body.get("engineerPosition").asString()).isEqualTo("Engineer");
        assertThat(expect(send("GET", path, null), 200)).isEqualTo(body);

        var updated = expect(send("PUT", path + "/roles", """
                {"roles":["ADMIN","RESPONDER"]}
                """), 200);
        assertThat(updated.get("roles").size()).isEqualTo(2);
        var page = expect(send("GET", "/api/engineers?sort=id,desc", null), 200);
        assertThat(page.get("size").asInt()).isEqualTo(20);
        assertThat(page.get("items").get(0)).isEqualTo(updated);
        var empty = expect(send("PUT", path + "/roles", """
                {"roles":[]}
                """), 200);
        assertThat(empty.get("roles").size()).isZero();
    }

    @Test
    void rejectsDuplicateEmailsInvalidRolesAndMissingEngineers() throws Exception {
        long id = expect(send("POST", "/api/engineers", ENGINEER), 201).get("id").asLong();
        assertProblem(send("POST", "/api/engineers", ENGINEER.replace("  ALEX@Example.Com  ", "alex@example.com")),
                409, "duplicate-email");
        assertProblem(send("POST", "/api/engineers", ENGINEER.replace("  ALEX@Example.Com  ", "bad")),
                400, "validation");
        String rolesPath = "/api/engineers/" + id + "/roles";
        for (String roles : List.of("[\"OWNER\"]", "[0]")) {
            assertProblem(send("PUT", rolesPath, "{\"roles\":" + roles + "}"), 400, "malformed-json");
        }
        assertProblem(send("PUT", rolesPath, "{\"roles\":[null]}"), 400, "validation");
        assertProblem(send("PUT", rolesPath, "{}"), 400, "validation");
        assertProblem(send("GET", "/api/engineers/999999", null), 404, "not-found");
        assertProblem(send("PUT", "/api/engineers/999999/roles", "{\"roles\":[]}"), 404, "not-found");
    }

    @Test
    void rejectsCrossOriginBrowserRequests() throws Exception {
        var request = HttpRequest.newBuilder(uri("/api/services"))
                .header("Origin", "https://other.example.org")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(SERVICE)).build();
        try (var client = HttpClient.newHttpClient()) {
            assertThat(client.send(request, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(403);
        }
        assertThat(services.count()).isZero();
    }

    @Test
    void incidentMutationsFailClosedForAnonymousClients() throws Exception {
        assertThat(context.getBeansOfType(IncidentCaller.class)).hasSize(1);
        try (var anonymous = HttpClient.newBuilder().cookieHandler(new CookieManager()).build()) {
            var csrfToken = csrf(anonymous);
            assertProblem(send(anonymous, csrfToken, "POST", "/api/incidents/1/acknowledge", null),
                    401, "unauthenticated");
            assertProblem(send(anonymous, csrfToken, "POST", "/api/incidents/1/assign",
                    "{\"actorId\":1,\"assigneeId\":1}"), 401, "unauthenticated");
            assertProblem(send(anonymous, csrfToken, "POST", "/api/incidents/1/resolve", null),
                    401, "unauthenticated");
            assertProblem(send(anonymous, csrfToken, "POST", "/api/incidents/1/report", "{\"content\":\"report\"}"),
                    401, "unauthenticated");
            assertProblem(send(anonymous, csrfToken, "PUT", "/api/incidents/1/report", "{\"content\":\"report\"}"),
                    401, "unauthenticated");
        }
    }

    private JsonNode csrf(HttpClient http) throws Exception {
        var request = HttpRequest.newBuilder(uri("/api/auth/csrf")).GET().build();
        return expect(http.send(request, HttpResponse.BodyHandlers.ofString()), 200);
    }

    private HttpResponse<String> send(String method, String path, String body) throws Exception {
        return send(client, token, method, path, body);
    }

    private HttpResponse<String> send(HttpClient http, JsonNode csrfToken, String method, String path, String body)
            throws Exception {
        var builder = HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(10));
        if (!method.equals("GET")) {
            builder.header(csrfToken.get("headerName").asString(), csrfToken.get("token").asString());
        }
        if (body != null) {
            builder.header("Content-Type", "application/json");
        }
        var request = builder.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body)).build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private JsonNode expect(HttpResponse<String> response, int status) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
        return JSON.readTree(response.body());
    }

    private JsonNode assertProblem(HttpResponse<String> response, int status, String type) {
        var body = expect(response, status);
        assertThat(response.headers().firstValue("Content-Type").orElseThrow()).startsWith("application/problem+json");
        assertThat(body.get("type").asString()).isEqualTo("urn:incident-management:problem:" + type);
        assertThat(body.get("status").asInt()).isEqualTo(status);
        assertThat(body.get("title").asString()).isNotBlank();
        assertThat(body.get("detail").asString()).isNotBlank();
        assertThat(body.get("instance").asString()).startsWith("/api/");
        return body;
    }
}
