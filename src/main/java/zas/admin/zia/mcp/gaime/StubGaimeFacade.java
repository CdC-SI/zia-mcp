package zas.admin.zia.mcp.gaime;

import zas.admin.zia.mcp.navs.Navs;
import zas.admin.zia.mcp.transport.RequestCredentials;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Façade Gaime simulée ({@code zia.gaime.stub=true}) pour le dev local et les e2e : un dossier fictif identique pour
 * tout NAVS valide, sauf {@value #EMPTY_FOLDER_NAVS} (dossier vide). Aucune donnée réelle.
 */
public class StubGaimeFacade implements GaimeFacade {

    /** NAVS valide (clé EAN-13 correcte) dont le dossier simulé est vide. */
    public static final String EMPTY_FOLDER_NAVS = "7560000000002";

    private static final List<GaimeDocumentType> TYPES = List.of(
            type("DEC_RENTE", "Décision de rente", "Rentenverfügung", "Decisione di rendita"),
            type("DEM_RENTE", "Demande de rente", "Rentenanmeldung", "Richiesta di rendita"),
            type("EXTRAIT_CI", "Extrait du compte individuel", "Auszug aus dem individuellen Konto",
                    "Estratto del conto individuale"),
            type("CORRESP", "Correspondance", "Korrespondenz", "Corrispondenza"),
            type("ATT_RESID", "Attestation de résidence", "Wohnsitzbestätigung", "Attestazione di residenza"));

    private static final List<GaimeDocument> DOCUMENTS = List.of(
            document("stub-0001", LocalDate.of(2025, 3, 14), 4, "DEC_RENTE", "Décision de rente de vieillesse",
                    "Rente ordinaire, versement dès avril", "RENTES"),
            document("stub-0002", LocalDate.of(2025, 1, 20), 6, "DEM_RENTE", "Demande de rente de vieillesse",
                    "Formulaire 318.370 complet", "RENTES"),
            document("stub-0003", LocalDate.of(2024, 11, 5), 2, "CORRESP", "Lettre de l'assuré",
                    "Question sur le versement à l'étranger", "RENTES"),
            document("stub-0004", LocalDate.of(2024, 10, 2), 3, "EXTRAIT_CI", "Extrait CI",
                    null, "CI"),
            document("stub-0005", LocalDate.of(2024, 6, 18), 1, "ATT_RESID", "Attestation de résidence",
                    "Résidence en France", "RENTES"),
            document("stub-0006", LocalDate.of(2023, 9, 1), 2, "CORRESP", "Demande de pièces justificatives",
                    null, "RENTES"),
            new GaimeDocument("stub-0007", LocalDate.of(2023, 5, 12), 1, "CORRESP", null, "Doublon numérisé",
                    "Document supprimé", "RENTES", true),
            document("stub-0008", LocalDate.of(2021, 2, 26), 5, "EXTRAIT_CI", "Extrait CI annuel",
                    null, "CI"));

    @Override
    public List<GaimeDocument> findDocuments(Navs navs, RequestCredentials credentials) {
        return EMPTY_FOLDER_NAVS.equals(navs.digits()) ? List.of() : DOCUMENTS;
    }

    @Override
    public List<GaimeDocumentType> documentTypes(RequestCredentials credentials) {
        return TYPES;
    }

    private static GaimeDocumentType type(String code, String fr, String de, String it) {
        return new GaimeDocumentType(code, Map.of("fr", fr, "de", de, "it", it));
    }

    private static GaimeDocument document(String id, LocalDate date, int pages, String type, String description,
                                          String comment, String businessItem) {
        return new GaimeDocument(id, date, pages, type, null, comment, description, businessItem, false);
    }
}
