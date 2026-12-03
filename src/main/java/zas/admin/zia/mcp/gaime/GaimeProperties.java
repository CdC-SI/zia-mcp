package zas.admin.zia.mcp.gaime;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Accès à la façade Gaime (GED des dossiers d'assurés).
 *
 * @param baseUrl        URL de la façade, context path compris (ex. {@code https://gaime-d.zas.admin.ch/gaime-facade})
 * @param connectTimeout délai de connexion
 * @param readTimeout    délai de réponse
 * @param typesCacheTtl  durée de vie du cache des libellés des types de documents
 * @param stub           façade simulée (jeu de documents fictif) pour le dev local et les e2e ; jamais en production
 */
@Validated
@ConfigurationProperties("zia.gaime")
public record GaimeProperties(
        @NotBlank String baseUrl,
        @NotNull @DefaultValue("5s") Duration connectTimeout,
        @NotNull @DefaultValue("30s") Duration readTimeout,
        @NotNull @DefaultValue("6h") Duration typesCacheTtl,
        @DefaultValue("false") boolean stub) {
}
