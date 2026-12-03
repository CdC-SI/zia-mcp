package zas.admin.zia.mcp.gaime;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.LocalDate;

/**
 * Document d'un dossier, tel que renvoyé par la façade Gaime ({@code DocumentDTO}, champs utiles seulement).
 *
 * @param externalId   identifiant du document pour la façade
 * @param documentDate date du document
 * @param nbPages      nombre de pages
 * @param documentType code du type de document (clé des libellés de {@code /api/documents/types})
 * @param externalType type externe (formulaire de l'application source), souvent vide
 * @param comment      commentaire saisi à l'archivage
 * @param description  description
 * @param businessItem domaine métier (droits d'accès)
 * @param deleted      document supprimé
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record GaimeDocument(
        String externalId,
        LocalDate documentDate,
        int nbPages,
        String documentType,
        String externalType,
        String comment,
        String description,
        String businessItem,
        boolean deleted) {
}
