package zas.admin.zia.mcp.documents;

import ch.admin.zas.jweb.translation.client.OcrClient;
import ch.admin.zas.jweb.translation.model.ocr.OcrJob;
import ch.admin.zas.jweb.translation.model.ocr.OcrPage;
import ch.admin.zas.jweb.translation.model.ocr.OcrRequest;
import org.springframework.beans.factory.ObjectProvider;
import zas.admin.zia.mcp.transport.RequestCredentials;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/**
 * OCR par le service de zia-translation ({@link OcrClient} de {@code jweb-translation-starter}), avec le jeton Blue de
 * l'utilisateur. Disponible si le client est configuré ({@code translation.enabled}, {@code translation.url}).
 */
public class TranslationDocumentOcr implements DocumentOcr {

    private final ObjectProvider<OcrClient> clients;

    public TranslationDocumentOcr(ObjectProvider<OcrClient> clients) {
        this.clients = clients;
    }

    @Override
    public boolean available() {
        return clients.getIfAvailable() != null;
    }

    @Override
    public String submit(byte[] pdf, String filename, List<Integer> pages, RequestCredentials credentials) {
        OcrJob job = clients.getObject().submitOcr(OcrRequest.of(pdf, filename).withPages(pages), token(credentials));
        return job.jobId();
    }

    @Override
    public Progress progress(String jobId, RequestCredentials credentials) {
        OcrJob job = clients.getObject().getOcrJob(jobId, token(credentials));
        Map<Integer, String> texts = new HashMap<>();
        for (OcrPage page : job.pages()) {
            if (page.markdown() != null) {
                texts.put(page.page(), page.markdown());
            }
        }
        return new Progress(texts, new HashSet<>(job.failedPages()), job.isTerminal());
    }

    /** Jeton de l'utilisateur, obligatoire : sans lui, le client utiliserait son compte technique. */
    private static String token(RequestCredentials credentials) {
        if (credentials.bearer() == null) {
            throw new IllegalStateException("Aucun jeton utilisateur pour l'OCR");
        }
        return credentials.bearer();
    }
}
