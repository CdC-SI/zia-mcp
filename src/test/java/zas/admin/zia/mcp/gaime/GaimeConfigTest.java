package zas.admin.zia.mcp.gaime;

import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import zas.admin.zia.mcp.navs.Navs;
import zas.admin.zia.mcp.transport.RequestCredentials;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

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
}
