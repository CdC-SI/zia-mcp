package zas.admin.zia.mcp.gaime;

import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import zas.admin.zia.mcp.navs.Navs;
import zas.admin.zia.mcp.transport.RequestCredentials;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GaimeConfigTest {

    private static GaimeProperties properties(boolean stub) {
        return new GaimeProperties("http://gaime.test/gaime-facade", Duration.ofSeconds(1), Duration.ofSeconds(2),
                Duration.ofHours(1), stub);
    }

    @Test
    void stub_isUsedOnlyWhenEnabled() {
        var config = new GaimeConfig();

        assertThat(config.gaimeFacade(properties(true), RestClient.builder())).isInstanceOf(StubGaimeFacade.class);
        assertThat(config.gaimeFacade(properties(false), RestClient.builder())).isInstanceOf(GaimeFacadeClient.class);
        assertThat(config.documentTypeCatalog(new StubGaimeFacade(), properties(true))).isNotNull();
    }

    @Test
    void stub_servesAFictitiousFolder_andAnEmptyOne() {
        var stub = new StubGaimeFacade();
        var credentials = new RequestCredentials(null, "fr", "c");

        assertThat(stub.findDocuments(Navs.parse("756.1234.5678.97"), credentials)).hasSize(8);
        assertThat(stub.findDocuments(Navs.parse(StubGaimeFacade.EMPTY_FOLDER_NAVS), credentials)).isEmpty();
        assertThat(stub.documentTypes(credentials)).extracting(GaimeDocumentType::documentType)
                .contains("DEC_RENTE", "CORRESP");
    }

    @Test
    void stub_servesTheDocumentsAsPdf_directlyOrPrepared() {
        var stub = new StubGaimeFacade();
        var credentials = new RequestCredentials(null, "fr", "c");

        GaimeDocumentDetails details = stub.document("stub-0001", credentials);
        byte[] pdf = stub.pdfContent("stub-0001", Long.MAX_VALUE, credentials);
        assertThat(details.nbPages()).isEqualTo(4);
        assertThat(details.contentLength()).isEqualTo(pdf.length);
        assertThat(new String(pdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        assertThat(stub.document("stub-0007", credentials).deleted()).isTrue();

        String taskId = stub.requestPdfDownload(StubGaimeFacade.SCANNED_DOCUMENT, credentials);
        GaimeDownloadTask task = stub.downloadTask(taskId, credentials);
        assertThat(task.taskId()).isEqualTo(taskId);
        assertThat(task.completed()).isTrue();
        assertThat(new String(stub.downloadedContent(taskId, Long.MAX_VALUE, credentials), 0, 5, StandardCharsets.US_ASCII))
                .isEqualTo("%PDF-");
    }

    @Test
    void stub_unknownDocumentOrTask_isNotFound() {
        var stub = new StubGaimeFacade();
        var credentials = new RequestCredentials(null, "fr", "c");

        assertThatThrownBy(() -> stub.document("inconnu", credentials))
                .isInstanceOfSatisfying(GaimeException.class,
                        e -> assertThat(e.kind()).isEqualTo(GaimeException.Kind.NOT_FOUND));
        assertThatThrownBy(() -> stub.downloadTask("autre", credentials)).isInstanceOf(GaimeException.class);
        assertThatThrownBy(() -> stub.downloadedContent(null, Long.MAX_VALUE, credentials)).isInstanceOf(GaimeException.class);
    }
}
