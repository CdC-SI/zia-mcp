package zas.admin.zia.mcp.documents;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import zas.admin.zia.mcp.gaime.GaimeFacade;
import zas.admin.zia.mcp.transport.RequestCredentials;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DocumentsConfigTest {

    private static final RequestCredentials CREDENTIALS = new RequestCredentials("******", "fr", null);

    private static DocumentReadingProperties defaults() {
        return new Binder(new MapConfigurationPropertySource(Map.of("zia.documents.max-chars", "24000")))
                .bindOrCreate("zia.documents", DocumentReadingProperties.class);
    }

    @SuppressWarnings("unchecked")
    private static ObjectProvider<DocumentOcr> provider(DocumentOcr ocr) {
        ObjectProvider<DocumentOcr> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable(any(Supplier.class)))
                .thenAnswer(call -> ocr != null ? ocr : ((Supplier<DocumentOcr>) call.getArgument(0)).get());
        return provider;
    }

    @Test
    void properties_haveSafeDefaults() {
        DocumentReadingProperties properties = defaults();

        assertThat(properties.maxChars()).isEqualTo(24000);
        assertThat(properties.timeBudget()).isEqualTo(Duration.ofSeconds(30));
        assertThat(properties.maxSize().toMegabytes()).isEqualTo(50);
        assertThat(properties.ocrBatchPages()).isEqualTo(8);
        assertThat(properties.cacheTtl()).isEqualTo(Duration.ofMinutes(15));
    }

    @Test
    void documentReader_usesTheOcrAdapter_orTheUnavailableFallback() {
        DocumentOcr adapter = mock(DocumentOcr.class);
        when(adapter.available()).thenReturn(true);

        assertThat(new DocumentsConfig().documentReader(mock(GaimeFacade.class), provider(adapter), defaults()))
                .isNotNull();
        assertThat(new DocumentsConfig().documentReader(mock(GaimeFacade.class), provider(null), defaults()))
                .isNotNull();
    }

    @Test
    void unavailableOcr_refusesEveryRequest() {
        UnavailableDocumentOcr ocr = new UnavailableDocumentOcr();

        assertThat(ocr.available()).isFalse();
        assertThatThrownBy(() -> ocr.submit(new byte[0], "a.pdf", List.of(1), CREDENTIALS))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> ocr.progress("job", CREDENTIALS)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void progress_isImmutable() {
        DocumentOcr.Progress progress = new DocumentOcr.Progress(new java.util.HashMap<>(Map.of(1, "a")),
                new java.util.HashSet<>(Set.of(2)), true);

        assertThatThrownBy(() -> progress.texts().put(3, "c")).isInstanceOf(UnsupportedOperationException.class);
        assertThat(progress.failedPages()).containsExactly(2);
    }
}
