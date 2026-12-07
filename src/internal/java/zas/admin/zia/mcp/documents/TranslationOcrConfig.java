package zas.admin.zia.mcp.documents;

import ch.admin.zas.jweb.translation.client.OcrClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** OCR des pages numérisées par zia-translation (profil {@code internal}). */
@Configuration
public class TranslationOcrConfig {

    @Bean
    DocumentOcr translationDocumentOcr(ObjectProvider<OcrClient> ocrClients) {
        return new TranslationDocumentOcr(ocrClients);
    }
}
