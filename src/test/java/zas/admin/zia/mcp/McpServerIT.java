package zas.admin.zia.mcp;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.ClassUtils;
import org.springframework.web.client.RestClient;
import zas.admin.zia.mcp.support.TestBlueTokens;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Serveur MCP démarré sur un port aléatoire et interrogé par un vrai client MCP (Streamable HTTP, sans état). Avec le
 * profil {@code internal}, le jeton Blue est réellement validé (clé de gateway de test).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class McpServerIT {

    static final String BLUE_GATEWAY_SECURITY_CONFIG = "ch.admin.zas.common.security.config.BlueGatewayJwtSecurityConfig";

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void gatewayPublicKey(DynamicPropertyRegistry registry) {
        registry.add(TestBlueTokens.PUBLIC_KEY_PROPERTY, TestBlueTokens::publicKey);
    }

    static boolean zasSecurityLibraryPresent() {
        return ClassUtils.isPresent(BLUE_GATEWAY_SECURITY_CONFIG, McpServerIT.class.getClassLoader());
    }

    /** Client MCP qui envoie un jeton Blue valide sur chaque requête. */
    static McpSyncClient client(int port) {
        var transport = HttpClientStreamableHttpTransport.builder("http://localhost:" + port)
                .endpoint("/zia-mcp/mcp")
                .httpRequestCustomizer((request, method, uri, body, context) ->
                        request.header("Blue", TestBlueTokens.bearer()))
                .build();
        return McpClient.sync(transport).requestTimeout(Duration.ofSeconds(10)).build();
    }

    @Test
    void initialize_announcesTheServerAndItsToolCapability() {
        try (McpSyncClient client = client(port)) {
            McpSchema.InitializeResult result = client.initialize();

            assertThat(result.serverInfo().name()).isEqualTo("zia-mcp");
            assertThat(result.capabilities().tools()).isNotNull();
            assertThat(result.instructions()).contains("jeton Blue");
            assertThat(client.listTools().tools()).isNotNull();
        }
    }

    @Test
    void health_isPublic() {
        String body = RestClient.create("http://localhost:" + port + "/zia-mcp")
                .get().uri("/actuator/health").retrieve().body(String.class);

        assertThat(body).contains("UP");
    }

    @Test
    @EnabledIf("zasSecurityLibraryPresent")
    void mcpRequestWithoutBlueToken_isUnauthorized() {
        HttpStatusCode status = RestClient.create("http://localhost:" + port + "/zia-mcp")
                .post().uri("/mcp")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM)
                .body("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}")
                .exchange((request, response) -> response.getStatusCode());

        assertThat(status).isEqualTo(HttpStatus.UNAUTHORIZED);
    }
}
