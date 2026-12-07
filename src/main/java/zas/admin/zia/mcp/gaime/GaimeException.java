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
        /** Document inconnu ou supprimé. */
        NOT_FOUND,
        /** Façade injoignable, en erreur ou trop lente. */
        UNAVAILABLE
    }

    private final Kind kind;

    public GaimeException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
    }

    /** Aucun jeton utilisateur : la façade n'est pas appelée. */
    public static GaimeException missingToken() {
        return new GaimeException(Kind.UNAUTHORIZED,
                "Aucun jeton utilisateur n'accompagne la requête : la GED ne peut pas être consultée.", null);
    }

    public Kind kind() {
        return kind;
    }
}
