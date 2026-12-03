package zas.admin.zia.mcp.gaime;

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

    private static final Logger LOG = LoggerFactory.getLogger(GaimeFacadeClient.class);

    private static final ParameterizedTypeReference<List<GaimeDocument>> DOCUMENTS = new ParameterizedTypeReference<>() {};
    private static final ParameterizedTypeReference<List<GaimeDocumentType>> TYPES = new ParameterizedTypeReference<>() {};

    private final RestClient restClient;

    public GaimeFacadeClient(RestClient restClient) {
        this.restClient = restClient;
    }

    @Override
    public List<GaimeDocument> findDocuments(Navs navs, RequestCredentials credentials) {
        return call("documents", credentials, () -> restClient.get()
                .uri(uri -> uri.path("/api/documents").queryParam("navs", navs.digits()).build())
                .header(RequestCredentials.BLUE_HEADER, credentials.bearer())
                .retrieve()
                .body(DOCUMENTS));
    }

    @Override
    public List<GaimeDocumentType> documentTypes(RequestCredentials credentials) {
        return call("types", credentials, () -> restClient.get()
                .uri("/api/documents/types")
                .header(RequestCredentials.BLUE_HEADER, credentials.bearer())
                .retrieve()
                .body(TYPES));
    }

    private static <T> List<T> call(String operation, RequestCredentials credentials, Supplier<List<T>> request) {
        if (credentials.bearer() == null) {
            throw new GaimeException(GaimeException.Kind.UNAUTHORIZED,
                    "Aucun jeton utilisateur n'accompagne la requête : la GED ne peut pas être consultée.", null);
        }
        try {
            List<T> body = request.get();
            return body == null ? List.of() : body;
        } catch (RestClientResponseException e) {
            LOG.warn("Façade Gaime ({}) : statut HTTP {}", operation, e.getStatusCode().value());
            throw fromStatus(e);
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

    private static GaimeException fromStatus(RestClientResponseException e) {
        int status = e.getStatusCode().value();
        if (status == HttpStatus.UNAUTHORIZED.value()) {
            return new GaimeException(GaimeException.Kind.UNAUTHORIZED,
                    "La GED (façade Gaime) a refusé le jeton de l'utilisateur.", e);
        }
        if (status == HttpStatus.FORBIDDEN.value()) {
            return new GaimeException(GaimeException.Kind.FORBIDDEN,
                    "L'utilisateur n'a pas les droits nécessaires pour consulter ce dossier dans la GED.", e);
        }
        return new GaimeException(GaimeException.Kind.UNAVAILABLE,
                "La GED (façade Gaime) est momentanément en erreur. Réessayer plus tard.", e);
    }
}
