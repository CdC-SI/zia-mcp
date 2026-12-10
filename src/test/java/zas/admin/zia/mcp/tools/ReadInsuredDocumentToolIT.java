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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import zas.admin.zia.mcp.documents.TestPdfs;
import zas.admin.zia.mcp.gaime.DocumentTypeCatalog;
import zas.admin.zia.mcp.support.TestBlueTokens;
import zas.admin.zia.mcp.transport.RequestCredentials;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Parcours MCP de bout en bout de {@code read_insured_document} : vrai client MCP → zia-mcp → façade Gaime simulée
 * par un serveur HTTP embarqué (métadonnées et PDF). Sans client OCR configuré, la page numérisée est signalée
 * illisible.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ReadInsuredDocumentToolIT {

    private static final byte[] PDF = TestPdfs.pdf("Decision de rente\nMontant mensuel : 2150 CHF",
            TestPdfs.SCANNED);

    private static final HttpServer FACADE = startFacade();
    private static final List<Map<String, String>> FACADE_REQUESTS = new CopyOnWriteArrayList<>();

    @LocalServerPort
    int port;

    @Autowired
    DocumentTypeCatalog typeCatalog;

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
                        .header("X-Correlation-Id", "it-correlation-43"))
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
                    .filter(candidate -> candidate.name().equals(ReadInsuredDocumentTool.NAME))
                    .findFirst().orElseThrow();

            assertThat(tool.description()).contains("external_id", "list_insured_documents");
            assertThat(((Map<?, ?>) tool.inputSchema().get("properties")).keySet().toString())
                    .contains("externalId", "fromPage");
            assertThat(String.valueOf(tool.inputSchema().get("required"))).isEqualTo("[externalId]");
            assertThat(tool.annotations().readOnlyHint()).isTrue();
        }
    }

    @Test
    void readsTheDocumentPages_withTheUserToken() {
        // Libellés chargés par list_insured_documents, appelé avant la lecture.
        typeCatalog.labels(new RequestCredentials(bearer, "fr", null));
        FACADE_REQUESTS.clear();
        try (McpSyncClient client = client()) {
            CallToolResult result = client.callTool(new McpSchema.CallToolRequest(ReadInsuredDocumentTool.NAME,
                    Map.of("externalId", "d-2")));

            assertThat(result.isError()).isNotEqualTo(Boolean.TRUE);
            assertThat(text(result))
                    .contains("<insured_document external_id=\"d-2\" type=\"Décision de rente\" type_code=\"DEC\"",
                            "total_pages=\"2\" pages=\"1-2\"",
                            "<page number=\"1\">\nDecision de rente\nMontant mensuel : 2150 CHF\n</page>",
                            "<page number=\"2\" unreadable=\"true\">page numérisée : OCR non disponible</page>");
        }
        assertThat(FACADE_REQUESTS).extracting(request -> request.get("path")).contains(
                "/gaime-facade/api/documents/d-2", "/gaime-facade/api/documents?externalId=d-2&pdf=true");
        assertThat(FACADE_REQUESTS).allSatisfy(request -> {
            assertThat(request.get("blue")).isEqualTo(bearer);
            assertThat(request.get("correlation")).isEqualTo("it-correlation-43");
        });
    }

    @Test
    void unknownDocument_isAToolError() {
        try (McpSyncClient client = client()) {
            CallToolResult result = client.callTool(new McpSchema.CallToolRequest(ReadInsuredDocumentTool.NAME,
                    Map.of("externalId", "inconnu", "fromPage", 1)));

            assertThat(result.isError()).isTrue();
            assertThat(text(result)).contains("Document introuvable");
        }
    }

    @Test
    void pdfEndpoint_returnsTheDocument_withTheUserToken() throws Exception {
        HttpResponse<byte[]> response = pdf("d-2", bearer);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/pdf");
        assertThat(response.body()).isEqualTo(PDF);
        assertThat(FACADE_REQUESTS).allSatisfy(request -> assertThat(request.get("blue")).isEqualTo(bearer));
    }

    @Test
    void pdfEndpoint_withoutToken_isUnauthorized_andUnknownDocument_isNotFound() throws Exception {
        assertThat(pdf("d-2", null).statusCode()).isEqualTo(401);
        assertThat(pdf("inconnu", bearer).statusCode()).isEqualTo(404);
    }

    private HttpResponse<byte[]> pdf(String externalId, String token) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/zia-mcp/api/documents/" + externalId + "/pdf"));
        if (token != null) {
            request.header("Blue", token);
        }
        try (HttpClient http = HttpClient.newHttpClient()) {
            return http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        }
    }

    private static HttpServer startFacade() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/gaime-facade/api/documents", ReadInsuredDocumentToolIT::handle);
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
        if (path.endsWith("/types")) {
            respond(exchange, 200, "application/json", """
                    [{"documentType":"DEC","labels":{"fr":"Décision de rente"}}]""".getBytes(StandardCharsets.UTF_8));
        } else if (path.endsWith("/api/documents/d-2")) {
            respond(exchange, 200, "application/json", ("""
                    {"externalId":"d-2","documentDate":"2025-03-14","nbPages":2,"documentType":"DEC",
                     "description":"Décision de rente","businessItem":"RENTES","deleted":false,
                     "filename":"d-2.pdf","contentLength":%d,"mimeType":"application/pdf"}""".formatted(PDF.length))
                    .getBytes(StandardCharsets.UTF_8));
        } else if (path.endsWith("externalId=d-2&pdf=true")) {
            respond(exchange, 200, "application/pdf", PDF);
        } else {
            respond(exchange, 404, "application/json", "{}".getBytes(StandardCharsets.UTF_8));
        }
    }

    private static void respond(HttpExchange exchange, int status, String contentType, byte[] body)
            throws IOException {
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }
}
