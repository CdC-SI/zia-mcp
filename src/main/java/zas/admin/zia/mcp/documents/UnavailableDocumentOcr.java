package zas.admin.zia.mcp.documents;

import zas.admin.zia.mcp.transport.RequestCredentials;

import java.util.List;

/** Repli sans OCR (build sans le profil {@code internal}, OCR non configuré) : les pages numérisées ne sont pas lues. */
public class UnavailableDocumentOcr implements DocumentOcr {

    @Override
    public boolean available() {
        return false;
    }

    @Override
    public String submit(byte[] pdf, String filename, List<Integer> pages, RequestCredentials credentials) {
        throw new UnsupportedOperationException("OCR non disponible");
    }

    @Override
    public Progress progress(String jobId, RequestCredentials credentials) {
        throw new UnsupportedOperationException("OCR non disponible");
    }
}
