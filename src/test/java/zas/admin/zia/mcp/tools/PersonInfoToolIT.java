package zas.admin.zia.mcp.tools;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import zas.admin.zia.mcp.support.TestBlueTokens;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Parcours MCP de bout en bout de {@code get_person_info} (bouchon à données fictives). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PersonInfoToolIT {

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add(TestBlueTokens.PUBLIC_KEY_PROPERTY, TestBlueTokens::publicKey);
    }

    private McpSyncClient client() {
        var transport = HttpClientStreamableHttpTransport.builder("http://localhost:" + port)
                .endpoint("/zia-mcp/mcp")
                .httpRequestCustomizer((request, method, uri, body, context) ->
                        request.header("Blue", TestBlueTokens.bearer()))
                .build();
        McpSyncClient client = McpClient.sync(transport).requestTimeout(Duration.ofSeconds(10)).build();
        client.initialize();
        return client;
    }

    @Test
    void toolIsListed_andReturnsAFictitiousPerson() {
        try (McpSyncClient client = client()) {
            McpSchema.Tool tool = client.listTools().tools().stream()
                    .filter(candidate -> candidate.name().equals(PersonInfoTool.NAME))
                    .findFirst().orElseThrow();
            assertThat(tool.description()).contains("NAVS", "FICTIVES");
            assertThat(String.valueOf(tool.inputSchema().get("required"))).isEqualTo("[navs]");
            assertThat(tool.annotations().readOnlyHint()).isTrue();

            CallToolResult result = client.callTool(new McpSchema.CallToolRequest(PersonInfoTool.NAME,
                    Map.of("navs", "756.1234.5678.97")));

            assertThat(result.isError()).isNotEqualTo(Boolean.TRUE);
            assertThat(((TextContent) result.content().getFirst()).text())
                    .startsWith("<person navs=\"756.1234.5678.97\" fictitious=\"true\">")
                    .contains("<reading_note>Données fictives");
            assertThat(String.valueOf(result.structuredContent()))
                    .contains("navs=756.1234.5678.97", "fictitious=true");
        }
    }
}