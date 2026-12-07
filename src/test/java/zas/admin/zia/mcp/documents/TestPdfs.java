package zas.admin.zia.mcp.documents;

import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDFormContentStream;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.graphics.image.PDInlineImage;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;

/**
 * PDF de test : une page par valeur, {@link #SCANNED} = page image sans texte (XObject, dans un formulaire avec
 * {@link #SCANNED_IN_FORM}, en ligne avec {@link #SCANNED_INLINE}), {@link #BLANK} = page vide.
 */
public final class TestPdfs {

    public static final String SCANNED = "\u0000scanned";
    public static final String SCANNED_IN_FORM = "\u0000scanned-in-form";
    public static final String SCANNED_INLINE = "\u0000scanned-inline";
    /** Page de tracés vectoriels (rectangle, lignes, courbe, découpe), sans image ni texte. */
    public static final String VECTOR = "\u0000vector";
    public static final String BLANK = "\u0000blank";

    private TestPdfs() {
    }

    public static byte[] pdf(String... pages) {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (String text : pages) {
                PDPage page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    if (SCANNED.equals(text)) {
                        content.drawImage(image(document), 50, 500, 100, 100);
                    } else if (SCANNED_IN_FORM.equals(text)) {
                        content.drawForm(form(document));
                    } else if (SCANNED_INLINE.equals(text)) {
                        content.drawImage(inlineImage(), 50, 500, 100, 100);
                    } else if (VECTOR.equals(text)) {
                        drawVector(content);
                    } else if (!BLANK.equals(text)) {
                        content.beginText();
                        content.setFont(font, 12);
                        content.setLeading(16);
                        content.newLineAtOffset(50, 780);
                        for (String line : text.split("\n")) {
                            content.showText(line);
                            content.newLine();
                        }
                        content.endText();
                    }
                }
            }
            document.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static PDImageXObject image(PDDocument document) throws IOException {
        return LosslessFactory.createFromImage(document, new BufferedImage(20, 20, BufferedImage.TYPE_INT_RGB));
    }

    private static void drawVector(PDPageContentStream content) throws IOException {
        content.addRect(10, 10, 100, 100);
        content.clip();
        content.addRect(20, 20, 50, 50);
        content.fill();
        content.moveTo(20, 20);
        content.lineTo(80, 80);
        content.curveTo(90, 90, 100, 80, 110, 70);
        content.closePath();
        content.stroke();
        content.addRect(30, 30, 10, 10);
        content.fillAndStroke();
        content.moveTo(0, 0);
        content.lineTo(5, 5);
        content.closeAndStroke();
    }

    private static PDInlineImage inlineImage() throws IOException {
        COSDictionary parameters = new COSDictionary();
        parameters.setInt(COSName.W, 4);
        parameters.setInt(COSName.H, 4);
        parameters.setInt(COSName.BPC, 8);
        parameters.setItem(COSName.CS, COSName.DEVICEGRAY);
        return new PDInlineImage(parameters, new byte[16], new PDResources());
    }

    private static PDFormXObject form(PDDocument document) throws IOException {
        PDFormXObject form = new PDFormXObject(document);
        form.setBBox(new PDRectangle(200, 200));
        PDResources resources = new PDResources();
        form.setResources(resources);
        try (PDFormContentStream content = new PDFormContentStream(form)) {
            content.drawImage(image(document), 0, 0, 100, 100);
        }
        return form;
    }
}
