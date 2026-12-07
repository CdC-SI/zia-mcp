package zas.admin.zia.mcp.gaime;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import zas.admin.zia.mcp.navs.Navs;
import zas.admin.zia.mcp.transport.RequestCredentials;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Façade Gaime simulée ({@code zia.gaime.stub=true}) pour le dev local et les e2e : un dossier fictif identique pour
 * tout NAVS valide, sauf {@value #EMPTY_FOLDER_NAVS} (dossier vide). Le contenu des documents est un PDF généré, dont
 * la page 2 de {@value #SCANNED_DOCUMENT} est numérisée (image, lue par OCR). Aucune donnée réelle.
 */
public class StubGaimeFacade implements GaimeFacade {

    /** NAVS valide (clé EAN-13 correcte) dont le dossier simulé est vide. */
    public static final String EMPTY_FOLDER_NAVS = "7560000000002";
    /** Document simulé dont la page 2 est une image (page numérisée). */
    public static final String SCANNED_DOCUMENT = "stub-0004";

    private static final String TASK_PREFIX = "stub-task-";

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

    @Override
    public GaimeDocumentDetails document(String externalId, RequestCredentials credentials) {
        GaimeDocument document = find(externalId);
        return new GaimeDocumentDetails(document.externalId(), document.documentDate(), document.nbPages(),
                document.documentType(), document.description(), document.businessItem(), document.deleted(),
                document.externalId() + ".pdf", (long) pdf(document).length, "application/pdf");
    }

    @Override
    public byte[] pdfContent(String externalId, long maxBytes, RequestCredentials credentials) {
        return pdf(find(externalId));
    }

    @Override
    public String requestPdfDownload(String externalId, RequestCredentials credentials) {
        return TASK_PREFIX + find(externalId).externalId();
    }

    @Override
    public GaimeDownloadTask downloadTask(String taskId, RequestCredentials credentials) {
        task(taskId);
        return new GaimeDownloadTask(taskId, GaimeDownloadTask.COMPLETED, null);
    }

    @Override
    public byte[] downloadedContent(String taskId, long maxBytes, RequestCredentials credentials) {
        return pdf(task(taskId));
    }

    private static GaimeDocument task(String taskId) {
        if (taskId == null || !taskId.startsWith(TASK_PREFIX)) {
            throw new GaimeException(GaimeException.Kind.NOT_FOUND, "Préparation du document inconnue.", null);
        }
        return find(taskId.substring(TASK_PREFIX.length()));
    }

    private static GaimeDocument find(String externalId) {
        return DOCUMENTS.stream().filter(document -> document.externalId().equals(externalId)).findFirst()
                .orElseThrow(() -> new GaimeException(GaimeException.Kind.NOT_FOUND,
                        "Document introuvable dans la GED (identifiant inconnu ou document supprimé). Utiliser un "
                                + "external_id renvoyé par list_insured_documents.", null));
    }

    /** PDF fictif du document : une page de texte par page annoncée, la page 2 de {@value #SCANNED_DOCUMENT} en image. */
    static byte[] pdf(GaimeDocument document) {
        try (PDDocument pdf = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (int number = 1; number <= document.nbPages(); number++) {
                PDPage page = new PDPage(PDRectangle.A4);
                pdf.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(pdf, page)) {
                    if (SCANNED_DOCUMENT.equals(document.externalId()) && number == 2) {
                        PDImageXObject image = LosslessFactory.createFromImage(pdf, scan(document, number));
                        content.drawImage(image, 50, 500, 495, 200);
                    } else {
                        writeLines(content, font, lines(document, number));
                    }
                }
            }
            pdf.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<String> lines(GaimeDocument document, int number) {
        return List.of(
                "DOCUMENT FICTIF - ZIA (facade Gaime simulee)",
                document.description() == null ? "" : document.description(),
                "Date du document : " + document.documentDate(),
                document.comment() == null ? "" : "Remarque : " + document.comment(),
                "Page " + number + " / " + document.nbPages(),
                "Contenu fictif genere pour le developpement local, sans aucune donnee reelle.");
    }

    private static void writeLines(PDPageContentStream content, PDType1Font font, List<String> lines)
            throws IOException {
        content.beginText();
        content.setFont(font, 12);
        content.setLeading(18);
        content.newLineAtOffset(50, 780);
        for (String line : lines) {
            content.showText(line);
            content.newLine();
        }
        content.endText();
    }

    private static BufferedImage scan(GaimeDocument document, int number) {
        BufferedImage image = new BufferedImage(990, 400, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
            graphics.setColor(Color.BLACK);
            graphics.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 28));
            graphics.drawString("PAGE NUMERISEE FICTIVE - " + document.description(), 30, 120);
            graphics.drawString("Page " + number + " / " + document.nbPages(), 30, 200);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static GaimeDocumentType type(String code, String fr, String de, String it) {
        return new GaimeDocumentType(code, Map.of("fr", fr, "de", de, "it", it));
    }

    private static GaimeDocument document(String id, LocalDate date, int pages, String type, String description,
                                          String comment, String businessItem) {
        return new GaimeDocument(id, date, pages, type, null, comment, description, businessItem, false);
    }
}
