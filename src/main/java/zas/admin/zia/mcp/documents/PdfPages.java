package zas.admin.zia.mcp.documents;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Texte des pages d'un PDF (PDFBox). Une page dont le texte utile (lettres et chiffres) est trop court alors qu'elle
 * contient une image est considérée comme numérisée : son texte est {@code null} et doit être obtenu par OCR.
 */
final class PdfPages {

    private static final Pattern TRAILING_SPACES = Pattern.compile("[ \\t\\x0B\\f\\r]+\\n");
    private static final Pattern BLANK_LINES = Pattern.compile("\\n{3,}");
    private static final int MAX_FORM_DEPTH = 3;

    private final List<String> texts;

    private PdfPages(List<String> texts) {
        this.texts = texts;
    }

    /**
     * @param minTextChars lettres et chiffres en dessous desquels une page avec image est numérisée
     * @throws DocumentReadException PDF invalide ou protégé
     */
    static PdfPages parse(byte[] pdf, int minTextChars) {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            List<String> texts = new ArrayList<>();
            for (int number = 1; number <= document.getNumberOfPages(); number++) {
                stripper.setStartPage(number);
                stripper.setEndPage(number);
                String text = clean(stripper.getText(document));
                boolean scanned = usefulChars(text) < minTextChars && hasImage(document.getPage(number - 1).getResources(), 0);
                texts.add(scanned ? null : text);
            }
            return new PdfPages(Collections.unmodifiableList(texts));
        } catch (IOException | RuntimeException e) {
            throw new DocumentReadException("Le document n'a pas pu être lu : fichier PDF invalide ou protégé.", e);
        }
    }

    int pageCount() {
        return texts.size();
    }

    /** Texte de la page {@code number} (à partir de 1), {@code null} si la page est numérisée. */
    String text(int number) {
        return texts.get(number - 1);
    }

    boolean scanned(int number) {
        return text(number) == null;
    }

    static String clean(String text) {
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n') + "\n";
        normalized = TRAILING_SPACES.matcher(normalized).replaceAll("\n");
        return BLANK_LINES.matcher(normalized).replaceAll("\n\n").strip();
    }

    static int usefulChars(String text) {
        return (int) text.codePoints().filter(Character::isLetterOrDigit).count();
    }

    private static boolean hasImage(PDResources resources, int depth) throws IOException {
        if (resources == null || depth > MAX_FORM_DEPTH) {
            return false;
        }
        for (COSName name : resources.getXObjectNames()) {
            PDXObject xObject = resources.getXObject(name);
            if (xObject instanceof PDImageXObject
                    || xObject instanceof PDFormXObject form && hasImage(form.getResources(), depth + 1)) {
                return true;
            }
        }
        return false;
    }
}
