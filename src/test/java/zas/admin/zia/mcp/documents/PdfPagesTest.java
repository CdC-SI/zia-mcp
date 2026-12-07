package zas.admin.zia.mcp.documents;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PdfPagesTest {

    @Test
    void parse_readsTheTextOfEachPage() {
        PdfPages pages = PdfPages.parse(TestPdfs.pdf("Décision de rente\nMontant : 2150 CHF", "Deuxième page"), 20);

        assertThat(pages.pageCount()).isEqualTo(2);
        assertThat(pages.text(1)).isEqualTo("Décision de rente\nMontant : 2150 CHF");
        assertThat(pages.text(2)).isEqualTo("Deuxième page");
        assertThat(pages.scanned(1)).isFalse();
    }

    @Test
    void parse_imageWithoutText_isAScannedPage_evenInsideAForm() {
        PdfPages pages = PdfPages.parse(TestPdfs.pdf(TestPdfs.SCANNED, TestPdfs.SCANNED_IN_FORM, "court", TestPdfs.SCANNED_INLINE), 20);

        assertThat(pages.scanned(1)).isTrue();
        assertThat(pages.text(1)).isNull();
        assertThat(pages.scanned(2)).isTrue();
        assertThat(pages.scanned(3)).as("peu de texte mais aucune image").isFalse();
        assertThat(pages.text(3)).isEqualTo("court");
        assertThat(pages.scanned(4)).as("image en ligne (BI/ID/EI)").isTrue();
    }

    @Test
    void parse_vectorDrawingWithoutImage_isNotAScannedPage() {
        PdfPages pages = PdfPages.parse(TestPdfs.pdf(TestPdfs.VECTOR), 20);

        assertThat(pages.scanned(1)).isFalse();
    }

    @Test
    void parse_blankPage_isAnEmptyTextPage() {
        PdfPages pages = PdfPages.parse(TestPdfs.pdf(TestPdfs.BLANK), 20);

        assertThat(pages.scanned(1)).isFalse();
        assertThat(pages.text(1)).isEmpty();
    }

    @Test
    void parse_invalidPdf_isADocumentReadException() {
        assertThatThrownBy(() -> PdfPages.parse("pas un PDF".getBytes(StandardCharsets.UTF_8), 20))
                .isInstanceOf(DocumentReadException.class)
                .hasMessageContaining("PDF invalide ou protégé");
    }

    @Test
    void clean_removesTrailingSpacesAndCollapsesBlankLines() {
        assertThat(PdfPages.clean("  a  \r\nb\t\r\n\n\n\nc \n")).isEqualTo("a\nb\n\nc");
        assertThat(PdfPages.clean("x\ry")).isEqualTo("x\ny");
    }

    @Test
    void usefulChars_countsLettersAndDigitsOnly() {
        assertThat(PdfPages.usefulChars("é1 - ;\n")).isEqualTo(2);
    }
}
