package zas.admin.zia.mcp.documents;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PdfPagesTest {

    @Test
    void parse_readsTheTextOfEachPage() {
        PdfPages pages = PdfPages.parse(TestPdfs.pdf("Décision de rente\nMontant : 2150 CHF", "Deuxième page"), 20, 10_000, 100_000);

        assertThat(pages.pageCount()).isEqualTo(2);
        assertThat(pages.text(1)).isEqualTo("Décision de rente\nMontant : 2150 CHF");
        assertThat(pages.text(2)).isEqualTo("Deuxième page");
        assertThat(pages.scanned(1)).isFalse();
    }

    @Test
    void parse_imageWithoutText_isAScannedPage_evenInsideAForm() {
        PdfPages pages = PdfPages.parse(TestPdfs.pdf(TestPdfs.SCANNED, TestPdfs.SCANNED_IN_FORM, "court", TestPdfs.SCANNED_INLINE), 20, 10_000, 100_000);

        assertThat(pages.scanned(1)).isTrue();
        assertThat(pages.text(1)).isNull();
        assertThat(pages.scanned(2)).isTrue();
        assertThat(pages.scanned(3)).as("peu de texte mais aucune image").isFalse();
        assertThat(pages.text(3)).isEqualTo("court");
        assertThat(pages.scanned(4)).as("image en ligne (BI/ID/EI)").isTrue();
    }

    @Test
    void parse_vectorDrawingWithoutImage_isNotAScannedPage() {
        PdfPages pages = PdfPages.parse(TestPdfs.pdf(TestPdfs.VECTOR), 20, 10_000, 100_000);

        assertThat(pages.scanned(1)).isFalse();
    }

    @Test
    void parse_blankPage_isAnEmptyTextPage() {
        PdfPages pages = PdfPages.parse(TestPdfs.pdf(TestPdfs.BLANK), 20, 10_000, 100_000);

        assertThat(pages.scanned(1)).isFalse();
        assertThat(pages.text(1)).isEmpty();
    }

    @Test
    void parse_boundsTheTextOfEachPage_andOfTheDocument() {
        PdfPages pages = PdfPages.parse(TestPdfs.pdf("A".repeat(80), "B".repeat(30), TestPdfs.SCANNED, "C", "D"),
                20, 50, 120);

        assertThat(pages.pageCount()).isEqualTo(5);
        assertThat(pages.text(1)).hasSize(50);
        assertThat(pages.text(2)).hasSize(30);
        assertThat(pages.scanned(3)).isTrue();
        assertThat(pages.text(4)).isEqualTo("C");
        assertThat(pages.text(5)).isEqualTo("D");
        assertThat(pages.textChars()).isEqualTo(82);

        PdfPages limited = PdfPages.parse(TestPdfs.pdf("A".repeat(80), "B".repeat(30), "C"), 20, 50, 60);

        assertThat(limited.pageCount()).isEqualTo(3);
        assertThat(limited.extracted(2)).isTrue();
        assertThat(limited.extracted(3)).isFalse();
        assertThat(limited.text(3)).isNull();
        assertThat(limited.scanned(3)).as("non extraite, pas numérisée").isFalse();
        assertThat(limited.textChars()).isEqualTo(80);
    }

    @Test
    void cap_keepsAtMostTheGivenNumberOfChars() {
        assertThat(PdfPages.cap("abcdef", 3)).isEqualTo("abc");
        assertThat(PdfPages.cap("ab", 3)).isEqualTo("ab");
    }

    @Test
    void parse_invalidPdf_isADocumentReadException() {
        assertThatThrownBy(() -> PdfPages.parse("pas un PDF".getBytes(StandardCharsets.UTF_8), 20, 10_000, 100_000))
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
