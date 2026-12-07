package zas.admin.zia.mcp.documents;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.text.PDFTextStripper;

import java.awt.geom.Point2D;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Texte des pages d'un PDF (PDFBox). Une page dont le texte utile (lettres et chiffres) est trop court alors qu'elle
 * dessine une image (XObject, y compris dans un formulaire, ou image en ligne BI/ID/EI) est considérée comme numérisée :
 * son texte est {@code null} et doit être obtenu par OCR.
 */
final class PdfPages {

    private static final Pattern TRAILING_SPACES = Pattern.compile("[ \\t\\x0B\\f\\r]+\\n");
    private static final Pattern BLANK_LINES = Pattern.compile("\\n{3,}");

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
                boolean scanned = usefulChars(text) < minTextChars && drawsImage(document.getPage(number - 1));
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

    /** {@code true} si le contenu de la page dessine une image, sans la décoder. */
    static boolean drawsImage(PDPage page) throws IOException {
        ImageDetector detector = new ImageDetector(page);
        try {
            detector.processPage(page);
        } catch (ImageFound found) {
            return true;
        }
        return false;
    }

    /** Arrête l'analyse du contenu de la page à la première image. */
    private static final class ImageFound extends RuntimeException {
        ImageFound() {
            super(null, null, false, false);
        }
    }

    /** Parcourt les opérations de dessin (formulaires imbriqués compris) ; seules les images comptent. */
    private static final class ImageDetector extends PDFGraphicsStreamEngine {

        private final Point2D.Float current = new Point2D.Float();

        ImageDetector(PDPage page) {
            super(page);
        }

        @Override
        public void drawImage(PDImage image) {
            throw new ImageFound();
        }

        @Override
        public void appendRectangle(Point2D p0, Point2D p1, Point2D p2, Point2D p3) {
            // seules les images comptent
        }

        @Override
        public void clip(int windingRule) {
            // seules les images comptent
        }

        @Override
        public void moveTo(float x, float y) {
            current.setLocation(x, y);
        }

        @Override
        public void lineTo(float x, float y) {
            current.setLocation(x, y);
        }

        @Override
        public void curveTo(float x1, float y1, float x2, float y2, float x3, float y3) {
            current.setLocation(x3, y3);
        }

        @Override
        public Point2D getCurrentPoint() {
            return current;
        }

        @Override
        public void closePath() {
            // seules les images comptent
        }

        @Override
        public void endPath() {
            // seules les images comptent
        }

        @Override
        public void strokePath() {
            // seules les images comptent
        }

        @Override
        public void fillPath(int windingRule) {
            // seules les images comptent
        }

        @Override
        public void fillAndStrokePath(int windingRule) {
            // seules les images comptent
        }

        @Override
        public void shadingFill(COSName shadingName) {
            // seules les images comptent
        }
    }
}
