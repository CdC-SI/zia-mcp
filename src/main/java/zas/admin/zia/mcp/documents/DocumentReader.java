package zas.admin.zia.mcp.documents;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import zas.admin.zia.mcp.gaime.GaimeDocumentDetails;
import zas.admin.zia.mcp.gaime.GaimeDownloadTask;
import zas.admin.zia.mcp.gaime.GaimeException;
import zas.admin.zia.mcp.gaime.GaimeFacade;
import zas.admin.zia.mcp.transport.RequestCredentials;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Lecture d'un document du dossier GED par pages : métadonnées et PDF par la façade Gaime (téléchargement direct ou
 * préparation asynchrone pour un document volumineux), texte des pages par PDFBox, OCR des pages numérisées par
 * {@link DocumentOcr}. Chaque appel respecte un budget de caractères et un budget de temps : les pages prêtes sont
 * renvoyées avec la page à demander pour la suite ; le document ouvert (et l'OCR en cours) reste en cache pour l'appel
 * suivant. Aucun contenu ni identifiant de document n'est journalisé au-delà du niveau DEBUG.
 */
public class DocumentReader {

    static final String DELETED = "Ce document a été supprimé de la GED.";
    static final String EMPTY = "Le document est vide dans la GED.";
    static final String OCR_UNAVAILABLE = "page numérisée : OCR non disponible";
    static final String OCR_FAILED = "page numérisée : l'OCR n'a pas pu la lire";
    static final String TEXT_LIMIT = "page non lue : le texte du document dépasse la limite de lecture de ZIA";

    private static final Logger LOG = LoggerFactory.getLogger(DocumentReader.class);
    private static final long MEGABYTE = 1024 * 1024;
    private static final Pattern UNSAFE_FILENAME_CHARS = Pattern.compile("[^A-Za-z0-9._-]");
    /** Coût d'une page dans le budget de caractères en plus de son texte (balise, raison d'une page illisible). */
    static final int PAGE_OVERHEAD_CHARS = 100;

    /** Attente entre deux suivis (remplaçable dans les tests). */
    @FunctionalInterface
    interface Sleeper {
        void sleep(Duration duration) throws InterruptedException;
    }

    private final GaimeFacade facade;
    private final DocumentOcr ocr;
    private final DocumentReadingProperties properties;
    private final Clock clock;
    private final Sleeper sleeper;
    private final DocumentCache cache;
    /** Préparations de PDF pour l'affichage, par utilisateur et document (les plus anciennes oubliées). */
    private final Map<String, PdfPreparation> pdfPreparations;

    /** Tâche de préparation de la façade pour un PDF à afficher ; verrou des appels pour le même document. */
    private static final class PdfPreparation {
        private String taskId;
        /** Appels en cours sur cette préparation (sous le verrou de la map). */
        private int users;
    }

    public DocumentReader(GaimeFacade facade, DocumentOcr ocr, DocumentReadingProperties properties) {
        this(facade, ocr, properties, Clock.systemUTC(), duration -> Thread.sleep(duration.toMillis()));
    }

    DocumentReader(GaimeFacade facade, DocumentOcr ocr, DocumentReadingProperties properties, Clock clock,
                   Sleeper sleeper) {
        this.facade = facade;
        this.ocr = ocr;
        this.properties = properties;
        this.clock = clock;
        this.sleeper = sleeper;
        this.cache = new DocumentCache(properties.cacheMaxEntries(), properties.cacheMaxSize().toBytes(),
                properties.cacheTtl(), clock);
        int maxPending = properties.cacheMaxEntries();
        this.pdfPreparations = new LinkedHashMap<>() {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, PdfPreparation> eldest) {
                // Une préparation en cours d'appel reste (dépassement borné par le nombre d'appels simultanés).
                return size() > maxPending && eldest.getValue().users == 0;
            }
        };
    }

    /**
     * Pages du document à partir de {@code fromPage}.
     *
     * @throws GaimeException           document inconnu, supprimé ou refusé, façade indisponible
     * @throws DocumentReadException    document trop volumineux, vide ou illisible
     * @throws IllegalArgumentException {@code fromPage} au-delà de la dernière page
     */
    public DocumentExcerpt read(String externalId, int fromPage, RequestCredentials credentials) {
        if (credentials.bearer() == null) {
            throw GaimeException.missingToken();
        }
        Instant deadline = clock.instant().plus(properties.timeBudget());
        String key = DocumentCache.key(credentials, externalId);
        OpenDocument document = cache.get(key);
        if (document == null) {
            // Ouvert hors verrou (appel à la façade) ; en cas de course, le document déjà en cache est gardé.
            document = cache.putIfAbsent(key, open(externalId, credentials));
        }
        synchronized (document) {
            if (!document.loaded()) {
                try {
                    if (!prepare(document, credentials, deadline)) {
                        return new DocumentExcerpt(document.details, 0, fromPage, List.of(), fromPage,
                                DocumentExcerpt.Pending.DOCUMENT_PREPARING);
                    }
                } catch (RuntimeException e) {
                    cache.remove(key, document);
                    throw e;
                }
                cache.evict();
            }
            int totalPages = document.pages.pageCount();
            if (fromPage > totalPages) {
                throw new IllegalArgumentException("fromPage au-delà de la dernière page du document ("
                        + totalPages + " page(s)).");
            }
            readScannedPages(document, fromPage, credentials, deadline);
            cache.evict();
            DocumentExcerpt excerpt = excerpt(document, fromPage);
            LOG.info("read_insured_document : {} page(s) lue(s) sur {} à partir de la page {} (OCR : {}), suite : {}",
                    excerpt.pages().size(), totalPages, fromPage,
                    excerpt.pages().stream().filter(DocumentExcerpt.Page::ocr).count(), excerpt.nextFromPage());
            LOG.debug("read_insured_document : document {}", externalId);
            return excerpt;
        }
    }

    private OpenDocument open(String externalId, RequestCredentials credentials) {
        GaimeDocumentDetails details = facade.document(externalId, credentials);
        if (details.deleted()) {
            throw new GaimeException(GaimeException.Kind.NOT_FOUND, DELETED, null);
        }
        Long size = details.contentLength();
        if (size != null && size > properties.maxSize().toBytes()) {
            throw tooLarge(size);
        }
        OpenDocument document = new OpenDocument(details);
        if (size != null && size > properties.directDownloadMaxSize().toBytes()) {
            document.downloadTaskId = facade.requestPdfDownload(externalId, credentials);
        }
        return document;
    }

    /**
     * PDF du document pour l'affichage, sans extraction du texte. Un document volumineux est préparé par la façade :
     * si la préparation n'est pas terminée dans le budget de temps, le résultat est vide et la préparation en cours est
     * reprise à l'appel suivant (recréée si la façade l'a expirée). Les appels simultanés pour le même utilisateur et
     * le même document attendent la même préparation.
     *
     * @throws GaimeException        document inconnu, supprimé, vide ou refusé, façade indisponible
     * @throws DocumentReadException document trop volumineux
     */
    public Optional<byte[]> pdf(String externalId, RequestCredentials credentials) {
        if (credentials.bearer() == null) {
            throw GaimeException.missingToken();
        }
        Instant deadline = clock.instant().plus(properties.timeBudget());
        String key = DocumentCache.key(credentials, externalId);
        PdfPreparation preparation;
        synchronized (pdfPreparations) {
            preparation = pdfPreparations.computeIfAbsent(key, k -> new PdfPreparation());
            preparation.users++;
        }
        try {
            return pdf(externalId, credentials, key, preparation, deadline);
        } finally {
            synchronized (pdfPreparations) {
                preparation.users--;
                trimPdfPreparations();
            }
        }
    }

    private Optional<byte[]> pdf(String externalId, RequestCredentials credentials, String key,
                                 PdfPreparation preparation, Instant deadline) {
        synchronized (preparation) {
            try {
                byte[] pdf = preparation.taskId == null ? null : resume(preparation, credentials, deadline);
                if (pdf == null && preparation.taskId == null) {
                    OpenDocument document = open(externalId, credentials);
                    if (document.downloadTaskId == null) {
                        forget(key, preparation);
                        return Optional.of(checkedContent(facade.pdfContent(externalId, maxBytes(), credentials),
                                true));
                    }
                    preparation.taskId = document.downloadTaskId;
                    pdf = awaitDownload(preparation.taskId, credentials, deadline);
                }
                if (pdf == null) {
                    return Optional.empty();
                }
                forget(key, preparation);
                return Optional.of(checkedContent(pdf, true));
            } catch (RuntimeException e) {
                forget(key, preparation);
                throw e;
            }
        }
    }

    /** Suite d'une préparation ; {@code null} et tâche oubliée si la façade l'a expirée entre-temps. */
    private byte[] resume(PdfPreparation preparation, RequestCredentials credentials, Instant deadline) {
        try {
            return awaitDownload(preparation.taskId, credentials, deadline);
        } catch (GaimeException e) {
            if (e.kind() != GaimeException.Kind.NOT_FOUND) {
                throw e;
            }
            LOG.info("Préparation d'un document expirée par la façade : relancée");
            preparation.taskId = null;
            return null;
        }
    }

    /** Oublie les plus anciennes préparations inactives au-delà de la limite (sous le verrou de la map). */
    private void trimPdfPreparations() {
        var entries = pdfPreparations.values().iterator();
        while (pdfPreparations.size() > properties.cacheMaxEntries() && entries.hasNext()) {
            if (entries.next().users == 0) {
                entries.remove();
            }
        }
    }

    private void forget(String key, PdfPreparation preparation) {
        synchronized (pdfPreparations) {
            pdfPreparations.remove(key, preparation);
        }
    }

    /** Charge le PDF ; {@code false} si la préparation par la façade n'est pas terminée dans le budget de temps. */
    private boolean prepare(OpenDocument document, RequestCredentials credentials, Instant deadline) {
        if (document.downloadTaskId == null) {
            load(document, facade.pdfContent(document.details.externalId(), maxBytes(), credentials));
            return true;
        }
        byte[] pdf = awaitDownload(document.downloadTaskId, credentials, deadline);
        if (pdf == null) {
            return false;
        }
        document.downloadTaskId = null;
        load(document, pdf);
        return true;
    }

    /** Contenu préparé par la façade ; {@code null} si la préparation n'est pas terminée dans le budget de temps. */
    private byte[] awaitDownload(String taskId, RequestCredentials credentials, Instant deadline) {
        while (true) {
            GaimeDownloadTask task = facade.downloadTask(taskId, credentials);
            if (task.completed()) {
                return facade.downloadedContent(taskId, maxBytes(), credentials);
            }
            if (task.failed()) {
                LOG.warn("Préparation d'un document en échec par la façade");
                throw new GaimeException(GaimeException.Kind.UNAVAILABLE,
                        "La GED n'a pas pu préparer ce document. Réessayer plus tard.", null);
            }
            if (!pause(properties.downloadPollInterval(), deadline)) {
                return null;
            }
        }
    }

    /** Contrôle le contenu reçu ; un document vide est introuvable pour l'affichage, illisible pour la lecture. */
    private byte[] checkedContent(byte[] pdf, boolean display) {
        if (pdf.length > maxBytes()) {
            // Lecture interrompue par la façade : la taille réelle n'est pas connue.
            throw new DocumentReadException("Le document est trop volumineux pour être lu par ZIA (plus de "
                    + megabytes(maxBytes()) + " Mo).", null);
        }
        if (pdf.length == 0) {
            if (display) {
                throw new GaimeException(GaimeException.Kind.NOT_FOUND, EMPTY, null);
            }
            throw new DocumentReadException(EMPTY, null);
        }
        return pdf;
    }

    private void load(OpenDocument document, byte[] pdf) {
        checkedContent(pdf, false);
        document.load(PdfPages.parse(pdf, properties.minTextChars(), maxPageChars(),
                properties.maxDocumentChars()));
        boolean ocrAvailable = ocr.available();
        for (int number = 1; number <= document.pages.pageCount(); number++) {
            if (!document.pages.extracted(number)) {
                document.unreadable.put(number, TEXT_LIMIT);
            } else if (document.pages.scanned(number) && !ocrAvailable) {
                document.unreadable.put(number, OCR_UNAVAILABLE);
            }
        }
        document.pdf = pdf;
        document.releasePdfIfDone();
    }

    /** Un caractère de plus que le budget d'un appel : la page renvoyée est alors signalée tronquée. */
    private int maxPageChars() {
        return properties.maxChars() + 1;
    }

    /** Texte gardé (natif et OCR) au moins égal à la limite du document. */
    private boolean textLimitReached(OpenDocument document) {
        return document.textChars() >= properties.maxDocumentChars();
    }

    private long maxBytes() {
        return properties.maxSize().toBytes();
    }

    private DocumentReadException tooLarge(long size) {
        return new DocumentReadException("Le document est trop volumineux pour être lu par ZIA (" + megabytes(size)
                + " Mo, maximum " + megabytes(properties.maxSize().toBytes()) + " Mo).", null);
    }

    private static long megabytes(long bytes) {
        return Math.max(1, Math.round((double) bytes / MEGABYTE));
    }

    /** OCR en cours (lancé par un appel précédent) puis, s'il est terminé, OCR des pages numérisées à lire. */
    private void readScannedPages(OpenDocument document, int fromPage, RequestCredentials credentials,
                                  Instant deadline) {
        for (int round = 0; round < 2; round++) {
            if (document.ocrJobId == null && !submitOcr(document, fromPage, credentials)) {
                return;
            }
            if (!pollOcr(document, credentials, deadline)) {
                return;
            }
        }
    }

    /** Lance l'OCR des prochaines pages numérisées ; {@code false} s'il n'y en a pas. */
    private boolean submitOcr(OpenDocument document, int fromPage, RequestCredentials credentials) {
        if (textLimitReached(document)) {
            // Comme pour le texte natif : au-delà de la limite du document, les pages restantes ne sont pas lues.
            for (int number = 1; number <= document.pages.pageCount(); number++) {
                if (document.awaitsOcr(number)) {
                    document.unreadable.put(number, TEXT_LIMIT);
                }
            }
            document.releasePdfIfDone();
            return false;
        }
        List<Integer> batch = new ArrayList<>();
        int chars = 0;
        for (int number = fromPage; number <= document.pages.pageCount()
                && batch.size() < properties.ocrBatchPages() && chars < properties.maxChars(); number++) {
            if (document.awaitsOcr(number)) {
                batch.add(number);
            } else {
                String text = document.text(number);
                chars += (text == null ? 0 : text.length()) + PAGE_OVERHEAD_CHARS;
            }
        }
        if (batch.isEmpty()) {
            return false;
        }
        try {
            document.ocrJobId = ocr.submit(document.pdf, filename(document.details), batch, credentials);
            document.ocrPending.addAll(batch);
            return true;
        } catch (RuntimeException e) {
            LOG.warn("read_insured_document : OCR indisponible ({})", e.getClass().getSimpleName());
            LOG.debug("read_insured_document : OCR indisponible", e);
            batch.forEach(number -> document.unreadable.put(number, OCR_FAILED));
            document.releasePdfIfDone();
            return false;
        }
    }

    /** Suit le job d'OCR jusqu'à sa fin ou l'échéance ; {@code true} s'il est terminé. */
    private boolean pollOcr(OpenDocument document, RequestCredentials credentials, Instant deadline) {
        while (true) {
            DocumentOcr.Progress progress;
            try {
                progress = ocr.progress(document.ocrJobId, credentials);
            } catch (RuntimeException e) {
                LOG.warn("read_insured_document : suivi de l'OCR en échec ({})", e.getClass().getSimpleName());
                LOG.debug("read_insured_document : suivi de l'OCR en échec", e);
                finishOcr(document);
                return false;
            }
            for (Map.Entry<Integer, String> page : new TreeMap<>(progress.texts()).entrySet()) {
                if (!document.ocrPending.remove(page.getKey())) {
                    continue;
                }
                if (textLimitReached(document)) {
                    document.unreadable.put(page.getKey(), TEXT_LIMIT);
                } else {
                    document.putOcrText(page.getKey(),
                            PdfPages.cap(PdfPages.clean(page.getValue()), maxPageChars()));
                }
            }
            for (Integer page : progress.failedPages()) {
                if (document.ocrPending.remove(page)) {
                    document.unreadable.put(page, OCR_FAILED);
                }
            }
            if (progress.finished() || document.ocrPending.isEmpty()) {
                finishOcr(document);
                return true;
            }
            if (!pause(properties.ocrPollInterval(), deadline)) {
                return false;
            }
        }
    }

    private static void finishOcr(OpenDocument document) {
        document.ocrPending.forEach(page -> document.unreadable.put(page, OCR_FAILED));
        document.ocrPending.clear();
        document.ocrJobId = null;
        document.releasePdfIfDone();
    }

    private boolean pause(Duration interval, Instant deadline) {
        if (clock.instant().plus(interval).isAfter(deadline)) {
            return false;
        }
        try {
            sleeper.sleep(interval);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private DocumentExcerpt excerpt(OpenDocument document, int fromPage) {
        List<DocumentExcerpt.Page> pages = new ArrayList<>();
        int chars = 0;
        int maxChars = properties.maxChars();
        for (int number = fromPage; number <= document.pages.pageCount(); number++) {
            if (document.awaitsOcr(number)) {
                // Sans job en cours, la page n'a pas été soumise (budget de l'appel atteint) : simple suite.
                return new DocumentExcerpt(document.details, document.pages.pageCount(), fromPage, pages, number,
                        document.ocrJobId != null ? DocumentExcerpt.Pending.OCR_RUNNING : DocumentExcerpt.Pending.NONE);
            }
            String text = document.text(number);
            int length = text == null ? 0 : text.length();
            if (!pages.isEmpty() && chars + length + PAGE_OVERHEAD_CHARS > maxChars) {
                return new DocumentExcerpt(document.details, document.pages.pageCount(), fromPage, pages, number,
                        DocumentExcerpt.Pending.NONE);
            }
            boolean truncated = length > maxChars;
            pages.add(new DocumentExcerpt.Page(number, truncated ? text.substring(0, maxChars) : text,
                    document.ocrTexts.containsKey(number), truncated, document.unreadable.get(number)));
            chars += Math.min(length, maxChars) + PAGE_OVERHEAD_CHARS;
        }
        return new DocumentExcerpt(document.details, document.pages.pageCount(), fromPage, pages, null,
                DocumentExcerpt.Pending.NONE);
    }

    private static String filename(GaimeDocumentDetails details) {
        return UNSAFE_FILENAME_CHARS.matcher(details.externalId()).replaceAll("_") + ".pdf";
    }
}
