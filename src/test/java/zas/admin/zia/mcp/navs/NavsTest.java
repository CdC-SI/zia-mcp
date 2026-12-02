package zas.admin.zia.mcp.navs;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class NavsTest {

    @ParameterizedTest
    @ValueSource(strings = {"756.1234.5678.97", "7561234567897", " 756 1234 5678 97 ", "756-1234-5678-97"})
    void parse_acceptsTheUsualNotations(String input) {
        Navs navs = Navs.parse(input);

        assertThat(navs.digits()).isEqualTo("7561234567897");
        assertThat(navs.formatted()).isEqualTo("756.1234.5678.97");
        assertThat(navs).hasToString("756.1234.5678.97");
    }

    @Test
    void parse_rejectsAnEmptyValue() {
        assertThatIllegalArgumentException().isThrownBy(() -> Navs.parse(null)).withMessageContaining("vide");
        assertThatIllegalArgumentException().isThrownBy(() -> Navs.parse("  ")).withMessageContaining("vide");
    }

    @Test
    void parse_rejectsAWrongLength() {
        assertThatIllegalArgumentException().isThrownBy(() -> Navs.parse("756.1234.5678.9"))
                .withMessageContaining("13 chiffres");
        assertThatIllegalArgumentException().isThrownBy(() -> Navs.parse("756.1234.5678.9A"))
                .withMessageContaining("13 chiffres");
    }

    @Test
    void parse_rejectsAForeignPrefix() {
        assertThatIllegalArgumentException().isThrownBy(() -> Navs.parse("1231234567897"))
                .withMessageContaining("756");
    }

    @Test
    void parse_rejectsAWrongCheckDigit_withoutEchoingTheNumber() {
        assertThatIllegalArgumentException().isThrownBy(() -> Navs.parse("756.1234.5678.98"))
                .withMessageContaining("clé de contrôle")
                .withMessageNotContaining("1234");
    }

    @Test
    void checksum_followsEan13() {
        assertThat(Navs.hasValidChecksum("7561234567897")).isTrue();
        assertThat(Navs.hasValidChecksum("7560000000002")).isTrue();
        assertThat(Navs.hasValidChecksum("7569217076985")).isTrue();
        assertThat(Navs.hasValidChecksum("7569217076984")).isFalse();
    }

    @Test
    void constructor_rejectsAnInvalidValue() {
        assertThatIllegalArgumentException().isThrownBy(() -> new Navs("7561234567898"));
        assertThatIllegalArgumentException().isThrownBy(() -> new Navs(null));
        assertThatIllegalArgumentException().isThrownBy(() -> new Navs("1231234567897"));
        assertThatIllegalArgumentException().isThrownBy(() -> new Navs("75612345"));
    }
}
