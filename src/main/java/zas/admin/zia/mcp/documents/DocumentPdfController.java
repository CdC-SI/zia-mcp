package zas.admin.zia.mcp.documents;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import zas.admin.zia.mcp.gaime.GaimeException;
import zas.admin.zia.mcp.observability.CorrelationIdFilter;
import zas.admin.zia.mcp.transport.RequestCredentials;

/**
 * PDF d'un document du dossier GED pour l'affichage par le backend ZIA (relais), avec le jeton Blue de l'utilisateur
 * et les limites de {@link DocumentReader}. Un document encore en préparation par la façade donne 503 avec
 * {@code Retry-After}.
 */
@RestController
public class DocumentPdfController {

    static final String RETRY_AFTER_SECONDS = "2";

    private static final Logger LOG = LoggerFactory.getLogger(DocumentPdfController.class);

    private final DocumentReader reader;

    public DocumentPdfController(DocumentReader reader) {
        this.reader = reader;
    }

    @GetMapping("/api/documents/{externalId}/pdf")
    ResponseEntity<byte[]> pdf(@PathVariable String externalId,
                               @RequestHeader(name = RequestCredentials.BLUE_HEADER, required = false) String bearer,
                               @RequestHeader(name = HttpHeaders.ACCEPT_LANGUAGE, required = false) String language) {
        RequestCredentials credentials = new RequestCredentials(bearer, RequestCredentials.language(language),
                CorrelationIdFilter.resolve(MDC.get(CorrelationIdFilter.MDC_KEY)));
        return reader.pdf(externalId, credentials)
                .map(pdf -> ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).body(pdf))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                        .header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS).build());
    }

    @ExceptionHandler(GaimeException.class)
    ResponseEntity<Void> gaimeError(GaimeException e) {
        HttpStatus status = switch (e.kind()) {
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
        };
        LOG.info("PDF de document refusé : {}", status);
        return ResponseEntity.status(status).build();
    }

    @ExceptionHandler(DocumentReadException.class)
    ResponseEntity<Void> tooLarge() {
        return ResponseEntity.status(HttpStatus.CONTENT_TOO_LARGE).build();
    }
}
