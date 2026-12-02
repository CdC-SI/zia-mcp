package zas.admin.zia.mcp.gaime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import zas.admin.zia.mcp.transport.RequestCredentials;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Libellés des types de documents Gaime, chargés depuis la façade (avec le jeton de l'utilisateur courant, la liste ne
 * dépend pas de l'utilisateur) et gardés en cache. Un échec de chargement n'empêche pas l'outil de répondre : les
 * libellés déjà connus (ou, à défaut, les codes) sont utilisés et le chargement est retenté une minute plus tard.
 */
public class DocumentTypeCatalog {

    static final Duration RETRY_AFTER_FAILURE = Duration.ofMinutes(1);

    private static final Logger LOG = LoggerFactory.getLogger(DocumentTypeCatalog.class);
    private static final List<String> FALLBACK_LANGUAGES = List.of("fr", "de", "it", "en");

    private final GaimeFacade facade;
    private final Duration ttl;
    private final Clock clock;

    private Map<String, Map<String, String>> labelsByCode = Map.of();
    private Instant expiresAt = Instant.MIN;

    public DocumentTypeCatalog(GaimeFacade facade, Duration ttl, Clock clock) {
        this.facade = facade;
        this.ttl = ttl;
        this.clock = clock;
    }

    /** Libellés dans la langue de l'utilisateur (rechargés si le cache a expiré). */
    public Labels labels(RequestCredentials credentials) {
        return new Labels(snapshot(credentials), credentials.language());
    }

    private synchronized Map<String, Map<String, String>> snapshot(RequestCredentials credentials) {
        Instant now = clock.instant();
        if (now.isBefore(expiresAt)) {
            return labelsByCode;
        }
        try {
            Map<String, Map<String, String>> loaded = new HashMap<>();
            for (GaimeDocumentType type : facade.documentTypes(credentials)) {
                if (type.documentType() != null) {
                    loaded.put(type.documentType(), type.labels());
                }
            }
            labelsByCode = Map.copyOf(loaded);
            expiresAt = now.plus(ttl);
        } catch (RuntimeException e) {
            LOG.warn("Libellés des types de documents Gaime indisponibles ({}) : codes affichés à la place",
                    e.getMessage());
            expiresAt = now.plus(ttl.compareTo(RETRY_AFTER_FAILURE) < 0 ? ttl : RETRY_AFTER_FAILURE);
        }
        return labelsByCode;
    }

    /** Libellés des types pour une langue, avec repli sur les autres langues puis sur le code. */
    public record Labels(Map<String, Map<String, String>> byCode, String language) {

        /** Libellé du type {@code code}, ou le code lui-même s'il est inconnu ({@code ""} si le code est absent). */
        public String of(String code) {
            if (code == null) {
                return "";
            }
            Map<String, String> labels = byCode.getOrDefault(code, Map.of());
            String label = labels.get(language);
            if (label != null) {
                return label;
            }
            return FALLBACK_LANGUAGES.stream().map(labels::get).filter(java.util.Objects::nonNull).findFirst()
                    .orElse(code);
        }
    }
}
