package zas.admin.zia.mcp.tools;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import zas.admin.zia.mcp.support.TestBlueTokens;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Parcours MCP de bout en bout de {@code list_insured_documents} : vrai client MCP → zia-mcp → façade Gaime simulée
 * par un serveur HTTP embarqué, qui vérifie la propagation du jeton Blue et de {@code X-Correlation-Id}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class InsuredDocumentsToolIT {

    private static final String NAVS = "7561234567897";
    private static final String FORBIDDEN_NAVS = "7569217076985";

    private static final HttpServer FACADE = startFacade();
    private static final List<Map<String, String>> FACADE_REQUESTS = new CopyOnWriteArrayList<>();

    @LocalServerPort
    int port;

    private String bearer;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add(TestBlueTokens.PUBLIC_KEY_PROPERTY, TestBlueTokens::publicKey);
        registry.add("zia.gaime.base-url",
                () -> "http://localhost:" + FACADE.getAddress().getPort() + "/gaime-facade");
    }

    @AfterAll
    static void stopFacade() {
        FACADE.stop(0);
    }

    @BeforeEach
    void setUp() {
        FACADE_REQUESTS.clear();
        bearer = TestBlueTokens.bearer();
    }

    private McpSyncClient client() {
        var transport = HttpClientStreamableHttpTransport.builder("http://localhost:" + port)
                .endpoint("/zia-mcp/mcp")
                .httpRequestCustomizer((request, method, uri, body, context) -> request
                        .header("Blue", bearer)
                        .header("Accept-Language", "de-CH,de;q=0.9")
                        .header("X-Correlation-Id", "it-correlation-42"))
                .build();
        McpSyncClient client = McpClient.sync(transport).requestTimeout(Duration.ofSeconds(10)).build();
        client.initialize();
        return client;
    }

    private static String text(CallToolResult result) {
        return ((TextContent) result.content().getFirst()).text();
    }

    @Test
    void toolIsListed_withItsArguments() {
        try (McpSyncClient client = client()) {
            McpSchema.Tool tool = client.listTools().tools().stream()
                    .filter(candidate -> candidate.name().equals(InsuredDocumentsTool.NAME))
                    .findFirst().orElseThrow();

            assertThat(tool.description()).contains("NAVS", "GED");
            assertThat(List.copyOf(((Map<?, ?>) tool.inputSchema().get("properties")).keySet()).toString())
                    .contains("navs", "documentType", "from", "to", "limit");
            assertThat(String.valueOf(tool.inputSchema().get("required"))).isEqualTo("[navs]");
            assertThat(tool.annotations().readOnlyHint()).isTrue();
        }
    }

    @Test
    void listsTheDocuments_withTheUserTokenLanguageAndCorrelation() {
        try (McpSyncClient client = client()) {
            CallToolResult result = client.callTool(new McpSchema.CallToolRequest(InsuredDocumentsTool.NAME,
                    Map.of("navs", "756.1234.5678.97", "limit", 10)));

            assertThat(result.isError()).isNotEqualTo(Boolean.TRUE);
            assertThat(text(result)).contains(
                    "<insured_documents navs=\"756.1234.5678.97\" total=\"2\" returned=\"2\" truncated=\"false\">",
                    "2025-03-14 | Rentenverfügung | DEC | Décision de rente | - | 4 | RENTES | d-2",
                    "2024-01-08 | Korrespondenz | COR | Courrier | - | 1 | RENTES | d-1");
            @SuppressWarnings("unchecked")
            Map<String, Object> structured = (Map<String, Object>) result.structuredContent();
            assertThat(structured)
                    .containsEntry("navs", "756.1234.5678.97")
                    .containsEntry("total", 2)
                    .containsEntry("truncated", false);
            assertThat(String.valueOf(result.structuredContent())).contains("externalId=d-2", "date=2025-03-14",
                    "type=Rentenverfügung", "typeCode=DEC", "pages=4");
        }
        assertThat(FACADE_REQUESTS).extracting(request -> request.get("path"))
                .containsExactlyInAnyOrder("/gaime-facade/api/documents?navs=" + NAVS, "/gaime-facade/api/documents/types");
        assertThat(FACADE_REQUESTS).allSatisfy(request -> {
            assertThat(request.get("blue")).isEqualTo(bearer);
            assertThat(request.get("correlation")).isEqualTo("it-correlation-42");
        });
    }

    @Test
    void invalidNavs_isAnArgumentError_withoutCallingTheFacade() {
        try (McpSyncClient client = client()) {
            CallToolResult result = client.callTool(new McpSchema.CallToolRequest(InsuredDocumentsTool.NAME,
                    Map.of("navs", "756.1234.5678.98")));

            assertThat(text(result)).startsWith("<error>NAVS invalide");
        }
        assertThat(FACADE_REQUESTS).isEmpty();
    }

    @Test
    void refusalOfTheFacade_isAToolError() {
        try (McpSyncClient client = client()) {
            CallToolResult result = client.callTool(new McpSchema.CallToolRequest(InsuredDocumentsTool.NAME,
                    Map.of("navs", FORBIDDEN_NAVS)));

            assertThat(result.isError()).isTrue();
            assertThat(text(result)).contains("droits");
        }
    }

    private static HttpServer startFacade() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/gaime-facade/api/documents", InsuredDocumentsToolIT::handle);
            server.start();
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().toString();
        FACADE_REQUESTS.add(Map.of(
                "path", path,
                "blue", String.valueOf(exchange.getRequestHeaders().getFirst("Blue")),
                "correlation", String.valueOf(exchange.getRequestHeaders().getFirst("X-Correlation-Id"))));
        if (path.endsWith("navs=" + FORBIDDEN_NAVS)) {
            respond(exchange, 403, "{\"message\":\"forbidden\"}");
        } else if (path.endsWith("/types")) {
            respond(exchange, 200, """
                    [{"documentType":"DEC","labels":{"fr":"Décision de rente","de":"Rentenverfügung"}},
                     {"documentType":"COR","labels":{"fr":"Correspondance","de":"Korrespondenz"}}]""");
        } else {
            respond(exchange, 200, """
                    [{"externalId":"d-1","documentDate":"2024-01-08","nbPages":1,"documentType":"COR",
                      "description":"Courrier","businessItem":"RENTES","deleted":false},
                     {"externalId":"d-2","documentDate":"2025-03-14","nbPages":4,"documentType":"DEC",
                      "description":"Décision de rente","businessItem":"RENTES","deleted":false},
                     {"externalId":"d-3","documentDate":"2025-04-01","nbPages":1,"documentType":"COR",
                      "description":"Doublon","businessItem":"RENTES","deleted":true}]""");
        }
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
