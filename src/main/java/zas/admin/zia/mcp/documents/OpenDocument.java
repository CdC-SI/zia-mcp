package zas.admin.zia.mcp.documents;

import zas.admin.zia.mcp.gaime.GaimeDocumentDetails;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Document ouvert par {@link DocumentReader} et gardé en cache pour la lecture des pages suivantes : préparation par
 * la façade, texte des pages, OCR en cours. Accès sous le verrou de l'instance.
 */
final class OpenDocument {

    final GaimeDocumentDetails details;
    /** Préparation asynchrone en cours par la façade (document volumineux). */
    String downloadTaskId;
    /** PDF gardé tant que des pages numérisées restent à lire par OCR (lu sans verrou par {@link DocumentCache}). */
    volatile byte[] pdf;
    PdfPages pages;
    /** Textes OCR ; ajout par {@link #putOcrText} pour comptabiliser leur taille. */
    final Map<Integer, String> ocrTexts = new HashMap<>();
    /** Pages qui ne seront pas lues, avec la raison. */
    final Map<Integer, String> unreadable = new HashMap<>();
    String ocrJobId;
    final Set<Integer> ocrPending = new TreeSet<>();
    /** Caractères de texte gardés (natif et OCR), lus sans verrou par {@link DocumentCache}. */
    private final AtomicLong textChars = new AtomicLong();

    OpenDocument(GaimeDocumentDetails details) {
        this.details = details;
    }

    boolean loaded() {
        return pages != null;
    }

    void load(PdfPages pages) {
        this.pages = pages;
        textChars.set(pages.textChars());
    }

    void putOcrText(int number, String text) {
        String previous = ocrTexts.put(number, text);
        textChars.addAndGet(text.length() - (previous == null ? 0L : previous.length()));
    }

    long textChars() {
        return textChars.get();
    }

    /** Texte de la page (natif ou OCR), {@code null} s'il n'est pas (encore) connu. */
    String text(int number) {
        String text = pages.text(number);
        return text != null ? text : ocrTexts.get(number);
    }

    /** Page numérisée dont le texte reste à obtenir par OCR. */
    boolean awaitsOcr(int number) {
        return pages.scanned(number) && !ocrTexts.containsKey(number) && !unreadable.containsKey(number);
    }

    /** Libère le PDF si plus aucune page n'attend l'OCR. */
    void releasePdfIfDone() {
        if (pdf == null || ocrJobId != null) {
            return;
        }
        for (int number = 1; number <= pages.pageCount(); number++) {
            if (awaitsOcr(number)) {
                return;
            }
        }
        pdf = null;
    }

    /** PDF et textes gardés (2 octets par caractère). */
    long retainedBytes() {
        byte[] retained = pdf;
        return (retained == null ? 0 : retained.length) + 2 * textChars.get();
    }
}
