package zas.admin.zia.mcp.gaime;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.LocalDate;

/**
 * Métadonnées d'un document ({@code GET /api/documents/{externalId}}, {@code DocumentDTO} de la façade Gaime).
 *
 * @param externalId    identifiant du document pour la façade
 * @param documentDate  date du document
 * @param nbPages       nombre de pages selon la GED
 * @param documentType  code du type de document
 * @param description   description
 * @param businessItem  domaine métier (droits d'accès)
 * @param deleted       document supprimé
 * @param filename      nom du fichier d'origine
 * @param contentLength taille du fichier d'origine en octets, {@code null} si inconnue
 * @param mimeType      type MIME du fichier d'origine
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record GaimeDocumentDetails(
        String externalId,
        LocalDate documentDate,
        int nbPages,
        String documentType,
        String description,
        String businessItem,
        boolean deleted,
        String filename,
        Long contentLength,
        String mimeType) {
}
