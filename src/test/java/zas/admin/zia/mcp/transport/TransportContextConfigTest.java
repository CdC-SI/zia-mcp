package zas.admin.zia.mcp.transport;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.servlet.function.ServerRequest;
import zas.admin.zia.mcp.observability.CorrelationIdFilter;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TransportContextConfigTest {

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    private static ServerRequest request(MockHttpServletRequest servletRequest) {
        return ServerRequest.create(servletRequest, List.of());
    }

    @Test
    void extract_readsBlueLanguageAndCorrelationHeaders() {
        var servletRequest = new MockHttpServletRequest("POST", "/zia-mcp/mcp");
        servletRequest.addHeader("Blue", "Bearer jwt");
        servletRequest.addHeader("Accept-Language", "de-CH");
        servletRequest.addHeader(CorrelationIdFilter.HEADER, "abc-123");

        var credentials = RequestCredentials.from(TransportContextConfig.extract(request(servletRequest)));

        assertThat(credentials).isEqualTo(new RequestCredentials("Bearer jwt", "de", "abc-123"));
    }

    @Test
    void extract_fallsBackOnTheCorrelationIdOfTheRequestFilter() {
        MDC.put(CorrelationIdFilter.MDC_KEY, "generated-id");

        var credentials = RequestCredentials.from(
                TransportContextConfig.extract(request(new MockHttpServletRequest("POST", "/zia-mcp/mcp"))));

        assertThat(credentials).isEqualTo(new RequestCredentials(null, "fr", "generated-id"));
    }

    @Test
    void extract_prefersTheCorrelationIdResolvedByTheRequestFilter() {
        // Filtre passé : en-tête invalide remplacé par un identifiant généré, renvoyé dans la réponse.
        MDC.put(CorrelationIdFilter.MDC_KEY, "generated-id");
        var servletRequest = new MockHttpServletRequest("POST", "/zia-mcp/mcp");
        servletRequest.addHeader(CorrelationIdFilter.HEADER, "bad id");

        var credentials = RequestCredentials.from(TransportContextConfig.extract(request(servletRequest)));

        assertThat(credentials.correlationId()).isEqualTo("generated-id");
    }

    @Test
    void customizer_registersTheExtractor() {
        assertThat(new TransportContextConfig().transportContextExtractor()).isNotNull();
    }
}
