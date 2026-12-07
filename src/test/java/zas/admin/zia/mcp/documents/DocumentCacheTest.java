package zas.admin.zia.mcp.documents;

import org.junit.jupiter.api.Test;
import zas.admin.zia.mcp.gaime.GaimeDocumentDetails;
import zas.admin.zia.mcp.transport.RequestCredentials;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class DocumentCacheTest {

    private final MutableClock clock = new MutableClock();

    private static OpenDocument document(int pdfBytes) {
        OpenDocument document = new OpenDocument(new GaimeDocumentDetails("id", null, 1, "DEC", null, null, false,
                null, null, null));
        document.pdf = pdfBytes == 0 ? null : new byte[pdfBytes];
        return document;
    }

    @Test
    void key_dependsOnTheTokenAndTheDocument_withoutExposingTheToken() {
        RequestCredentials alice = new RequestCredentials("Bearer alice", "fr", null);
        RequestCredentials bob = new RequestCredentials("Bearer bob", "fr", null);

        assertThat(DocumentCache.key(alice, "doc-1")).isEqualTo(DocumentCache.key(alice, "doc-1"))
                .isNotEqualTo(DocumentCache.key(bob, "doc-1"))
                .isNotEqualTo(DocumentCache.key(alice, "doc-2"))
                .endsWith("|doc-1")
                .doesNotContain("alice");
    }

    @Test
    void get_returnsTheDocumentUntilItExpires() {
        DocumentCache cache = new DocumentCache(5, 1000, Duration.ofMinutes(15), clock);
        OpenDocument document = document(0);
        cache.put("a", document);

        clock.advance(Duration.ofMinutes(14));
        assertThat(cache.get("a")).isSameAs(document);
        assertThat(cache.get("missing")).isNull();

        clock.advance(Duration.ofMinutes(1));
        assertThat(cache.get("a")).isNull();
        assertThat(cache.size()).isZero();
    }

    @Test
    void put_evictsTheLeastRecentlyUsed_beyondMaxEntries() {
        DocumentCache cache = new DocumentCache(2, 1000, Duration.ofMinutes(15), clock);
        cache.put("a", document(0));
        cache.put("b", document(0));
        cache.get("a");
        cache.put("c", document(0));

        assertThat(cache.get("b")).isNull();
        assertThat(cache.get("a")).isNotNull();
        assertThat(cache.get("c")).isNotNull();
    }

    @Test
    void evict_boundsTheRetainedPdfs_butKeepsTheMostRecentDocument() {
        DocumentCache cache = new DocumentCache(5, 100, Duration.ofMinutes(15), clock);
        OpenDocument first = document(60);
        OpenDocument second = document(0);
        cache.put("a", first);
        cache.put("b", second);
        second.pdf = new byte[60];

        cache.evict();
        assertThat(cache.get("a")).isNull();
        assertThat(cache.get("b")).isSameAs(second);

        second.pdf = new byte[500];
        cache.evict();
        assertThat(cache.get("b")).as("le seul document n'est jamais évincé pour sa taille").isSameAs(second);
    }

    @Test
    void evict_dropsExpiredEntries_andRemoveForgetsADocument() {
        DocumentCache cache = new DocumentCache(5, 1000, Duration.ofMinutes(15), clock);
        cache.put("a", document(0));
        clock.advance(Duration.ofMinutes(10));
        cache.put("b", document(0));
        clock.advance(Duration.ofMinutes(5));

        cache.evict();
        assertThat(cache.size()).isEqualTo(1);

        cache.remove("b");
        assertThat(cache.size()).isZero();
    }
}
