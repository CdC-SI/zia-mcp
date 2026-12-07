package zas.admin.zia.mcp.person;

import org.junit.jupiter.api.Test;
import zas.admin.zia.mcp.navs.Navs;
import zas.admin.zia.mcp.transport.RequestCredentials;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class FakePersonRegistryTest {

    private static final RequestCredentials CREDENTIALS = new RequestCredentials("******", "fr", "c");

    private final FakePersonRegistry registry = new FakePersonRegistry();

    @Test
    void find_returnsAFictitiousPerson_derivedFromTheNavs() {
        Navs navs = Navs.parse("756.1234.5678.97");

        Person person = registry.find(navs, CREDENTIALS).orElseThrow();

        assertThat(person.fictitious()).isTrue();
        assertThat(person.navs()).isEqualTo(navs);
        assertThat(person.lastName()).isNotBlank();
        assertThat(person.firstName()).isNotBlank();
        assertThat(person.sex()).isIn("F", "M");
        assertThat(person.nationality()).hasSize(2);
        assertThat(person.birthDate()).isBetween(LocalDate.of(1940, 1, 1), LocalDate.of(2005, 12, 31));
        assertThat(person.navsActive()).isTrue();
        assertThat(registry.find(Navs.parse("7561234567897"), CREDENTIALS)).contains(person);
    }

    @Test
    void find_differsBetweenNavs_andIgnoresTheUnknownOne() {
        Person first = registry.find(Navs.parse("7561234567897"), CREDENTIALS).orElseThrow();
        Person second = registry.find(Navs.parse("7569217076985"), CREDENTIALS).orElseThrow();

        assertThat(second).isNotEqualTo(first);
        assertThat(registry.find(Navs.parse("7562222333340"), CREDENTIALS).orElseThrow().sex()).isEqualTo("F");
        assertThat(first.sex()).isEqualTo("M");
        assertThat(registry.find(Navs.parse("756.0000.0000.02"), CREDENTIALS)).isEmpty();
    }
}