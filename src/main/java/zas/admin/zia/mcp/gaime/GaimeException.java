package zas.admin.zia.mcp.gaime;

/**
 * Échec d'un appel à la façade Gaime. Le message est destiné au LLM (et à l'utilisateur) : lisible, sans détail
 * technique ni donnée personnelle.
 */
public class GaimeException extends RuntimeException {

    /** Nature de l'échec. */
    public enum Kind {
        /** Jeton absent ou refusé. */
        UNAUTHORIZED,
        /** Droits insuffisants de l'utilisateur. */
        FORBIDDEN,
        /** Façade injoignable, en erreur ou trop lente. */
        UNAVAILABLE
    }

    private final Kind kind;

    public GaimeException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
