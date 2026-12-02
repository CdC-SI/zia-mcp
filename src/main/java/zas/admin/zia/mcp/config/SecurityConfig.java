package zas.admin.zia.mcp.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingClass;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Avec zas-common-security-starter dans le classpath ({@code -Pinternal}), toute requête exige un jeton Blue, sauf
 * les endpoints actuator. Sans lui (dev local, CI GitHub), toutes les requêtes sont autorisées.
 *
 * <p>Le jeton n'est pas seulement validé : les outils le transmettent tel quel aux services appelés au nom de
 * l'utilisateur (cf. {@link zas.admin.zia.mcp.transport.RequestCredentials}).</p>
 */
@Configuration
public class SecurityConfig {

    static final String BLUE_GATEWAY_SECURITY_CONFIG = "ch.admin.zas.common.security.config.BlueGatewayJwtSecurityConfig";

    private static final String[] PUBLIC_PATHS = {"/actuator/**"};

    @Bean
    @Order(0)
    @ConditionalOnClass(name = BLUE_GATEWAY_SECURITY_CONFIG)
    SecurityFilterChain publicSecurityFilterChain(HttpSecurity http) throws Exception {
        return http.csrf(AbstractHttpConfigurer::disable)
                .securityMatcher(PUBLIC_PATHS)
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .build();
    }

    @Bean
    @Order(1)
    @ConditionalOnMissingClass(BLUE_GATEWAY_SECURITY_CONFIG)
    SecurityFilterChain defaultSecurityFilterChain(HttpSecurity http) throws Exception {
        return http.csrf(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .build();
    }
}
