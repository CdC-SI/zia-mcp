package zas.admin.zia.mcp.transport;

import io.modelcontextprotocol.common.McpTransportContext;
import org.slf4j.MDC;
import zas.admin.zia.mcp.observability.CorrelationIdFilter;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Données de la requête HTTP MCP utiles aux outils, extraites par {@link TransportContextConfig} dans le contexte de
 * transport : l'outil s'exécute hors du thread de la requête (pas de {@code SecurityContext} ni de MDC).
 *
 * @param bearer        valeur de l'en-tête {@code Blue} ({@code Bearer <jwt>}) à transmettre aux services appelés au
 *                      nom de l'utilisateur, {@code null} si absente
 * @param language      langue de l'utilisateur ({@code fr}, {@code de} ou {@code it}), d'après {@code Accept-Language}
 * @param correlationId identifiant {@code X-Correlation-Id} de la requête
 */
public record RequestCredentials(String bearer, String language, String correlationId) {

    public static final String BLUE_HEADER = "Blue";
    public static final String DEFAULT_LANGUAGE = "fr";

    static final String KEY_BEARER = "zia.bearer";
    static final String KEY_LANGUAGE = "zia.language";
    static final String KEY_CORRELATION = "zia.correlation";

    private static final Set<String> LANGUAGES = Set.of("fr", "de", "it");

    /** Données lues dans le contexte de transport de l'appel d'outil (valeurs par défaut si absentes). */
    public static RequestCredentials from(McpTransportContext context) {
        if (context == null) {
            return new RequestCredentials(null, DEFAULT_LANGUAGE, CorrelationIdFilter.resolve(null));
        }
        return new RequestCredentials(
                context.get(KEY_BEARER) instanceof String bearer && !bearer.isBlank() ? bearer : null,
                context.get(KEY_LANGUAGE) instanceof String language ? language : DEFAULT_LANGUAGE,
                CorrelationIdFilter.resolve(context.get(KEY_CORRELATION) instanceof String id ? id : null));
    }

    /** Contexte de transport portant ces données (valeurs {@code null} omises). */
    public McpTransportContext toTransportContext() {
        Map<String, Object> values = new HashMap<>();
        if (bearer != null) {
            values.put(KEY_BEARER, bearer);
        }
        values.put(KEY_LANGUAGE, language == null ? DEFAULT_LANGUAGE : language);
        if (correlationId != null) {
            values.put(KEY_CORRELATION, correlationId);
        }
        return McpTransportContext.create(values);
    }

    /**
     * Langue prise en charge de plus fort poids dans l'en-tête {@code Accept-Language} (ex. {@code de-CH,fr;q=0.8} →
     * {@code de} ; les langues de poids nul sont exclues), {@value #DEFAULT_LANGUAGE} sinon ou si l'en-tête est mal
     * formé.
     */
    public static String language(String acceptLanguage) {
        if (acceptLanguage == null || acceptLanguage.isBlank()) {
            return DEFAULT_LANGUAGE;
        }
        List<Locale.LanguageRange> ranges;
        try {
            // Triées par poids décroissant (ordre d'origine à poids égal).
            ranges = Locale.LanguageRange.parse(acceptLanguage.replace('_', '-'));
        } catch (IllegalArgumentException malformed) {
            return DEFAULT_LANGUAGE;
        }
        return ranges.stream()
                .filter(range -> range.getWeight() > 0)
                .map(range -> range.getRange().split("-")[0].toLowerCase(Locale.ROOT))
                .filter(LANGUAGES::contains)
                .findFirst()
                .orElse(DEFAULT_LANGUAGE);
    }

    /** Exécute {@code action} avec l'identifiant de corrélation dans le MDC (logs et appels sortants). */
    public <T> T withCorrelation(Supplier<T> action) {
        String previous = MDC.get(CorrelationIdFilter.MDC_KEY);
        MDC.put(CorrelationIdFilter.MDC_KEY, correlationId);
        try {
            return action.get();
        } finally {
            if (previous == null) {
                MDC.remove(CorrelationIdFilter.MDC_KEY);
            } else {
                MDC.put(CorrelationIdFilter.MDC_KEY, previous);
            }
        }
    }
}
