package zas.admin.zia.mcp.tools;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;
import zas.admin.zia.mcp.gaime.DocumentTypeCatalog;
import zas.admin.zia.mcp.gaime.GaimeDocument;
import zas.admin.zia.mcp.gaime.GaimeException;
import zas.admin.zia.mcp.gaime.GaimeFacade;
import zas.admin.zia.mcp.navs.Navs;
import zas.admin.zia.mcp.transport.RequestCredentials;

import java.text.Normalizer;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Outil {@value #NAME} : documents du dossier GED (Gaime) d'un assuré, avec les droits de l'utilisateur. La façade ne
 * trie ni ne filtre par date : exclusion des documents supprimés, filtres, tri et troncature se font ici.
 */
@Component
public class InsuredDocumentsTool {

    public static final String NAME = "list_insured_documents";

    static final int DEFAULT_LIMIT = 50;
    static final int MAX_LIMIT = 200;
    static final int MAX_FIELD_LENGTH = 200;

    private static final Logger LOG = LoggerFactory.getLogger(InsuredDocumentsTool.class);
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Pattern DIACRITICS = Pattern.compile("\\p{M}");
    private static final String HEADER = "date | type | type_code | description | comment | pages | business_item | external_id";
    private static final Comparator<GaimeDocument> MOST_RECENT_FIRST = Comparator
            .comparing(GaimeDocument::documentDate, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(GaimeDocument::externalId, Comparator.nullsLast(Comparator.naturalOrder()));

    private final GaimeFacade facade;
    private final DocumentTypeCatalog typeCatalog;

    public InsuredDocumentsTool(GaimeFacade facade, DocumentTypeCatalog typeCatalog) {
        this.facade = facade;
        this.typeCatalog = typeCatalog;
    }

    @McpTool(name = NAME,
            title = "Documents du dossier (GED)",
            description = """
                    Liste les documents du dossier GED (Gaime) d'un assuré identifié par son numéro AVS (NAVS), avec \
                    les droits de l'utilisateur. Renvoie les métadonnées (date, type, description, commentaire, nombre \
                    de pages, domaine, identifiant), du plus récent au plus ancien, sans le contenu des documents. \
                    À utiliser uniquement avec un NAVS écrit par l'utilisateur dans la conversation ; ne jamais \
                    deviner ni compléter un NAVS. Filtres facultatifs : type de document et période.""",
            annotations = @McpTool.McpAnnotations(title = "Documents du dossier (GED)", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public CallToolResult listInsuredDocuments(
            @McpToolParam(required = true, description = "NAVS de l'assuré : 13 chiffres commençant par 756, avec ou "
                    + "sans points (ex. 756.1234.5678.97).") String navs,
            @McpToolParam(required = false, description = "Filtre facultatif sur le type de document : code du type "
                    + "ou partie de son libellé (ex. « décision »).") String documentType,
            @McpToolParam(required = false, description = "Début facultatif de la période (incluse), format "
                    + "AAAA-MM-JJ.") String from,
            @McpToolParam(required = false, description = "Fin facultative de la période (incluse), format "
                    + "AAAA-MM-JJ.") String to,
            @McpToolParam(required = false, description = "Nombre maximal de documents renvoyés (défaut "
                    + DEFAULT_LIMIT + ", maximum " + MAX_LIMIT + ").") Integer limit,
            McpTransportContext transportContext) {
        RequestCredentials credentials = RequestCredentials.from(transportContext);
        return credentials.withCorrelation(() -> list(navs, documentType, from, to, limit, credentials));
    }

    CallToolResult list(String rawNavs, String documentType, String rawFrom, String rawTo, Integer rawLimit,
                        RequestCredentials credentials) {
        Navs navs;
        LocalDate from;
        LocalDate to;
        try {
            navs = parseNavs(rawNavs);
            from = parseDate("from", rawFrom);
            to = parseDate("to", rawTo);
        } catch (IllegalArgumentException e) {
            return text("<error>" + e.getMessage() + "</error>");
        }
        if (from != null && to != null && from.isAfter(to)) {
            return text("<error>Période vide : from est postérieur à to.</error>");
        }
        if (rawLimit != null && rawLimit < 1) {
            return text("<error>Paramètre limit invalide : entre 1 et " + MAX_LIMIT + ".</error>");
        }
        int limit = rawLimit == null ? DEFAULT_LIMIT : Math.min(rawLimit, MAX_LIMIT);
        String typeFilter = documentType == null || documentType.isBlank() ? null : documentType.strip();

        try {
            List<GaimeDocument> documents = facade.findDocuments(navs, credentials).stream()
                    .filter(document -> !document.deleted())
                    .toList();
            DocumentTypeCatalog.Labels labels = documents.isEmpty() ? null : typeCatalog.labels(credentials);
            List<GaimeDocument> matching = documents.stream()
                    .filter(inPeriod(from, to))
                    .filter(ofType(typeFilter, labels))
                    .sorted(MOST_RECENT_FIRST)
                    .toList();
            LOG.info("{} : {} document(s) dans le dossier, {} retenu(s)", NAME, documents.size(), matching.size());
            LOG.debug("{} : NAVS {}", NAME, navs);
            if (matching.isEmpty() && typeFilter != null && labels != null && !labels.available()
                    && documents.stream().anyMatch(inPeriod(from, to))) {
                // Sans libellés, le filtre n'a porté que sur les codes : une absence ne serait pas fiable.
                return error("Les libellés des types de documents de la GED sont momentanément indisponibles : "
                        + "le filtre de type « " + cell(typeFilter) + " » n'a pu être comparé qu'aux codes de type. "
                        + "Réessayer plus tard, filtrer par code de type (colonne type_code) ou relancer sans filtre "
                        + "de type.");
            }
            DocumentList structured = DocumentList.of(navs, matching, limit, labels);
            if (matching.isEmpty()) {
                return structured(noDocument(navs, typeFilter, from, to, documents.isEmpty()), structured);
            }
            return structured(render(navs, typeFilter, from, to, matching, limit, labels), structured);
        } catch (GaimeException e) {
            return error(e.getMessage());
        } catch (RuntimeException e) {
            // Le message et les causes peuvent contenir des données de l'assuré : détail en DEBUG seulement.
            LOG.error("{} : erreur inattendue ({})", NAME, e.getClass().getSimpleName());
            LOG.debug("{} : erreur inattendue", NAME, e);
            return error("Erreur inattendue de zia-mcp lors de la consultation de la GED.");
        }
    }

    private static Navs parseNavs(String raw) {
        try {
            return Navs.parse(raw);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("NAVS invalide : " + e.getMessage()
                    + ". Demander à l'utilisateur de vérifier le numéro AVS.", e);
        }
    }

    private static LocalDate parseDate(String name, String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(raw.strip());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Paramètre " + name + " invalide : date attendue au format AAAA-MM-JJ.", e);
        }
    }

    private static Predicate<GaimeDocument> inPeriod(LocalDate from, LocalDate to) {
        return document -> {
            if (from == null && to == null) {
                return true;
            }
            LocalDate date = document.documentDate();
            return date != null && (from == null || !date.isBefore(from)) && (to == null || !date.isAfter(to));
        };
    }

    private static Predicate<GaimeDocument> ofType(String filter, DocumentTypeCatalog.Labels labels) {
        if (filter == null) {
            return document -> true;
        }
        String normalizedFilter = normalize(filter);
        return document -> filter.equalsIgnoreCase(document.documentType())
                || filter.equalsIgnoreCase(document.externalType())
                || (labels.available()
                    && normalize(labels.of(document.documentType())).contains(normalizedFilter));
    }

    private static String normalize(String value) {
        return DIACRITICS.matcher(Normalizer.normalize(value, Normalizer.Form.NFD)).replaceAll("")
                .toLowerCase(Locale.ROOT).strip();
    }

    private static String noDocument(Navs navs, String typeFilter, LocalDate from, LocalDate to, boolean emptyFolder) {
        String reason = emptyFolder
                ? "Aucun document visible par l'utilisateur dans le dossier GED de l'assuré " + navs + "."
                : "Aucun document du dossier GED de l'assuré " + navs + " ne correspond aux critères"
                + criteria(typeFilter, from, to) + ".";
        return "<no_document_found>" + reason + "</no_document_found>";
    }

    private static String criteria(String typeFilter, LocalDate from, LocalDate to) {
        StringBuilder criteria = new StringBuilder();
        if (typeFilter != null) {
            criteria.append(" type « ").append(cell(typeFilter)).append(" »");
        }
        if (from != null || to != null) {
            criteria.append(" période ").append(from == null ? "…" : from).append(" à ").append(to == null ? "…" : to);
        }
        return criteria.isEmpty() ? "" : " (" + criteria.toString().strip() + ")";
    }

    private static String render(Navs navs, String typeFilter, LocalDate from, LocalDate to,
                                 List<GaimeDocument> matching, int limit, DocumentTypeCatalog.Labels labels) {
        List<GaimeDocument> returned = matching.subList(0, Math.min(limit, matching.size()));
        boolean truncated = returned.size() < matching.size();
        StringBuilder out = new StringBuilder("<insured_documents navs=\"").append(navs).append('"');
        if (typeFilter != null) {
            out.append(" document_type=\"").append(attribute(typeFilter)).append('"');
        }
        if (from != null) {
            out.append(" from=\"").append(from).append('"');
        }
        if (to != null) {
            out.append(" to=\"").append(to).append('"');
        }
        out.append(" total=\"").append(matching.size()).append("\" returned=\"").append(returned.size())
                .append("\" truncated=\"").append(truncated).append("\">\n")
                .append(HEADER).append('\n');
        for (GaimeDocument document : returned) {
            out.append(document.documentDate() == null ? "-" : document.documentDate()).append(" | ")
                    .append(cell(labels.of(document.documentType()))).append(" | ")
                    .append(cell(document.documentType())).append(" | ")
                    .append(cell(document.description())).append(" | ")
                    .append(cell(document.comment())).append(" | ")
                    .append(document.nbPages()).append(" | ")
                    .append(cell(document.businessItem())).append(" | ")
                    .append(cell(document.externalId())).append('\n');
        }
        if (truncated) {
            out.append("Liste tronquée : les ").append(returned.size()).append(" documents les plus récents sur ")
                    .append(matching.size()).append(". Préciser une période (from, to) ou un type pour affiner.\n");
        }
        return out.append("</insured_documents>").toString();
    }

    /** Valeur d'une cellule : une ligne, sans séparateur de colonne ni balise, longueur bornée. */
    static String cell(String value) {
        if (value == null || value.isBlank()) {
            return "-";
        }
        String sanitized = WHITESPACE.matcher(value).replaceAll(" ").strip()
                .replace('|', '/').replace('<', '‹').replace('>', '›');
        return sanitized.length() <= MAX_FIELD_LENGTH ? sanitized : sanitized.substring(0, MAX_FIELD_LENGTH - 1) + "…";
    }

    private static String attribute(String value) {
        return cell(value).replace("&", "&amp;").replace("\"", "&quot;");
    }

    private static CallToolResult text(String content) {
        return CallToolResult.builder().addTextContent(content).build();
    }

    private static CallToolResult structured(String content, Object structuredContent) {
        return CallToolResult.builder().addTextContent(content).structuredContent(structuredContent).build();
    }

    /**
     * Contenu structuré du résultat, pour un appel direct par le backend (panneau « Dossier ») : mêmes documents que
     * le texte, valeurs non abrégées.
     */
    public record DocumentList(String navs, int total, int returned, boolean truncated, List<DocumentItem> documents) {

        static DocumentList of(Navs navs, List<GaimeDocument> matching, int limit, DocumentTypeCatalog.Labels labels) {
            List<DocumentItem> returned = matching.stream().limit(limit)
                    .map(document -> DocumentItem.of(document, labels))
                    .toList();
            return new DocumentList(navs.toString(), matching.size(), returned.size(),
                    returned.size() < matching.size(), returned);
        }
    }

    /** Document de {@link DocumentList} ; {@code type} : libellé du type (son code s'il est inconnu). */
    public record DocumentItem(String externalId, String date, String type, String typeCode, String description,
                               String comment, int pages, String businessItem) {

        static DocumentItem of(GaimeDocument document, DocumentTypeCatalog.Labels labels) {
            String label = labels.of(document.documentType());
            return new DocumentItem(document.externalId(),
                    document.documentDate() == null ? null : document.documentDate().toString(),
                    label.isBlank() ? null : label, document.documentType(),
                    document.description(), document.comment(), document.nbPages(), document.businessItem());
        }
    }

    private static CallToolResult error(String message) {
        return CallToolResult.builder().isError(true).addTextContent(message).build();
    }
}
