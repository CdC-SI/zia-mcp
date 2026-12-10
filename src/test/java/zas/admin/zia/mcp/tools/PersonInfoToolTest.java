package zas.admin.zia.mcp.tools;

import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import org.junit.jupiter.api.Test;
import zas.admin.zia.mcp.navs.Navs;
import zas.admin.zia.mcp.person.Person;
import zas.admin.zia.mcp.person.PersonRegistry;
import zas.admin.zia.mcp.transport.RequestCredentials;

import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PersonInfoToolTest {

    private static final RequestCredentials CREDENTIALS = new RequestCredentials("******", "fr", "c");
    private static final Navs NAVS = Navs.parse("7561234567897");

    private final PersonRegistry registry = mock(PersonRegistry.class);
    private final PersonInfoTool tool = new PersonInfoTool(registry);

    private static String text(CallToolResult result) {
        return ((TextContent) result.content().getFirst()).text();
    }

    @Test
    void rendersTheFictitiousPerson_withAWarningForTheAgent() {
        when(registry.find(NAVS, CREDENTIALS)).thenReturn(Optional.of(new Person(NAVS, "Muster <x>", "Anna",
                LocalDate.of(1975, 4, 12), "F", "CH", true, true)));

        CallToolResult result = tool.find(" 756.1234.5678.97 ", CREDENTIALS);

        assertThat(result.isError()).isNotEqualTo(Boolean.TRUE);
        assertThat(text(result)).isEqualTo("""
                <person navs="756.1234.5678.97" fictitious="true">
                last_name: Muster ‹x›
                first_name: Anna
                birth_date: 1975-04-12
                sex: F
                nationality: CH
                navs_active: true
                </person>
                """ + PersonInfoTool.FICTITIOUS_NOTE);
        assertThat(result.structuredContent()).isEqualTo(new PersonInfoTool.PersonResult(new PersonInfoTool.PersonItem(
                "756.1234.5678.97", "Muster <x>", "Anna", "1975-04-12", "F", "CH", true, true)));
    }

    @Test
    void realPerson_hasNoFictitiousNote() {
        when(registry.find(NAVS, CREDENTIALS)).thenReturn(Optional.of(new Person(NAVS, null, "Hans", null, "M",
                "CH", false, false)));

        assertThat(text(tool.find("7561234567897", CREDENTIALS)))
                .contains("fictitious=\"false\"", "last_name: -", "birth_date: -", "navs_active: false")
                .doesNotContain("reading_note");
        assertThat(((PersonInfoTool.PersonResult) tool.find("7561234567897", CREDENTIALS).structuredContent())
                .person().birthDate()).isNull();
    }

    @Test
    void unknownPerson_hasNullStructuredPerson() {
        when(registry.find(NAVS, CREDENTIALS)).thenReturn(Optional.empty());

        assertThat(tool.find("7561234567897", CREDENTIALS).structuredContent())
                .isEqualTo(new PersonInfoTool.PersonResult(null));
    }

    @Test
    void unknownPerson_isReported() {
        when(registry.find(NAVS, CREDENTIALS)).thenReturn(Optional.empty());

        assertThat(text(tool.find("7561234567897", CREDENTIALS)))
                .isEqualTo("<no_person_found>Aucune personne connue pour le NAVS 756.1234.5678.97.</no_person_found>");
    }

    @Test
    void invalidNavs_isReportedWithoutLookup() {
        assertThat(text(tool.find("756.1234.5678.90", CREDENTIALS))).startsWith("<error>NAVS invalide");
        assertThat(text(tool.find(null, CREDENTIALS))).startsWith("<error>NAVS invalide");
        verifyNoInteractions(registry);
    }

    @Test
    void unexpectedError_isAToolError() {
        when(registry.find(any(), any())).thenThrow(new IllegalStateException("756.1234.5678.97"));

        CallToolResult result = tool.find("7561234567897", CREDENTIALS);

        assertThat(result.isError()).isTrue();
        assertThat(text(result)).doesNotContain("756");
    }
}