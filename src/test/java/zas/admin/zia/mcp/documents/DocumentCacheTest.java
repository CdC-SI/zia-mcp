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
        cache.putIfAbsent("a", document);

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
        cache.putIfAbsent("a", document(0));
        cache.putIfAbsent("b", document(0));
        cache.get("a");
        cache.putIfAbsent("c", document(0));

        assertThat(cache.get("b")).isNull();
        assertThat(cache.get("a")).isNotNull();
        assertThat(cache.get("c")).isNotNull();
    }

    @Test
    void evict_boundsTheRetainedPdfs_butKeepsTheMostRecentDocument() {
        DocumentCache cache = new DocumentCache(5, 100, Duration.ofMinutes(15), clock);
        OpenDocument first = document(60);
        OpenDocument second = document(0);
        cache.putIfAbsent("a", first);
        cache.putIfAbsent("b", second);
        second.pdf = new byte[60];

        cache.evict();
        assertThat(cache.get("a")).isNull();
        assertThat(cache.get("b")).isSameAs(second);

        second.pdf = new byte[500];
        cache.evict();
        assertThat(cache.get("b")).as("le seul document n'est jamais évincé pour sa taille").isSameAs(second);
    }

    @Test
    void retainedBytes_countsThePdfAndTheTexts() {
        OpenDocument document = document(10);
        document.load(PdfPages.parse(TestPdfs.pdf("abcde", TestPdfs.SCANNED), 20, 100, 1000));

        assertThat(document.retainedBytes()).isEqualTo(10 + 2 * 5);

        document.putOcrText(2, "xyz");
        document.putOcrText(2, "xy");
        document.pdf = null;
        assertThat(document.retainedBytes()).isEqualTo(2 * (5 + 2));
    }

    @Test
    void evict_dropsExpiredEntries_andRemoveForgetsADocument() {
        DocumentCache cache = new DocumentCache(5, 1000, Duration.ofMinutes(15), clock);
        cache.putIfAbsent("a", document(0));
        clock.advance(Duration.ofMinutes(10));
        OpenDocument b = cache.putIfAbsent("b", document(0));
        clock.advance(Duration.ofMinutes(5));

        cache.evict();
        assertThat(cache.size()).isEqualTo(1);

        cache.remove("b", document(0));
        assertThat(cache.size()).as("autre instance : document gardé").isEqualTo(1);
        cache.remove("b", b);
        assertThat(cache.size()).isZero();
    }

    @Test
    void putIfAbsent_keepsTheDocumentAlreadyCached() {
        DocumentCache cache = new DocumentCache(5, 1000, Duration.ofMinutes(15), clock);
        OpenDocument first = document(0);

        assertThat(cache.putIfAbsent("a", first)).isSameAs(first);
        assertThat(cache.putIfAbsent("a", document(0))).isSameAs(first);
        assertThat(cache.get("a")).isSameAs(first);
    }
}
