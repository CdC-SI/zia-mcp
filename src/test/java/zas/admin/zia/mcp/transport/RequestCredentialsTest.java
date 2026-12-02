package zas.admin.zia.mcp.transport;

import io.modelcontextprotocol.common.McpTransportContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import zas.admin.zia.mcp.observability.CorrelationIdFilter;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RequestCredentialsTest {

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void language_picksTheFirstSupportedLanguage() {
        assertThat(RequestCredentials.language("de-CH,de;q=0.9,fr;q=0.8")).isEqualTo("de");
        assertThat(RequestCredentials.language("en-US, it_CH;q=0.5")).isEqualTo("it");
        assertThat(RequestCredentials.language("en")).isEqualTo("fr");
        assertThat(RequestCredentials.language(" ")).isEqualTo("fr");
        assertThat(RequestCredentials.language(null)).isEqualTo("fr");
    }

    @Test
    void language_honorsWeightsAndIgnoresMalformedValues() {
        assertThat(RequestCredentials.language("de;q=0,fr;q=1")).isEqualTo("fr");
        assertThat(RequestCredentials.language("fr;q=0.2,it;q=0.9")).isEqualTo("it");
        assertThat(RequestCredentials.language("de;q=0")).isEqualTo("fr");
        assertThat(RequestCredentials.language("*,de;q=0.5")).isEqualTo("de");
        assertThat(RequestCredentials.language(";")).isEqualTo("fr");
        assertThat(RequestCredentials.language("-")).isEqualTo("fr");
        assertThat(RequestCredentials.language("de;q=abc")).isEqualTo("fr");
    }

    @Test
    void transportContext_roundTrip() {
        var credentials = new RequestCredentials("Bearer jwt", "it", "abc-1");

        assertThat(RequestCredentials.from(credentials.toTransportContext())).isEqualTo(credentials);
    }

    @Test
    void from_appliesDefaultsWhenValuesAreMissingOrInvalid() {
        var fromEmpty = RequestCredentials.from(McpTransportContext.create(Map.of("zia.bearer", " ")));
        assertThat(fromEmpty.bearer()).isNull();
        assertThat(fromEmpty.language()).isEqualTo("fr");
        assertThat(fromEmpty.correlationId()).hasSize(36);

        var fromNull = RequestCredentials.from(null);
        assertThat(fromNull.bearer()).isNull();
        assertThat(fromNull.language()).isEqualTo("fr");

        var withoutOptionalValues = new RequestCredentials(null, null, null).toTransportContext();
        assertThat(withoutOptionalValues.get("zia.bearer")).isNull();
        assertThat(withoutOptionalValues.get("zia.language")).isEqualTo("fr");
    }

    @Test
    void withCorrelation_setsThenRestoresTheMdc() {
        var credentials = new RequestCredentials(null, "fr", "tool-call");

        String seen = credentials.withCorrelation(() -> MDC.get(CorrelationIdFilter.MDC_KEY));
        assertThat(seen).isEqualTo("tool-call");
        assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull();

        MDC.put(CorrelationIdFilter.MDC_KEY, "request");
        credentials.withCorrelation(() -> null);
        assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isEqualTo("request");
    }
}
