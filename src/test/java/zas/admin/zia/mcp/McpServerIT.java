package zas.admin.zia.mcp;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.web.client.RestClient;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Serveur MCP démarré sur un port aléatoire et interrogé par un vrai client MCP (Streamable HTTP, sans état).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class McpServerIT {

    @LocalServerPort
    int port;

    static McpSyncClient client(int port) {
        var transport = HttpClientStreamableHttpTransport.builder("http://localhost:" + port)
                .endpoint("/zia-mcp/mcp")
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
}
