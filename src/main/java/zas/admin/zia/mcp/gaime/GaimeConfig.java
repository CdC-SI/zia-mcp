package zas.admin.zia.mcp.gaime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import zas.admin.zia.mcp.observability.CorrelationIdFilter;

import java.net.http.HttpClient;
import java.time.Clock;

/** Façade Gaime : client REST réel, ou façade simulée si {@code zia.gaime.stub=true}. */
@Configuration
@EnableConfigurationProperties(GaimeProperties.class)
public class GaimeConfig {

    private static final Logger LOG = LoggerFactory.getLogger(GaimeConfig.class);

    @Bean
    GaimeFacade gaimeFacade(GaimeProperties properties, RestClient.Builder restClientBuilder) {
        if (properties.stub()) {
            LOG.warn("Façade Gaime SIMULÉE (zia.gaime.stub=true) : dossier fictif, à ne jamais activer en production");
            return new StubGaimeFacade();
        }
        return new GaimeFacadeClient(restClient(properties, restClientBuilder));
    }

    @Bean
    DocumentTypeCatalog documentTypeCatalog(GaimeFacade gaimeFacade, GaimeProperties properties) {
        return new DocumentTypeCatalog(gaimeFacade, properties.typesCacheTtl(), Clock.systemUTC());
    }

    static RestClient restClient(GaimeProperties properties, RestClient.Builder builder) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout())
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.readTimeout());
        return builder.clone()
                .baseUrl(properties.baseUrl())
                .requestFactory(requestFactory)
                .requestInterceptor(CorrelationIdFilter.restClientInterceptor())
                .build();
    }
}
