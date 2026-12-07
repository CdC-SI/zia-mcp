package zas.admin.zia.mcp.documents;

/**
 * Document impossible à lire (format, protection, taille). Le message est destiné au LLM : lisible, sans détail
 * technique ni donnée du document.
 */
public class DocumentReadException extends RuntimeException {

    public DocumentReadException(String message, Throwable cause) {
        super(message, cause);
    }
}
