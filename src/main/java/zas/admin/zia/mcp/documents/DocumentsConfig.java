package zas.admin.zia.mcp.documents;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import zas.admin.zia.mcp.gaime.GaimeFacade;

/** Lecture des documents : OCR fourni par le profil {@code internal} s'il existe, sinon pages numérisées non lues. */
@Configuration
@EnableConfigurationProperties(DocumentReadingProperties.class)
public class DocumentsConfig {

    private static final Logger LOG = LoggerFactory.getLogger(DocumentsConfig.class);

    @Bean
    DocumentReader documentReader(GaimeFacade gaimeFacade, ObjectProvider<DocumentOcr> documentOcr,
                                  DocumentReadingProperties properties) {
        DocumentOcr ocr = documentOcr.getIfAvailable(UnavailableDocumentOcr::new);
        if (ocr.available()) {
            LOG.info("Lecture des documents : OCR des pages numérisées par {}", ocr.getClass().getSimpleName());
        } else {
            LOG.warn("Lecture des documents : OCR non disponible, les pages numérisées ne seront pas lues");
        }
        return new DocumentReader(gaimeFacade, ocr, properties);
    }
}
