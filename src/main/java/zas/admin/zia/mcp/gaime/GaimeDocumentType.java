package zas.admin.zia.mcp.gaime;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.Map;
import java.util.stream.Collectors;

/**
 * Type de document de la façade Gaime ({@code GET /api/documents/types}).
 *
 * @param documentType code du type
 * @param labels       libellés non vides par langue ({@code fr}, {@code de}, {@code it}, {@code en})
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record GaimeDocumentType(String documentType, Map<String, String> labels) {

    public GaimeDocumentType {
        labels = labels == null ? Map.of() : labels.entrySet().stream()
                .filter(entry -> entry.getKey() != null && entry.getValue() != null && !entry.getValue().isBlank())
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
    }
}
