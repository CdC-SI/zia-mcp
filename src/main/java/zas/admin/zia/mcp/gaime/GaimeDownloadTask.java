package zas.admin.zia.mcp.gaime;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Préparation asynchrone d'un document volumineux par la façade
 * ({@code GET /api/documents/download-requests/{taskId}}).
 *
 * @param taskId       identifiant de la tâche
 * @param status       {@code PENDING}, {@code PROCESSING}, {@code COMPLETED} ou {@code FAILED}
 * @param errorMessage cause de l'échec (jamais renvoyée au LLM)
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record GaimeDownloadTask(String taskId, String status, String errorMessage) {

    public static final String COMPLETED = "COMPLETED";
    public static final String FAILED = "FAILED";

    public boolean completed() {
        return COMPLETED.equals(status);
    }

    public boolean failed() {
        return FAILED.equals(status);
    }
}
