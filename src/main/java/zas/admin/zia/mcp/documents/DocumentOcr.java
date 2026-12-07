package zas.admin.zia.mcp.documents;

import zas.admin.zia.mcp.transport.RequestCredentials;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * OCR des pages numérisées d'un PDF, avec les droits de l'utilisateur. Implémentation interne : service OCR de
 * zia-translation ({@code src/internal}) ; repli : {@link UnavailableDocumentOcr} (pages numérisées non lues).
 * Les échecs sont des exceptions (runtime) : le lecteur signale alors les pages concernées comme illisibles.
 */
public interface DocumentOcr {

    /** {@code false} : aucun OCR disponible, les pages numérisées ne sont pas lues. */
    boolean available();

    /**
     * Lance l'OCR de pages d'un PDF.
     *
     * @param pages pages à lire (à partir de 1)
     * @return identifiant du job, à suivre par {@link #progress}
     */
    String submit(byte[] pdf, String filename, List<Integer> pages, RequestCredentials credentials);

    /** Avancement d'un job lancé par {@link #submit} (pages déjà lues comprises). */
    Progress progress(String jobId, RequestCredentials credentials);

    /**
     * @param texts       texte des pages lues, par numéro de page
     * @param failedPages pages que l'OCR n'a pas pu lire
     * @param finished    job terminé : les pages demandées absentes de {@code texts} ne seront pas lues
     */
    record Progress(Map<Integer, String> texts, Set<Integer> failedPages, boolean finished) {

        public Progress {
            texts = Map.copyOf(texts);
            failedPages = Set.copyOf(failedPages);
        }
    }
}
