package zas.admin.zia.mcp.gaime;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import zas.admin.zia.mcp.navs.Navs;
import zas.admin.zia.mcp.transport.RequestCredentials;

import java.util.List;
import java.util.function.Supplier;

/**
 * Client REST de la façade Gaime : chaque appel porte le jeton Blue de l'utilisateur, la façade applique ses droits
 * (accès applicatif, domaines métier). Le {@link RestClient} fourni porte l'URL de base, les timeouts et la
 * propagation de {@code X-Correlation-Id} (cf. {@link GaimeConfig}).
 */
public class GaimeFacadeClient implements GaimeFacade {

    static final String DOCUMENT_NOT_FOUND = "Document introuvable dans la GED (identifiant inconnu ou document "
            + "supprimé). Utiliser un external_id renvoyé par list_insured_documents.";
    static final String TASK_NOT_FOUND = "La préparation du document par la GED a expiré. Relancer la lecture du "
            + "document.";

    private static final Logger LOG = LoggerFactory.getLogger(GaimeFacadeClient.class);

    private static final ParameterizedTypeReference<List<GaimeDocument>> DOCUMENTS = new ParameterizedTypeReference<>() {};
    private static final ParameterizedTypeReference<List<GaimeDocumentType>> TYPES = new ParameterizedTypeReference<>() {};
    private static final String DOWNLOAD_REQUESTS = "/api/documents/download-requests";

    private final RestClient restClient;

    public GaimeFacadeClient(RestClient restClient) {
        this.restClient = restClient;
    }

    @Override
    public List<GaimeDocument> findDocuments(Navs navs, RequestCredentials credentials) {
        List<GaimeDocument> documents = call("documents", credentials, null, () -> restClient.get()
                .uri(uri -> uri.path("/api/documents").queryParam("navs", navs.digits()).build())
                .header(RequestCredentials.BLUE_HEADER, credentials.bearer())
                .retrieve()
                .body(DOCUMENTS));
        return documents == null ? List.of() : documents;
    }

    @Override
    public List<GaimeDocumentType> documentTypes(RequestCredentials credentials) {
        List<GaimeDocumentType> types = call("types", credentials, null, () -> restClient.get()
                .uri("/api/documents/types")
                .header(RequestCredentials.BLUE_HEADER, credentials.bearer())
                .retrieve()
                .body(TYPES));
        return types == null ? List.of() : types;
    }

    @Override
    public GaimeDocumentDetails document(String externalId, RequestCredentials credentials) {
        return required(call("document", credentials, DOCUMENT_NOT_FOUND, () -> restClient.get()
                .uri("/api/documents/{externalId}", externalId)
                .header(RequestCredentials.BLUE_HEADER, credentials.bearer())
                .retrieve()
                .body(GaimeDocumentDetails.class)), "document");
    }

    @Override
    public byte[] pdfContent(String externalId, RequestCredentials credentials) {
        return content(call("content", credentials, DOCUMENT_NOT_FOUND, () -> restClient.get()
                .uri(uri -> uri.path("/api/documents").queryParam("externalId", externalId)
                        .queryParam("pdf", true).build())
                .header(RequestCredentials.BLUE_HEADER, credentials.bearer())
                .retrieve()
                .body(byte[].class)));
    }

    @Override
    public String requestPdfDownload(String externalId, RequestCredentials credentials) {
        TaskReference task = required(call("download-request", credentials, DOCUMENT_NOT_FOUND, () -> restClient.post()
                .uri(uri -> uri.path(DOWNLOAD_REQUESTS).queryParam("externalId", externalId)
                        .queryParam("pdf", true).build())
                .header(RequestCredentials.BLUE_HEADER, credentials.bearer())
                .retrieve()
                .body(TaskReference.class)), "download-request");
        return required(task.taskId(), "download-request");
    }

    @Override
    public GaimeDownloadTask downloadTask(String taskId, RequestCredentials credentials) {
        return required(call("download-status", credentials, TASK_NOT_FOUND, () -> restClient.get()
                .uri(DOWNLOAD_REQUESTS + "/{taskId}", taskId)
                .header(RequestCredentials.BLUE_HEADER, credentials.bearer())
                .retrieve()
                .body(GaimeDownloadTask.class)), "download-status");
    }

    @Override
    public byte[] downloadedContent(String taskId, RequestCredentials credentials) {
        return content(call("download-content", credentials, TASK_NOT_FOUND, () -> restClient.get()
                .uri(DOWNLOAD_REQUESTS + "/{taskId}/content", taskId)
                .header(RequestCredentials.BLUE_HEADER, credentials.bearer())
                .retrieve()
                .body(byte[].class)));
    }

    /** Réponse de {@code POST /api/documents/download-requests}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record TaskReference(String taskId) {
    }

    private static <T> T required(T body, String operation) {
        if (body == null) {
            LOG.warn("Façade Gaime ({}) : réponse vide", operation);
            throw new GaimeException(GaimeException.Kind.UNAVAILABLE,
                    "La GED (façade Gaime) a renvoyé une réponse inattendue.", null);
        }
        return body;
    }

    private static byte[] content(byte[] body) {
        return body == null ? new byte[0] : body;
    }

    /** Appel de la façade ; {@code notFoundMessage} : message d'un 404 ({@code null} : erreur de la façade). */
    private static <T> T call(String operation, RequestCredentials credentials, String notFoundMessage,
                              Supplier<T> request) {
        if (credentials.bearer() == null) {
            throw GaimeException.missingToken();
        }
        try {
            return request.get();
        } catch (RestClientResponseException e) {
            LOG.warn("Façade Gaime ({}) : statut HTTP {}", operation, e.getStatusCode().value());
            throw fromStatus(e, notFoundMessage);
        } catch (ResourceAccessException e) {
            // Le message et les causes peuvent contenir l'URL (NAVS) ou des valeurs du dossier : DEBUG seulement.
            LOG.warn("Façade Gaime ({}) injoignable ({})", operation, rootCauseType(e));
            LOG.debug("Façade Gaime ({}) injoignable", operation, e);
            throw new GaimeException(GaimeException.Kind.UNAVAILABLE,
                    "La GED (façade Gaime) est injoignable ou ne répond pas à temps. Réessayer plus tard.", e);
        } catch (RestClientException e) {
            LOG.warn("Façade Gaime ({}) : réponse inattendue ({})", operation, rootCauseType(e));
            LOG.debug("Façade Gaime ({}) : réponse inattendue", operation, e);
            throw new GaimeException(GaimeException.Kind.UNAVAILABLE,
                    "La GED (façade Gaime) a renvoyé une réponse inattendue.", e);
        }
    }

    private static String rootCauseType(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        return root.getClass().getSimpleName();
    }

    private static GaimeException fromStatus(RestClientResponseException e, String notFoundMessage) {
        int status = e.getStatusCode().value();
        if (status == HttpStatus.UNAUTHORIZED.value()) {
            return new GaimeException(GaimeException.Kind.UNAUTHORIZED,
                    "La GED (façade Gaime) a refusé le jeton de l'utilisateur.", e);
        }
        if (status == HttpStatus.FORBIDDEN.value()) {
            return new GaimeException(GaimeException.Kind.FORBIDDEN,
                    "L'utilisateur n'a pas les droits nécessaires pour consulter ce dossier dans la GED.", e);
        }
        if (status == HttpStatus.NOT_FOUND.value() && notFoundMessage != null) {
            return new GaimeException(GaimeException.Kind.NOT_FOUND, notFoundMessage, e);
        }
        return new GaimeException(GaimeException.Kind.UNAVAILABLE,
                "La GED (façade Gaime) est momentanément en erreur. Réessayer plus tard.", e);
    }
}
