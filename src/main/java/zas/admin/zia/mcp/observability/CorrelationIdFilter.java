package zas.admin.zia.mcp.observability;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Corrélation des requêtes : lit l'en-tête {@value #HEADER} (ou génère un identifiant s'il est absent ou invalide),
 * l'expose dans le MDC sous {@value #MDC_KEY} pour les logs, le renvoie dans la réponse et le propage aux appels
 * sortants ({@link #restClientInterceptor()}).
 */
public class CorrelationIdFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Correlation-Id";
    public static final String MDC_KEY = "correlation";

    private static final Pattern VALID = Pattern.compile("[A-Za-z0-9._:-]{1,128}");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String correlationId = resolve(request.getHeader(HEADER));
        MDC.put(MDC_KEY, correlationId);
        response.setHeader(HEADER, correlationId);
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_KEY);
        }
    }

    /** L'identifiant reçu s'il est valide (pas d'injection dans les logs), sinon un nouvel identifiant. */
    public static String resolve(String incoming) {
        if (incoming != null && VALID.matcher(incoming).matches()) {
            return incoming;
        }
        return UUID.randomUUID().toString();
    }

    /** Ajoute l'identifiant de corrélation courant aux requêtes sortantes qui n'en portent pas encore. */
    public static ClientHttpRequestInterceptor restClientInterceptor() {
        return (request, body, execution) -> {
            String correlationId = MDC.get(MDC_KEY);
            if (correlationId != null && !request.getHeaders().containsHeader(HEADER)) {
                request.getHeaders().set(HEADER, correlationId);
            }
            return execution.execute(request, body);
        };
    }
}
