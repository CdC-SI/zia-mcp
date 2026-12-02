package zas.admin.zia.mcp.gaime;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import zas.admin.zia.mcp.navs.Navs;
import zas.admin.zia.mcp.observability.CorrelationIdFilter;
import zas.admin.zia.mcp.transport.RequestCredentials;

import java.io.IOException;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class GaimeFacadeClientTest {

    private static final String BASE_URL = "http://gaime.test/gaime-facade";
    private static final Navs NAVS = Navs.parse("756.1234.5678.97");
    private static final RequestCredentials CREDENTIALS = new RequestCredentials("Bearer jwt", "fr", "corr-1");

    private MockRestServiceServer server;
    private GaimeFacadeClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder()
                .baseUrl(BASE_URL)
                .requestInterceptor(CorrelationIdFilter.restClientInterceptor());
        server = MockRestServiceServer.bindTo(builder).build();
        client = new GaimeFacadeClient(builder.build());
        MDC.put(CorrelationIdFilter.MDC_KEY, "corr-1");
    }

    @AfterEach
    void tearDown() {
        MDC.clear();
    }

    @Test
    void findDocuments_sendsTheUserTokenAndCorrelation_andReadsTheDocuments() {
        server.expect(requestTo(BASE_URL + "/api/documents?navs=7561234567897"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Blue", "Bearer jwt"))
                .andExpect(header(CorrelationIdFilter.HEADER, "corr-1"))
                .andRespond(withSuccess("""
                        [{"externalId":"d1","documentDate":"2024-03-12","nbPages":3,"documentType":"DEC",
                          "externalType":null,"comment":"c","description":"d","businessItem":"RENTES",
                          "deleted":false,"filename":"d1.pdf","contentLength":12,"mimeType":"application/pdf"}]""",
                        MediaType.APPLICATION_JSON));

        var documents = client.findDocuments(NAVS, CREDENTIALS);

        assertThat(documents).containsExactly(new GaimeDocument("d1", LocalDate.of(2024, 3, 12), 3, "DEC", null,
                "c", "d", "RENTES", false));
        server.verify();
    }

    @Test
    void documentTypes_readsTheLabels() {
        server.expect(requestTo(BASE_URL + "/api/documents/types"))
                .andExpect(header("Blue", "Bearer jwt"))
                .andRespond(withSuccess("""
                        [{"documentType":"DEC","gedoDocumentType":"X","application":"GAIME",
                          "labels":{"fr":"Décision","de":"Verfügung","it":null}}]""", MediaType.APPLICATION_JSON));

        var types = client.documentTypes(CREDENTIALS);

        assertThat(types).hasSize(1);
        assertThat(types.getFirst().documentType()).isEqualTo("DEC");
        assertThat(types.getFirst().labels()).containsOnlyKeys("fr", "de");
    }

    @Test
    void emptyBody_givesAnEmptyList() {
        server.expect(requestTo(BASE_URL + "/api/documents/types")).andRespond(withSuccess());

        assertThat(client.documentTypes(CREDENTIALS)).isEmpty();
    }

    @Test
    void missingToken_failsWithoutCallingTheFacade() {
        assertThatThrownBy(() -> client.findDocuments(NAVS, new RequestCredentials(null, "fr", "c")))
                .isInstanceOfSatisfying(GaimeException.class,
                        e -> assertThat(e.kind()).isEqualTo(GaimeException.Kind.UNAUTHORIZED));
        server.verify();
    }

    @Test
    void unauthorized_isTyped() {
        server.expect(requestTo(BASE_URL + "/api/documents?navs=7561234567897"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertThatThrownBy(() -> client.findDocuments(NAVS, CREDENTIALS))
                .isInstanceOfSatisfying(GaimeException.class, e -> {
                    assertThat(e.kind()).isEqualTo(GaimeException.Kind.UNAUTHORIZED);
                    assertThat(e.getMessage()).contains("jeton");
                });
    }

    @Test
    void forbidden_isTyped() {
        server.expect(requestTo(BASE_URL + "/api/documents?navs=7561234567897"))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThatThrownBy(() -> client.findDocuments(NAVS, CREDENTIALS))
                .isInstanceOfSatisfying(GaimeException.class, e -> {
                    assertThat(e.kind()).isEqualTo(GaimeException.Kind.FORBIDDEN);
                    assertThat(e.getMessage()).contains("droits").doesNotContain("7561234567897");
                });
    }

    @Test
    void serverError_isUnavailable() {
        server.expect(requestTo(BASE_URL + "/api/documents?navs=7561234567897"))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY));

        assertThatThrownBy(() -> client.findDocuments(NAVS, CREDENTIALS))
                .isInstanceOfSatisfying(GaimeException.class,
                        e -> assertThat(e.kind()).isEqualTo(GaimeException.Kind.UNAVAILABLE));
    }

    @Test
    void networkFailure_isUnavailable() {
        server.expect(requestTo(BASE_URL + "/api/documents?navs=7561234567897"))
                .andRespond(withException(new IOException("connection refused")));

        assertThatThrownBy(() -> client.findDocuments(NAVS, CREDENTIALS))
                .isInstanceOfSatisfying(GaimeException.class, e -> {
                    assertThat(e.kind()).isEqualTo(GaimeException.Kind.UNAVAILABLE);
                    assertThat(e).hasCauseInstanceOf(ResourceAccessException.class);
                    assertThat(e.getMessage()).contains("injoignable");
                });
    }

    @Test
    void unreadableBody_isUnavailable() {
        server.expect(requestTo(BASE_URL + "/api/documents?navs=7561234567897"))
                .andRespond(withSuccess("{not json", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.findDocuments(NAVS, CREDENTIALS))
                .isInstanceOfSatisfying(GaimeException.class, e -> {
                    assertThat(e.kind()).isEqualTo(GaimeException.Kind.UNAVAILABLE);
                    assertThat(e.getMessage()).contains("inattendue");
                });
    }
}
