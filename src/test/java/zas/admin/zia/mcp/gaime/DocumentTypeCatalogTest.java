package zas.admin.zia.mcp.gaime;

import org.junit.jupiter.api.Test;
import zas.admin.zia.mcp.transport.RequestCredentials;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DocumentTypeCatalogTest {

    private static final RequestCredentials FR = new RequestCredentials("Bearer jwt", "fr", "c");
    private static final RequestCredentials IT = new RequestCredentials("Bearer jwt", "it", "c");

    private final GaimeFacade facade = mock(GaimeFacade.class);
    private final MutableClock clock = new MutableClock();
    private final DocumentTypeCatalog catalog = new DocumentTypeCatalog(facade, Duration.ofHours(6), clock);

    @Test
    void labels_useTheUserLanguage_thenFallBack() {
        when(facade.documentTypes(FR)).thenReturn(List.of(
                new GaimeDocumentType("DEC", Map.of("fr", "Décision", "it", "Decisione")),
                new GaimeDocumentType("ATT", Map.of("de", "Bestätigung")),
                new GaimeDocumentType("NONE", Map.of()),
                new GaimeDocumentType(null, Map.of("fr", "ignoré"))));

        var labels = catalog.labels(FR);

        assertThat(labels.of("DEC")).isEqualTo("Décision");
        assertThat(labels.of("ATT")).isEqualTo("Bestätigung");
        assertThat(labels.of("NONE")).isEqualTo("NONE");
        assertThat(labels.of("UNKNOWN")).isEqualTo("UNKNOWN");
        assertThat(labels.of(null)).isEmpty();
        assertThat(catalog.labels(IT).of("DEC")).isEqualTo("Decisione");
    }

    @Test
    void labels_areCachedUntilTheTtlExpires() {
        when(facade.documentTypes(FR)).thenReturn(List.of(new GaimeDocumentType("DEC", Map.of("fr", "Décision"))));

        catalog.labels(FR);
        clock.advance(Duration.ofHours(5));
        catalog.labels(FR);
        verify(facade, times(1)).documentTypes(FR);

        clock.advance(Duration.ofHours(2));
        catalog.labels(FR);
        verify(facade, times(2)).documentTypes(FR);
    }

    @Test
    void cachedLabels_neverCallTheFacade_andIgnoreTheTtl() {
        when(facade.documentTypes(FR)).thenReturn(List.of(new GaimeDocumentType("DEC", Map.of("fr", "Décision"))));

        assertThat(catalog.cachedLabels("fr").available()).as("à froid : codes seulement").isFalse();
        assertThat(catalog.cachedLabels("fr").of("DEC")).isEqualTo("DEC");
        catalog.labels(FR);
        clock.advance(Duration.ofHours(7));
        assertThat(catalog.cachedLabels("it").of("DEC")).isEqualTo("Décision");
        verify(facade, times(1)).documentTypes(any());
    }

    @Test
    void failure_keepsTheKnownLabels_andRetriesAfterAMinute() {
        when(facade.documentTypes(FR))
                .thenReturn(List.of(new GaimeDocumentType("DEC", Map.of("fr", "Décision"))))
                .thenThrow(new GaimeException(GaimeException.Kind.UNAVAILABLE, "indisponible", null))
                .thenReturn(List.of(new GaimeDocumentType("DEC", Map.of("fr", "Décision révisée"))));

        catalog.labels(FR);
        clock.advance(Duration.ofHours(7));
        assertThat(catalog.labels(FR).of("DEC")).isEqualTo("Décision");
        assertThat(catalog.labels(FR).available()).isTrue();

        clock.advance(Duration.ofSeconds(30));
        assertThat(catalog.labels(FR).of("DEC")).isEqualTo("Décision");
        verify(facade, times(2)).documentTypes(FR);

        clock.advance(DocumentTypeCatalog.RETRY_AFTER_FAILURE);
        assertThat(catalog.labels(FR).of("DEC")).isEqualTo("Décision révisée");
    }

    @Test
    void failure_withAShortTtl_retriesAfterTheTtl() {
        var shortCatalog = new DocumentTypeCatalog(facade, Duration.ofSeconds(10), clock);
        when(facade.documentTypes(FR)).thenThrow(new IllegalStateException("boom"));

        assertThat(shortCatalog.labels(FR).of("DEC")).isEqualTo("DEC");
        assertThat(shortCatalog.labels(FR).available()).isFalse();
        clock.advance(Duration.ofSeconds(11));
        shortCatalog.labels(FR);

        verify(facade, times(2)).documentTypes(FR);
    }

    @Test
    void documentType_keepsOnlyNonBlankLabels() {
        var labels = new java.util.HashMap<String, String>();
        labels.put("fr", "Décision");
        labels.put("de", " ");
        labels.put("it", null);
        labels.put(null, "sans langue");

        assertThat(new GaimeDocumentType("DEC", labels).labels()).containsExactly(Map.entry("fr", "Décision"));
        assertThat(new GaimeDocumentType("DEC", null).labels()).isEmpty();
    }

    static final class MutableClock extends Clock {

        private Instant now = Instant.parse("2025-01-01T00:00:00Z");

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
