package zas.admin.zia.mcp.documents;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Lecture des documents du dossier GED ({@code read_insured_document}).
 *
 * @param maxChars              caractères de texte renvoyés au plus par appel (pages entières, sauf une première page
 *                              plus longue, tronquée)
 * @param timeBudget            durée maximale d'un appel (préparation du document et OCR compris), à garder sous le
 *                              timeout des requêtes MCP du backend ; au-delà, les pages prêtes sont renvoyées
 * @param directDownloadMaxSize taille au-delà de laquelle le document est préparé de façon asynchrone par la façade
 * @param maxSize               taille maximale d'un document lu
 * @param downloadPollInterval  intervalle de suivi d'une préparation asynchrone
 * @param ocrPollInterval       intervalle de suivi d'un OCR
 * @param ocrBatchPages         pages numérisées envoyées au plus par demande d'OCR
 * @param minTextChars          lettres et chiffres en dessous desquels une page contenant une image est considérée
 *                              comme numérisée (OCR)
 * @param cacheTtl              durée de vie d'un document ouvert (texte, OCR en cours) pour la lecture des pages suivantes
 * @param cacheMaxEntries       documents ouverts gardés au plus
 * @param cacheMaxSize          taille cumulée au plus des documents ouverts gardés (PDF en attente d'OCR et
 *                              textes, 2 octets par caractère)
 * @param maxDocumentChars      caractères de texte (natif et OCR) gardés au plus pour un document, chaque page étant
 *                              bornée à {@code maxChars} ; les pages suivantes ne sont pas lues
 */
@Validated
@ConfigurationProperties("zia.documents")
public record DocumentReadingProperties(
        @DefaultValue("24000") @Min(1000) int maxChars,
        @NotNull @DefaultValue("30s") Duration timeBudget,
        @NotNull @DefaultValue("10MB") DataSize directDownloadMaxSize,
        @NotNull @DefaultValue("50MB") DataSize maxSize,
        @NotNull @DefaultValue("1s") Duration downloadPollInterval,
        @NotNull @DefaultValue("2s") Duration ocrPollInterval,
        @DefaultValue("8") @Min(1) int ocrBatchPages,
        @DefaultValue("20") @Min(0) int minTextChars,
        @NotNull @DefaultValue("15m") Duration cacheTtl,
        @DefaultValue("20") @Min(1) int cacheMaxEntries,
        @NotNull @DefaultValue("200MB") DataSize cacheMaxSize,
        @DefaultValue("2000000") @Min(1000) long maxDocumentChars) {
}
