package zas.admin.zia.mcp.documents;

import zas.admin.zia.mcp.gaime.GaimeDocumentDetails;

import java.util.List;

/**
 * Extrait d'un document lu par {@link DocumentReader} : pages consécutives à partir de {@code fromPage}, dans la
 * limite des budgets de caractères et de temps.
 *
 * @param details      métadonnées du document
 * @param totalPages   nombre de pages du PDF ({@code 0} tant que le document est en préparation)
 * @param fromPage     première page demandée
 * @param pages        pages lues
 * @param nextFromPage page à demander pour la suite, {@code null} si le document a été lu jusqu'au bout
 * @param pending      lecture interrompue par une préparation ou un OCR en cours
 */
public record DocumentExcerpt(GaimeDocumentDetails details, int totalPages, int fromPage, List<Page> pages,
                              Integer nextFromPage, Pending pending) {

    public DocumentExcerpt {
        pages = List.copyOf(pages);
    }

    /** Travail en cours qui a interrompu la lecture avant le budget de caractères. */
    public enum Pending {
        NONE,
        /** Document volumineux en préparation par la façade : aucune page lue. */
        DOCUMENT_PREPARING,
        /** OCR de la page {@code nextFromPage} en cours. */
        OCR_RUNNING
    }

    /**
     * @param number           numéro de page (à partir de 1)
     * @param text             texte de la page, {@code null} si elle n'a pas pu être lue
     * @param ocr              texte obtenu par OCR (page numérisée)
     * @param truncated        texte tronqué au budget de caractères
     * @param unreadableReason raison pour laquelle la page n'a pas pu être lue
     */
    public record Page(int number, String text, boolean ocr, boolean truncated, String unreadableReason) {
    }
}
