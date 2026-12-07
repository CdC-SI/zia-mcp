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

    @Test
    void document_readsTheDetails() {
        server.expect(requestTo(BASE_URL + "/api/documents/d%201"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Blue", CREDENTIALS.bearer()))
                .andRespond(withSuccess("""
                        {"externalId":"d 1","documentDate":"2024-03-12","nbPages":3,"documentType":"DEC",
                         "description":"d","businessItem":"RENTES","deleted":false,"filename":"d1.pdf",
                         "contentLength":12,"mimeType":"application/pdf","other":1}""", MediaType.APPLICATION_JSON));

        assertThat(client.document("d 1", CREDENTIALS)).isEqualTo(new GaimeDocumentDetails("d 1",
                LocalDate.of(2024, 3, 12), 3, "DEC", "d", "RENTES", false, "d1.pdf", 12L, "application/pdf"));
    }

    @Test
    void document_unknown_isNotFound_andEmptyBodyIsUnavailable() {
        server.expect(requestTo(BASE_URL + "/api/documents/d1")).andRespond(withStatus(HttpStatus.NOT_FOUND));
        server.expect(requestTo(BASE_URL + "/api/documents/d2")).andRespond(withSuccess());

        assertThatThrownBy(() -> client.document("d1", CREDENTIALS))
                .isInstanceOfSatisfying(GaimeException.class, e -> {
                    assertThat(e.kind()).isEqualTo(GaimeException.Kind.NOT_FOUND);
                    assertThat(e.getMessage()).isEqualTo(GaimeFacadeClient.DOCUMENT_NOT_FOUND);
                });
        assertThatThrownBy(() -> client.document("d2", CREDENTIALS))
                .isInstanceOfSatisfying(GaimeException.class,
                        e -> assertThat(e.kind()).isEqualTo(GaimeException.Kind.UNAVAILABLE));
    }

    @Test
    void findDocuments_notFound_staysAFacadeError() {
        server.expect(requestTo(BASE_URL + "/api/documents?navs=7561234567897"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatThrownBy(() -> client.findDocuments(NAVS, CREDENTIALS))
                .isInstanceOfSatisfying(GaimeException.class,
                        e -> assertThat(e.kind()).isEqualTo(GaimeException.Kind.UNAVAILABLE));
    }

    @Test
    void pdfContent_downloadsThePdf_orNothing() {
        server.expect(requestTo(BASE_URL + "/api/documents?externalId=d1&pdf=true"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Blue", CREDENTIALS.bearer()))
                .andRespond(withSuccess(new byte[]{1, 2, 3}, MediaType.APPLICATION_PDF));
        server.expect(requestTo(BASE_URL + "/api/documents?externalId=d1&pdf=true")).andRespond(withSuccess());

        assertThat(client.pdfContent("d1", 10, CREDENTIALS)).containsExactly(1, 2, 3);
        assertThat(client.pdfContent("d1", 10, CREDENTIALS)).isEmpty();
    }

    @Test
    void pdfContent_andRequestPdfDownload_encodeTheExternalId() {
        server.expect(requestTo(BASE_URL + "/api/documents?externalId=a%2Bb%7Bc%7D%20d&pdf=true"))
                .andRespond(withSuccess(new byte[]{1}, MediaType.APPLICATION_PDF));
        server.expect(requestTo(BASE_URL + "/api/documents/download-requests?externalId=a%2Bb%7Bc%7D%20d&pdf=true"))
                .andRespond(withSuccess("{\"taskId\":\"t1\"}", MediaType.APPLICATION_JSON));

        assertThat(client.pdfContent("a+b{c} d", 10, CREDENTIALS)).containsExactly(1);
        assertThat(client.requestPdfDownload("a+b{c} d", CREDENTIALS)).isEqualTo("t1");
    }

    @Test
    void content_stopsReadingBeyondTheLimit_andMapsErrorStatuses() {
        server.expect(requestTo(BASE_URL + "/api/documents?externalId=d1&pdf=true"))
                .andRespond(withSuccess(new byte[]{1, 2, 3, 4, 5}, MediaType.APPLICATION_PDF));
        server.expect(requestTo(BASE_URL + "/api/documents?externalId=d2&pdf=true"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        server.expect(requestTo(BASE_URL + "/api/documents/download-requests/t1/content"))
                .andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThat(client.pdfContent("d1", 2, CREDENTIALS)).containsExactly(1, 2, 3);
        assertThatThrownBy(() -> client.pdfContent("d2", 2, CREDENTIALS))
                .isInstanceOfSatisfying(GaimeException.class,
                        e -> assertThat(e.kind()).isEqualTo(GaimeException.Kind.NOT_FOUND));
        assertThatThrownBy(() -> client.downloadedContent("t1", 2, CREDENTIALS))
                .isInstanceOfSatisfying(GaimeException.class,
                        e -> assertThat(e.kind()).isEqualTo(GaimeException.Kind.FORBIDDEN));
    }

    @Test
    void requestPdfDownload_returnsTheTask() {
        server.expect(requestTo(BASE_URL + "/api/documents/download-requests?externalId=d1&pdf=true"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Blue", CREDENTIALS.bearer()))
                .andRespond(withSuccess("{\"taskId\":\"t1\",\"status\":\"PENDING\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE_URL + "/api/documents/download-requests?externalId=d2&pdf=true"))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        assertThat(client.requestPdfDownload("d1", CREDENTIALS)).isEqualTo("t1");
        assertThatThrownBy(() -> client.requestPdfDownload("d2", CREDENTIALS))
                .isInstanceOfSatisfying(GaimeException.class,
                        e -> assertThat(e.kind()).isEqualTo(GaimeException.Kind.UNAVAILABLE));
    }

    @Test
    void downloadTask_andContent_followThePreparation() {
        server.expect(requestTo(BASE_URL + "/api/documents/download-requests/t1"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"taskId\":\"t1\",\"status\":\"COMPLETED\",\"progress\":100}",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE_URL + "/api/documents/download-requests/t1/content"))
                .andRespond(withSuccess(new byte[]{4}, MediaType.APPLICATION_PDF));
        server.expect(requestTo(BASE_URL + "/api/documents/download-requests/t2"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(client.downloadTask("t1", CREDENTIALS).completed()).isTrue();
        assertThat(client.downloadedContent("t1", 10, CREDENTIALS)).containsExactly(4);
        assertThatThrownBy(() -> client.downloadTask("t2", CREDENTIALS))
                .isInstanceOfSatisfying(GaimeException.class, e -> {
                    assertThat(e.kind()).isEqualTo(GaimeException.Kind.NOT_FOUND);
                    assertThat(e.getMessage()).isEqualTo(GaimeFacadeClient.TASK_NOT_FOUND);
                });
    }
}
