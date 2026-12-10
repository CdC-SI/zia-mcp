package zas.admin.zia.mcp.documents;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;
import zas.admin.zia.mcp.gaime.GaimeDocumentDetails;
import zas.admin.zia.mcp.gaime.GaimeDownloadTask;
import zas.admin.zia.mcp.gaime.GaimeException;
import zas.admin.zia.mcp.gaime.GaimeFacade;
import zas.admin.zia.mcp.transport.RequestCredentials;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DocumentReaderTest {

    private static final String ID = "doc-1";
    private static final RequestCredentials CREDENTIALS = new RequestCredentials("Bearer user", "fr", "corr-1");
    private static final long MB = 1024 * 1024;

    private final GaimeFacade facade = mock(GaimeFacade.class);
    private final DocumentOcr ocr = mock(DocumentOcr.class);
    private final MutableClock clock = new MutableClock();

    @AfterEach
    void clearInterrupt() {
        Thread.interrupted();
    }

    private static DocumentReadingProperties properties(int maxChars, int ocrBatchPages) {
        return properties(maxChars, ocrBatchPages, 2_000_000);
    }

    private static DocumentReadingProperties properties(int maxChars, int ocrBatchPages, long maxDocumentChars) {
        return new DocumentReadingProperties(maxChars, Duration.ofSeconds(30), DataSize.ofMegabytes(10),
                DataSize.ofMegabytes(50), Duration.ofSeconds(1), Duration.ofSeconds(2), ocrBatchPages, 20,
                Duration.ofMinutes(15), 20, DataSize.ofMegabytes(200), maxDocumentChars);
    }

    private DocumentReader reader(DocumentReadingProperties properties) {
        return new DocumentReader(facade, ocr, properties, clock, clock::advance);
    }

    private DocumentReader reader() {
        return reader(properties(24000, 8));
    }

    private static GaimeDocumentDetails details(String id, Long size, boolean deleted) {
        return new GaimeDocumentDetails(id, LocalDate.of(2025, 3, 1), 2, "DEC", "Décision", "RENTES", deleted,
                "decision.pdf", size, "application/pdf");
    }

    private void document(byte[] pdf) {
        when(facade.document(ID, CREDENTIALS)).thenReturn(details(ID, (long) pdf.length, false));
        when(facade.pdfContent(eq(ID), anyLong(), eq(CREDENTIALS))).thenReturn(pdf);
    }

    private static List<Integer> numbers(DocumentExcerpt excerpt) {
        return excerpt.pages().stream().map(DocumentExcerpt.Page::number).toList();
    }

    @Test
    void read_withoutToken_isRefused() {
        RequestCredentials anonymous = new RequestCredentials(null, "fr", null);

        assertThatThrownBy(() -> reader().read(ID, 1, anonymous)).isInstanceOf(GaimeException.class);
        verify(facade, never()).document(anyString(), any());
    }

    @Test
    void read_returnsAllPages_andKeepsTheDocumentOpenForTheNextCall() {
        document(TestPdfs.pdf("Page un", "Page deux"));
        DocumentReader reader = reader();

        DocumentExcerpt excerpt = reader.read(ID, 1, CREDENTIALS);

        assertThat(excerpt.totalPages()).isEqualTo(2);
        assertThat(excerpt.pages()).extracting(DocumentExcerpt.Page::text).containsExactly("Page un", "Page deux");
        assertThat(excerpt.pages()).noneMatch(DocumentExcerpt.Page::ocr);
        assertThat(excerpt.nextFromPage()).isNull();
        assertThat(excerpt.pending()).isEqualTo(DocumentExcerpt.Pending.NONE);
        assertThat(excerpt.details().externalId()).isEqualTo(ID);

        assertThat(numbers(reader.read(ID, 2, CREDENTIALS))).containsExactly(2);
        verify(facade, times(1)).document(ID, CREDENTIALS);
        verify(facade, times(1)).pdfContent(eq(ID), anyLong(), eq(CREDENTIALS));
    }

    @Test
    void read_beyondTheLastPage_isAnIllegalArgument() {
        document(TestPdfs.pdf("Page un"));

        assertThatThrownBy(() -> reader().read(ID, 3, CREDENTIALS))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("1 page(s)");
    }

    @Test
    void read_deletedDocument_isNotFound() {
        when(facade.document(ID, CREDENTIALS)).thenReturn(details(ID, 10L, true));

        assertThatThrownBy(() -> reader().read(ID, 1, CREDENTIALS))
                .isInstanceOfSatisfying(GaimeException.class,
                        e -> assertThat(e.kind()).isEqualTo(GaimeException.Kind.NOT_FOUND))
                .hasMessage(DocumentReader.DELETED);
    }

    @Test
    void read_tooLargeDocument_isRefusedBeforeDownload() {
        when(facade.document(ID, CREDENTIALS)).thenReturn(details(ID, 80 * MB, false));

        assertThatThrownBy(() -> reader().read(ID, 1, CREDENTIALS))
                .isInstanceOf(DocumentReadException.class)
                .hasMessageContaining("trop volumineux")
                .hasMessageContaining("80 Mo, maximum 50 Mo");
        verify(facade, never()).pdfContent(anyString(), anyLong(), any());
    }

    @Test
    void read_unknownSize_checksTheDownloadedContent() {
        DocumentReadingProperties small = new DocumentReadingProperties(24000, Duration.ofSeconds(30),
                DataSize.ofBytes(10), DataSize.ofBytes(10), Duration.ofSeconds(1), Duration.ofSeconds(2), 8, 20,
                Duration.ofMinutes(15), 20, DataSize.ofMegabytes(200), 2_000_000);
        when(facade.document(ID, CREDENTIALS)).thenReturn(details(ID, null, false));
        when(facade.pdfContent(eq(ID), anyLong(), eq(CREDENTIALS))).thenReturn(new byte[11]);

        assertThatThrownBy(() -> reader(small).read(ID, 1, CREDENTIALS))
                .isInstanceOf(DocumentReadException.class)
                .hasMessageContaining("plus de 1 Mo");
    }

    @Test
    void read_emptyOrInvalidContent_isUnreadable_andNotKeptInCache() {
        when(facade.document(ID, CREDENTIALS)).thenReturn(details(ID, null, false));
        when(facade.pdfContent(eq(ID), anyLong(), eq(CREDENTIALS))).thenReturn(new byte[0], "pas un PDF".getBytes());
        DocumentReader reader = reader();

        assertThatThrownBy(() -> reader.read(ID, 1, CREDENTIALS)).hasMessageContaining("vide");
        assertThatThrownBy(() -> reader.read(ID, 1, CREDENTIALS)).hasMessageContaining("PDF invalide");
        verify(facade, times(2)).document(ID, CREDENTIALS);
    }

    @Test
    void read_largeDocument_waitsForThePreparationByTheFacade() {
        when(facade.document(ID, CREDENTIALS)).thenReturn(details(ID, 20 * MB, false));
        when(facade.requestPdfDownload(ID, CREDENTIALS)).thenReturn("task-1");
        when(facade.downloadTask("task-1", CREDENTIALS)).thenReturn(
                new GaimeDownloadTask("task-1", "RUNNING", null),
                new GaimeDownloadTask("task-1", GaimeDownloadTask.COMPLETED, null));
        when(facade.downloadedContent(eq("task-1"), anyLong(), eq(CREDENTIALS))).thenReturn(TestPdfs.pdf("Contenu"));

        DocumentExcerpt excerpt = reader().read(ID, 1, CREDENTIALS);

        assertThat(excerpt.pages()).extracting(DocumentExcerpt.Page::text).containsExactly("Contenu");
        verify(facade, never()).pdfContent(anyString(), anyLong(), any());
    }

    @Test
    void read_preparationBeyondTheTimeBudget_isPending_thenResumedByTheNextCall() {
        when(facade.document(ID, CREDENTIALS)).thenReturn(details(ID, 20 * MB, false));
        when(facade.requestPdfDownload(ID, CREDENTIALS)).thenReturn("task-1");
        GaimeDownloadTask running = new GaimeDownloadTask("task-1", "RUNNING", null);
        when(facade.downloadTask("task-1", CREDENTIALS)).thenReturn(running);
        DocumentReader reader = reader();

        DocumentExcerpt pending = reader.read(ID, 2, CREDENTIALS);

        assertThat(pending.pending()).isEqualTo(DocumentExcerpt.Pending.DOCUMENT_PREPARING);
        assertThat(pending.pages()).isEmpty();
        assertThat(pending.nextFromPage()).isEqualTo(2);
        assertThat(pending.totalPages()).isZero();

        when(facade.downloadTask("task-1", CREDENTIALS))
                .thenReturn(new GaimeDownloadTask("task-1", GaimeDownloadTask.COMPLETED, null));
        when(facade.downloadedContent(eq("task-1"), anyLong(), eq(CREDENTIALS))).thenReturn(TestPdfs.pdf("Un", "Deux"));

        assertThat(numbers(reader.read(ID, 2, CREDENTIALS))).containsExactly(2);
        verify(facade, times(1)).requestPdfDownload(ID, CREDENTIALS);
    }

    @Test
    void read_failedPreparation_isUnavailable_andForgotten() {
        when(facade.document(ID, CREDENTIALS)).thenReturn(details(ID, 20 * MB, false));
        when(facade.requestPdfDownload(ID, CREDENTIALS)).thenReturn("task-1");
        when(facade.downloadTask("task-1", CREDENTIALS))
                .thenReturn(new GaimeDownloadTask("task-1", GaimeDownloadTask.FAILED, "boom"));
        DocumentReader reader = reader();

        assertThatThrownBy(() -> reader.read(ID, 1, CREDENTIALS))
                .isInstanceOfSatisfying(GaimeException.class,
                        e -> assertThat(e.kind()).isEqualTo(GaimeException.Kind.UNAVAILABLE));
        assertThatThrownBy(() -> reader.read(ID, 1, CREDENTIALS)).isInstanceOf(GaimeException.class);
        verify(facade, times(2)).requestPdfDownload(ID, CREDENTIALS);
    }

    @Test
    void pdf_withoutToken_isRefused() {
        RequestCredentials anonymous = new RequestCredentials(null, "fr", null);

        assertThatThrownBy(() -> reader().pdf(ID, anonymous)).isInstanceOfSatisfying(GaimeException.class,
                e -> assertThat(e.kind()).isEqualTo(GaimeException.Kind.UNAUTHORIZED));
        verify(facade, never()).document(anyString(), any());
    }

    @Test
    void pdf_smallDocument_isDownloadedDirectly_withoutTextExtraction() {
        byte[] pdf = {1, 2, 3};
        document(pdf);

        assertThat(reader().pdf(ID, CREDENTIALS)).contains(pdf);
        verify(facade, never()).requestPdfDownload(anyString(), any());
    }

    @Test
    void pdf_deletedOrTooLargeDocument_isRefusedBeforeDownload() {
        when(facade.document(ID, CREDENTIALS)).thenReturn(details(ID, 10L, true));
        when(facade.document("big", CREDENTIALS)).thenReturn(details("big", 60 * MB, false));
        DocumentReader reader = reader();

        assertThatThrownBy(() -> reader.pdf(ID, CREDENTIALS)).isInstanceOfSatisfying(GaimeException.class,
                e -> assertThat(e.kind()).isEqualTo(GaimeException.Kind.NOT_FOUND));
        assertThatThrownBy(() -> reader.pdf("big", CREDENTIALS)).isInstanceOf(DocumentReadException.class);
        verify(facade, never()).pdfContent(anyString(), anyLong(), any());
    }

    @Test
    void pdf_emptyContent_isNotFound_andOversizedContent_isTooLarge() {
        when(facade.document(ID, CREDENTIALS)).thenReturn(details(ID, null, false));
        when(facade.pdfContent(eq(ID), anyLong(), eq(CREDENTIALS)))
                .thenReturn(new byte[0], new byte[(int) (50 * MB) + 1]);
        DocumentReader reader = reader();

        assertThatThrownBy(() -> reader.pdf(ID, CREDENTIALS))
                .isInstanceOfSatisfying(GaimeException.class,
                        e -> assertThat(e.kind()).isEqualTo(GaimeException.Kind.NOT_FOUND))
                .hasMessage(DocumentReader.EMPTY);
        assertThatThrownBy(() -> reader.pdf(ID, CREDENTIALS)).isInstanceOf(DocumentReadException.class);
    }

    @Test
    void pdf_preparationBeyondTheTimeBudget_isEmpty_thenResumedWithTheSameTask() {
        when(facade.document(ID, CREDENTIALS)).thenReturn(details(ID, 20 * MB, false));
        when(facade.requestPdfDownload(ID, CREDENTIALS)).thenReturn("task-1");
        when(facade.downloadTask("task-1", CREDENTIALS)).thenReturn(new GaimeDownloadTask("task-1", "RUNNING", null));
        DocumentReader reader = reader();

        assertThat(reader.pdf(ID, CREDENTIALS)).isEmpty();

        byte[] pdf = {4, 5};
        when(facade.downloadTask("task-1", CREDENTIALS))
                .thenReturn(new GaimeDownloadTask("task-1", GaimeDownloadTask.COMPLETED, null));
        when(facade.downloadedContent(eq("task-1"), anyLong(), eq(CREDENTIALS))).thenReturn(pdf);

        assertThat(reader.pdf(ID, CREDENTIALS)).contains(pdf);
        verify(facade, times(1)).document(ID, CREDENTIALS);
        verify(facade, times(1)).requestPdfDownload(ID, CREDENTIALS);
    }

    @Test
    void pdf_expiredPreparation_isRecreated() {
        when(facade.document(ID, CREDENTIALS)).thenReturn(details(ID, 20 * MB, false));
        when(facade.requestPdfDownload(ID, CREDENTIALS)).thenReturn("task-1", "task-2");
        when(facade.downloadTask("task-1", CREDENTIALS)).thenReturn(new GaimeDownloadTask("task-1", "RUNNING", null));
        DocumentReader reader = reader();
        assertThat(reader.pdf(ID, CREDENTIALS)).isEmpty();

        when(facade.downloadTask("task-1", CREDENTIALS))
                .thenThrow(new GaimeException(GaimeException.Kind.NOT_FOUND, "expirée", null));
        when(facade.downloadTask("task-2", CREDENTIALS))
                .thenReturn(new GaimeDownloadTask("task-2", GaimeDownloadTask.COMPLETED, null));
        byte[] pdf = {7};
        when(facade.downloadedContent(eq("task-2"), anyLong(), eq(CREDENTIALS))).thenReturn(pdf);

        assertThat(reader.pdf(ID, CREDENTIALS)).contains(pdf);
        verify(facade, times(2)).requestPdfDownload(ID, CREDENTIALS);
    }

    @Test
    void pdf_concurrentRequests_shareThePreparation() throws Exception {
        when(facade.document(ID, CREDENTIALS)).thenReturn(details(ID, 20 * MB, false));
        when(facade.requestPdfDownload(ID, CREDENTIALS)).thenReturn("task-1");
        CountDownLatch release = new CountDownLatch(1);
        when(facade.downloadTask("task-1", CREDENTIALS)).thenAnswer(invocation -> {
            release.await(5, TimeUnit.SECONDS);
            return new GaimeDownloadTask("task-1", GaimeDownloadTask.COMPLETED, null);
        });
        byte[] pdf = {9};
        when(facade.downloadedContent(eq("task-1"), anyLong(), eq(CREDENTIALS))).thenReturn(pdf);
        DocumentReader reader = reader();

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Optional<byte[]>> first = executor.submit(() -> reader.pdf(ID, CREDENTIALS));
            verify(facade, timeout(5000)).downloadTask("task-1", CREDENTIALS);
            Future<Optional<byte[]>> second = executor.submit(() -> reader.pdf(ID, CREDENTIALS));
            Thread.sleep(100);
            release.countDown();

            assertThat(first.get(5, TimeUnit.SECONDS)).contains(pdf);
            assertThat(second.get(5, TimeUnit.SECONDS)).contains(pdf);
        }
        verify(facade, times(1)).requestPdfDownload(ID, CREDENTIALS);
    }

    @Test
    void pdf_inFlightPreparation_isNotEvicted() throws Exception {
        when(facade.document(anyString(), eq(CREDENTIALS)))
                .thenAnswer(invocation -> details(invocation.getArgument(0), 20 * MB, false));
        when(facade.requestPdfDownload(ID, CREDENTIALS)).thenReturn("task-1");
        when(facade.requestPdfDownload("doc-2", CREDENTIALS)).thenReturn("task-2");
        when(facade.requestPdfDownload("doc-3", CREDENTIALS)).thenReturn("task-2");
        CountDownLatch release = new CountDownLatch(1);
        when(facade.downloadTask("task-1", CREDENTIALS)).thenAnswer(invocation -> {
            release.await(5, TimeUnit.SECONDS);
            return new GaimeDownloadTask("task-1", GaimeDownloadTask.COMPLETED, null);
        });
        when(facade.downloadTask("task-2", CREDENTIALS)).thenReturn(new GaimeDownloadTask("task-2", "RUNNING", null));
        when(facade.downloadedContent(eq("task-1"), anyLong(), eq(CREDENTIALS))).thenReturn(new byte[]{1});
        DocumentReadingProperties oneEntry = new DocumentReadingProperties(24000, Duration.ofSeconds(30),
                DataSize.ofMegabytes(10), DataSize.ofMegabytes(50), Duration.ofSeconds(1), Duration.ofSeconds(2), 8,
                20, Duration.ofMinutes(15), 1, DataSize.ofMegabytes(200), 2_000_000);
        DocumentReader reader = reader(oneEntry);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<Optional<byte[]>> first = executor.submit(() -> reader.pdf(ID, CREDENTIALS));
            verify(facade, timeout(5000)).downloadTask("task-1", CREDENTIALS);
            assertThat(reader.pdf("doc-2", CREDENTIALS)).isEmpty();
            assertThat(reader.pdf("doc-3", CREDENTIALS)).isEmpty();
            assertThat(reader.pdf("doc-2", CREDENTIALS)).isEmpty();
            Future<Optional<byte[]>> second = executor.submit(() -> reader.pdf(ID, CREDENTIALS));
            Thread.sleep(100);
            release.countDown();

            assertThat(first.get(5, TimeUnit.SECONDS)).isPresent();
            assertThat(second.get(5, TimeUnit.SECONDS)).isPresent();
        }
        verify(facade, times(1)).requestPdfDownload(ID, CREDENTIALS);
        // Préparations inactives au-delà de la limite oubliées dès la fin de l'appel, malgré l'appel actif.
        verify(facade, times(2)).requestPdfDownload("doc-2", CREDENTIALS);
    }

    @Test
    void pdf_pendingPreparations_areBounded() {
        when(facade.document(anyString(), eq(CREDENTIALS)))
                .thenAnswer(invocation -> details(invocation.getArgument(0), 20 * MB, false));
        when(facade.requestPdfDownload(anyString(), eq(CREDENTIALS))).thenReturn("task");
        when(facade.downloadTask("task", CREDENTIALS)).thenReturn(new GaimeDownloadTask("task", "RUNNING", null));
        DocumentReader reader = reader();

        for (int i = 0; i <= 20; i++) {
            assertThat(reader.pdf("doc-" + i, CREDENTIALS)).isEmpty();
        }
        assertThat(reader.pdf("doc-20", CREDENTIALS)).isEmpty();
        assertThat(reader.pdf("doc-0", CREDENTIALS)).isEmpty();

        verify(facade, times(1)).requestPdfDownload("doc-20", CREDENTIALS);
        verify(facade, times(2)).requestPdfDownload("doc-0", CREDENTIALS);
    }

    @Test
    void read_interruptedWhileWaiting_returnsWhatIsReady() {
        when(facade.document(ID, CREDENTIALS)).thenReturn(details(ID, 20 * MB, false));
        when(facade.requestPdfDownload(ID, CREDENTIALS)).thenReturn("task-1");
        when(facade.downloadTask("task-1", CREDENTIALS)).thenReturn(new GaimeDownloadTask("task-1", "RUNNING", null));
        DocumentReader reader = new DocumentReader(facade, ocr, properties(24000, 8), clock, duration -> {
            throw new InterruptedException();
        });

        assertThat(reader.read(ID, 1, CREDENTIALS).pending()).isEqualTo(DocumentExcerpt.Pending.DOCUMENT_PREPARING);
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
    }

    @Test
    void read_stopsAtTheCharacterBudget_withWholePages() {
        document(TestPdfs.pdf("A".repeat(600), "B".repeat(600), "C".repeat(200)));
        DocumentReader reader = reader(properties(1000, 8));

        DocumentExcerpt first = reader.read(ID, 1, CREDENTIALS);
        assertThat(numbers(first)).containsExactly(1);
        assertThat(first.nextFromPage()).isEqualTo(2);
        assertThat(first.pending()).isEqualTo(DocumentExcerpt.Pending.NONE);

        DocumentExcerpt second = reader.read(ID, 2, CREDENTIALS);
        assertThat(numbers(second)).containsExactly(2, 3);
        assertThat(second.nextFromPage()).isNull();
    }

    @Test
    void read_countsAnOverheadPerPage_evenForEmptyPages() {
        document(TestPdfs.pdf(TestPdfs.BLANK, TestPdfs.BLANK, TestPdfs.BLANK, TestPdfs.BLANK, TestPdfs.BLANK));

        DocumentExcerpt excerpt = reader(properties(3 * DocumentReader.PAGE_OVERHEAD_CHARS, 8)).read(ID, 1, CREDENTIALS);

        assertThat(numbers(excerpt)).containsExactly(1, 2, 3);
        assertThat(excerpt.nextFromPage()).isEqualTo(4);
    }

    @Test
    void read_firstPageLongerThanTheBudget_isTruncated() {
        document(TestPdfs.pdf("A".repeat(1500), "Suite"));

        DocumentExcerpt excerpt = reader(properties(1000, 8)).read(ID, 1, CREDENTIALS);

        assertThat(excerpt.pages()).singleElement().satisfies(page -> {
            assertThat(page.truncated()).isTrue();
            assertThat(page.text()).hasSize(1000);
        });
        assertThat(excerpt.nextFromPage()).isEqualTo(2);
    }

    @Test
    void read_pagesBeyondTheDocumentTextLimit_areUnreadable() {
        document(TestPdfs.pdf("A".repeat(1500), "B".repeat(1500), "Fin"));

        DocumentExcerpt excerpt = reader(properties(5000, 8, 1000)).read(ID, 1, CREDENTIALS);

        assertThat(excerpt.totalPages()).isEqualTo(3);
        assertThat(excerpt.pages()).extracting(DocumentExcerpt.Page::unreadableReason)
                .containsExactly(null, DocumentReader.TEXT_LIMIT, DocumentReader.TEXT_LIMIT);
        assertThat(excerpt.pages().get(1).text()).isNull();
        assertThat(excerpt.nextFromPage()).isNull();
    }

    @Test
    void read_ocrResultsBeyondTheDocumentTextLimit_areNotKept() {
        document(TestPdfs.pdf(TestPdfs.SCANNED, TestPdfs.SCANNED, TestPdfs.SCANNED));
        when(ocr.available()).thenReturn(true);
        when(ocr.submit(any(), anyString(), eq(List.of(1, 2, 3)), any())).thenReturn("job-1");
        when(ocr.progress("job-1", CREDENTIALS)).thenReturn(new DocumentOcr.Progress(
                Map.of(1, "A".repeat(1500), 2, "B".repeat(1500), 3, "C".repeat(1500)), Set.of(), true));

        DocumentExcerpt excerpt = reader(properties(5000, 8, 1000)).read(ID, 1, CREDENTIALS);

        assertThat(excerpt.pages()).extracting(DocumentExcerpt.Page::unreadableReason)
                .containsExactly(null, DocumentReader.TEXT_LIMIT, DocumentReader.TEXT_LIMIT);
        assertThat(excerpt.pages().getFirst().text()).hasSize(1500);
    }

    @Test
    void read_noOcrIsSubmitted_onceTheDocumentTextLimitIsReached() {
        document(TestPdfs.pdf(TestPdfs.SCANNED, TestPdfs.SCANNED, TestPdfs.SCANNED));
        when(ocr.available()).thenReturn(true);
        when(ocr.submit(any(), anyString(), eq(List.of(1)), any())).thenReturn("job-1");
        when(ocr.progress("job-1", CREDENTIALS))
                .thenReturn(new DocumentOcr.Progress(Map.of(1, "A".repeat(1500)), Set.of(), true));

        DocumentExcerpt excerpt = reader(properties(5000, 1, 1000)).read(ID, 1, CREDENTIALS);

        assertThat(excerpt.pages()).extracting(DocumentExcerpt.Page::unreadableReason)
                .containsExactly(null, DocumentReader.TEXT_LIMIT, DocumentReader.TEXT_LIMIT);
        assertThat(excerpt.nextFromPage()).isNull();
        verify(ocr, times(1)).submit(any(), anyString(), anyList(), any());
    }

    @Test
    void read_longOcrText_isBoundedLikeANativePage() {
        document(TestPdfs.pdf(TestPdfs.SCANNED));
        when(ocr.available()).thenReturn(true);
        when(ocr.submit(any(), anyString(), anyList(), any())).thenReturn("job-1");
        when(ocr.progress("job-1", CREDENTIALS))
                .thenReturn(new DocumentOcr.Progress(Map.of(1, "O".repeat(5000)), Set.of(), true));

        DocumentExcerpt excerpt = reader(properties(1000, 8)).read(ID, 1, CREDENTIALS);

        assertThat(excerpt.pages()).singleElement().satisfies(page -> {
            assertThat(page.truncated()).isTrue();
            assertThat(page.text()).hasSize(1000);
        });
    }

    @Test
    void read_scannedPages_withoutOcr_areUnreadable() {
        document(TestPdfs.pdf("Texte natif", TestPdfs.SCANNED));
        when(ocr.available()).thenReturn(false);

        DocumentExcerpt excerpt = reader().read(ID, 1, CREDENTIALS);

        assertThat(excerpt.pages().get(1).text()).isNull();
        assertThat(excerpt.pages().get(1).unreadableReason()).isEqualTo(DocumentReader.OCR_UNAVAILABLE);
        verify(ocr, never()).submit(any(), anyString(), anyList(), any());
    }

    @Test
    void read_scannedPages_areReadByOcr() {
        when(facade.document("a/b c", CREDENTIALS)).thenReturn(details("a/b c", null, false));
        when(facade.pdfContent(eq("a/b c"), anyLong(), eq(CREDENTIALS))).thenReturn(TestPdfs.pdf("Texte natif", TestPdfs.SCANNED,
                TestPdfs.SCANNED));
        when(ocr.available()).thenReturn(true);
        when(ocr.submit(any(), eq("a_b_c.pdf"), eq(List.of(2, 3)), eq(CREDENTIALS))).thenReturn("job-1");
        when(ocr.progress("job-1", CREDENTIALS)).thenReturn(
                new DocumentOcr.Progress(Map.of(2, "Texte OCR  \r\n\n\n\nfin", 9, "ignorée"), Set.of(), false),
                new DocumentOcr.Progress(Map.of(2, "Texte OCR", 3, "Page trois"), Set.of(), true));

        DocumentExcerpt excerpt = reader().read("a/b c", 1, CREDENTIALS);

        assertThat(excerpt.pages()).extracting(DocumentExcerpt.Page::text)
                .containsExactly("Texte natif", "Texte OCR\n\nfin", "Page trois");
        assertThat(excerpt.pages()).extracting(DocumentExcerpt.Page::ocr).containsExactly(false, true, true);
        assertThat(excerpt.pending()).isEqualTo(DocumentExcerpt.Pending.NONE);
    }

    @Test
    void read_ocrFailures_markThePagesUnreadable() {
        document(TestPdfs.pdf(TestPdfs.SCANNED, TestPdfs.SCANNED, TestPdfs.SCANNED));
        when(ocr.available()).thenReturn(true);
        when(ocr.submit(any(), anyString(), anyList(), any())).thenReturn("job-1");
        when(ocr.progress("job-1", CREDENTIALS))
                .thenReturn(new DocumentOcr.Progress(Map.of(1, "Un"), Set.of(2, 7), true));

        DocumentExcerpt excerpt = reader().read(ID, 1, CREDENTIALS);

        assertThat(excerpt.pages()).extracting(DocumentExcerpt.Page::unreadableReason)
                .containsExactly(null, DocumentReader.OCR_FAILED, DocumentReader.OCR_FAILED);
    }

    @Test
    void read_ocrSubmissionError_marksTheBatchUnreadable() {
        document(TestPdfs.pdf(TestPdfs.SCANNED));
        when(ocr.available()).thenReturn(true);
        when(ocr.submit(any(), anyString(), anyList(), any())).thenThrow(new IllegalStateException("down"));

        DocumentExcerpt excerpt = reader().read(ID, 1, CREDENTIALS);

        assertThat(excerpt.pages().getFirst().unreadableReason()).isEqualTo(DocumentReader.OCR_FAILED);
    }

    @Test
    void read_ocrProgressError_marksThePendingPagesUnreadable() {
        document(TestPdfs.pdf(TestPdfs.SCANNED));
        when(ocr.available()).thenReturn(true);
        when(ocr.submit(any(), anyString(), anyList(), any())).thenReturn("job-1");
        when(ocr.progress("job-1", CREDENTIALS)).thenThrow(new IllegalStateException("down"));

        DocumentExcerpt excerpt = reader().read(ID, 1, CREDENTIALS);

        assertThat(excerpt.pages().getFirst().unreadableReason()).isEqualTo(DocumentReader.OCR_FAILED);
    }

    @Test
    void read_ocrBeyondTheTimeBudget_returnsTheReadyPages_thenContinuesTheSameJob() {
        document(TestPdfs.pdf("Texte natif", TestPdfs.SCANNED, "Fin"));
        when(ocr.available()).thenReturn(true);
        when(ocr.submit(any(), anyString(), anyList(), any())).thenReturn("job-1");
        when(ocr.progress("job-1", CREDENTIALS))
                .thenReturn(new DocumentOcr.Progress(Map.of(), Set.of(), false));
        DocumentReader reader = reader();

        DocumentExcerpt first = reader.read(ID, 1, CREDENTIALS);

        assertThat(numbers(first)).containsExactly(1);
        assertThat(first.nextFromPage()).isEqualTo(2);
        assertThat(first.pending()).isEqualTo(DocumentExcerpt.Pending.OCR_RUNNING);

        when(ocr.progress("job-1", CREDENTIALS))
                .thenReturn(new DocumentOcr.Progress(Map.of(2, "Page OCR"), Set.of(), true));
        DocumentExcerpt second = reader.read(ID, 2, CREDENTIALS);

        assertThat(numbers(second)).containsExactly(2, 3);
        verify(ocr, times(1)).submit(any(), anyString(), anyList(), any());
    }

    @Test
    void read_ocrBatches_areLimited_andChainedWithinTheCall() {
        document(TestPdfs.pdf(TestPdfs.SCANNED, TestPdfs.SCANNED, TestPdfs.SCANNED));
        when(ocr.available()).thenReturn(true);
        when(ocr.submit(any(), anyString(), eq(List.of(1)), any())).thenReturn("job-1");
        when(ocr.submit(any(), anyString(), eq(List.of(2)), any())).thenReturn("job-2");
        when(ocr.progress("job-1", CREDENTIALS)).thenReturn(new DocumentOcr.Progress(Map.of(1, "Un"), Set.of(), true));
        when(ocr.progress("job-2", CREDENTIALS)).thenReturn(new DocumentOcr.Progress(Map.of(2, "Deux"), Set.of(), true));

        DocumentExcerpt excerpt = reader(properties(24000, 1)).read(ID, 1, CREDENTIALS);

        assertThat(numbers(excerpt)).containsExactly(1, 2);
        assertThat(excerpt.nextFromPage()).isEqualTo(3);
        assertThat(excerpt.pending()).isEqualTo(DocumentExcerpt.Pending.NONE);
    }

    @Test
    void read_ocrBatch_stopsAtTheCharacterBudget() {
        document(TestPdfs.pdf("A".repeat(1200), TestPdfs.SCANNED));
        when(ocr.available()).thenReturn(true);

        DocumentExcerpt excerpt = reader(properties(1000, 8)).read(ID, 1, CREDENTIALS);

        assertThat(numbers(excerpt)).containsExactly(1);
        assertThat(excerpt.nextFromPage()).isEqualTo(2);
        assertThat(excerpt.pending()).isEqualTo(DocumentExcerpt.Pending.NONE);
        verify(ocr, never()).submit(any(), anyString(), anyList(), any());
    }
}
