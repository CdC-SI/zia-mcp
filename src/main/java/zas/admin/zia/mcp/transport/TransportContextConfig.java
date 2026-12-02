package zas.admin.zia.mcp.transport;

import io.modelcontextprotocol.common.McpTransportContext;
import org.slf4j.MDC;
import org.springframework.ai.mcp.customizer.McpServerCustomizer;
import org.springframework.ai.mcp.server.webmvc.transport.WebMvcStatelessServerTransport;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.servlet.function.ServerRequest;
import zas.admin.zia.mcp.observability.CorrelationIdFilter;

/**
 * Place dans le contexte de transport MCP les en-têtes de la requête utiles aux outils ({@link RequestCredentials}) :
 * jeton Blue de l'utilisateur, langue et identifiant de corrélation.
 */
@Configuration
public class TransportContextConfig {

    @Bean
    McpServerCustomizer<WebMvcStatelessServerTransport.Builder> transportContextExtractor() {
        return builder -> builder.contextExtractor(TransportContextConfig::extract);
    }

    static McpTransportContext extract(ServerRequest request) {
        HttpHeaders headers = request.headers().asHttpHeaders();
        // Identifiant retenu par CorrelationIdFilter pour cette requête (même thread) : celui de l'en-tête s'il est
        // valide, sinon celui qu'il a généré et renvoyé dans la réponse. L'en-tête ne sert qu'en l'absence du filtre.
        String correlationId = MDC.get(CorrelationIdFilter.MDC_KEY);
        if (correlationId == null) {
            correlationId = headers.getFirst(CorrelationIdFilter.HEADER);
        }
        return new RequestCredentials(
                headers.getFirst(RequestCredentials.BLUE_HEADER),
                RequestCredentials.language(headers.getFirst(HttpHeaders.ACCEPT_LANGUAGE)),
                CorrelationIdFilter.resolve(correlationId))
                .toTransportContext();
    }
}
