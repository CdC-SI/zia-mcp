package zas.admin.zia.mcp.gaime;

import zas.admin.zia.mcp.navs.Navs;
import zas.admin.zia.mcp.transport.RequestCredentials;

import java.util.List;

/** Façade Gaime, appelée avec les droits de l'utilisateur (jeton Blue de {@link RequestCredentials}). */
public interface GaimeFacade {

    /**
     * Documents du dossier de l'assuré visibles par l'utilisateur (supprimés compris, dans l'ordre de la façade).
     *
     * @throws GaimeException jeton absent ou refusé, droits insuffisants, façade indisponible
     */
    List<GaimeDocument> findDocuments(Navs navs, RequestCredentials credentials);

    /**
     * Types de documents et leurs libellés.
     *
     * @throws GaimeException jeton absent ou refusé, droits insuffisants, façade indisponible
     */
    List<GaimeDocumentType> documentTypes(RequestCredentials credentials);

    /**
     * Métadonnées d'un document (dont la taille du fichier d'origine).
     *
     * @throws GaimeException document inconnu ({@link GaimeException.Kind#NOT_FOUND}), jeton absent ou refusé, droits
     *                        insuffisants, façade indisponible
     */
    GaimeDocumentDetails document(String externalId, RequestCredentials credentials);

    /**
     * Contenu d'un document converti en PDF, téléchargé directement (documents de taille raisonnable).
     *
     * @param maxBytes lecture interrompue au-delà : au plus {@code maxBytes + 1} octets sont renvoyés (contenu tronqué,
     *                 à refuser par l'appelant)
     * @throws GaimeException comme {@link #document}
     */
    byte[] pdfContent(String externalId, long maxBytes, RequestCredentials credentials);

    /**
     * Demande la préparation asynchrone du PDF d'un document volumineux.
     *
     * @return identifiant de la tâche, à suivre par {@link #downloadTask}
     * @throws GaimeException comme {@link #document}
     */
    String requestPdfDownload(String externalId, RequestCredentials credentials);

    /**
     * État d'une préparation demandée par {@link #requestPdfDownload}.
     *
     * @throws GaimeException tâche inconnue ou expirée ({@link GaimeException.Kind#NOT_FOUND}), façade indisponible
     */
    GaimeDownloadTask downloadTask(String taskId, RequestCredentials credentials);

    /**
     * PDF préparé par une tâche terminée ({@link GaimeDownloadTask#completed()}).
     *
     * @param maxBytes comme pour {@link #pdfContent}
     * @throws GaimeException comme {@link #downloadTask}
     */
    byte[] downloadedContent(String taskId, long maxBytes, RequestCredentials credentials);
}
