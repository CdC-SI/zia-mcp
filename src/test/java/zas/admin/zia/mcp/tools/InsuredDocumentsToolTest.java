package zas.admin.zia.mcp.tools;

import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import zas.admin.zia.mcp.gaime.DocumentTypeCatalog;
import zas.admin.zia.mcp.gaime.GaimeDocument;
import zas.admin.zia.mcp.gaime.GaimeDocumentType;
import zas.admin.zia.mcp.gaime.GaimeException;
import zas.admin.zia.mcp.gaime.GaimeFacade;
import zas.admin.zia.mcp.navs.Navs;
import zas.admin.zia.mcp.observability.CorrelationIdFilter;
import zas.admin.zia.mcp.transport.RequestCredentials;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class InsuredDocumentsToolTest {

    private static final String NAVS = "756.1234.5678.97";
    private static final Navs PARSED = Navs.parse(NAVS);
    private static final RequestCredentials CREDENTIALS = new RequestCredentials("Bearer jwt", "fr", "corr-7");

    private final GaimeFacade facade = mock(GaimeFacade.class);
    private InsuredDocumentsTool tool;

    @BeforeEach
    void setUp() {
        tool = new InsuredDocumentsTool(facade, new DocumentTypeCatalog(facade, Duration.ofHours(1), Clock.systemUTC()));
        when(facade.documentTypes(any())).thenReturn(List.of(
                new GaimeDocumentType("DEC", Map.of("fr", "Décision de rente", "de", "Rentenverfügung")),
                new GaimeDocumentType("COR", Map.of("fr", "Correspondance"))));
    }

    private static GaimeDocument document(String id, String date, String type) {
        return new GaimeDocument(id, date == null ? null : LocalDate.parse(date), 2, type, null, null,
                "Description " + id, "RENTES", false);
    }

    private static String text(CallToolResult result) {
        return ((TextContent) result.content().getFirst()).text();
    }

    @Test
    void listsTheDocuments_mostRecentFirst_withoutDeletedOnes() {
        when(facade.findDocuments(PARSED, CREDENTIALS)).thenReturn(List.of(
                document("a", "2023-01-10", "COR"),
                document("b", "2025-02-01", "DEC"),
                new GaimeDocument("c", LocalDate.parse("2025-06-01"), 1, "COR", null, null, "supprimé", "RENTES", true),
                document("d", null, "COR"),
                new GaimeDocument("e", LocalDate.parse("2024-05-05"), 7, "DEC", "EXT9", "Rente | AVS\nversée",
                        "Décision <révisée>", null, false)));

        CallToolResult result = tool.list(NAVS, null, null, null, null, CREDENTIALS);

        assertThat(result.isError()).isNotEqualTo(Boolean.TRUE);
        assertThat(text(result)).isEqualTo("""
                <insured_documents navs="756.1234.5678.97" total="4" returned="4" truncated="false">
                date | type | type_code | description | comment | pages | business_item | external_id
                2025-02-01 | Décision de rente | DEC | Description b | - | 2 | RENTES | b
                2024-05-05 | Décision de rente | DEC | Décision ‹révisée› | Rente / AVS versée | 7 | - | e
                2023-01-10 | Correspondance | COR | Description a | - | 2 | RENTES | a
                - | Correspondance | COR | Description d | - | 2 | RENTES | d
                </insured_documents>""");
        InsuredDocumentsTool.DocumentList structured = (InsuredDocumentsTool.DocumentList) result.structuredContent();
        assertThat(structured.navs()).isEqualTo(NAVS);
        assertThat(structured.total()).isEqualTo(4);
        assertThat(structured.truncated()).isFalse();
        assertThat(structured.documents()).extracting(InsuredDocumentsTool.DocumentItem::externalId)
                .containsExactly("b", "e", "a", "d");
        assertThat(structured.documents().get(1)).isEqualTo(new InsuredDocumentsTool.DocumentItem("e", "2024-05-05",
                "Décision de rente", "DEC", "Décision <révisée>", "Rente | AVS\nversée", 7, null));
        assertThat(structured.documents().get(3).date()).isNull();
    }

    @Test
    void unknownTypeCode_isItsOwnLabel_andBlankTypeHasNone() {
        when(facade.findDocuments(PARSED, CREDENTIALS)).thenReturn(List.of(
                document("x", "2025-01-01", "ZZZ"), document("y", "2024-01-01", "")));

        InsuredDocumentsTool.DocumentList structured = (InsuredDocumentsTool.DocumentList)
                tool.list(NAVS, null, null, null, null, CREDENTIALS).structuredContent();

        assertThat(structured.documents()).extracting(InsuredDocumentsTool.DocumentItem::type)
                .containsExactly("ZZZ", null);
    }

    @Test
    void labels_followTheUserLanguage() {
        when(facade.findDocuments(any(), any())).thenReturn(List.of(document("b", "2025-02-01", "DEC")));

        String text = text(tool.list(NAVS, null, null, null, null, new RequestCredentials("Bearer jwt", "de", "c")));

        assertThat(text).contains("| Rentenverfügung | DEC |");
    }

    @Test
    void filtersByTypeCodeOrLabel_ignoringCaseAndAccents() {
        when(facade.findDocuments(PARSED, CREDENTIALS)).thenReturn(List.of(
                document("a", "2023-01-10", "COR"),
                document("b", "2025-02-01", "DEC"),
                new GaimeDocument("x", LocalDate.parse("2022-01-01"), 1, "OTHER", "EXT9", null, "ext", "CI", false)));

        assertThat(text(tool.list(NAVS, "decision", null, null, null, CREDENTIALS)))
                .contains("document_type=\"decision\"", "total=\"1\"", "| b\n").doesNotContain("| a\n");
        assertThat(text(tool.list(NAVS, "cor", null, null, null, CREDENTIALS)))
                .contains("total=\"1\"", "| a\n");
        assertThat(text(tool.list(NAVS, "ext9", null, null, null, CREDENTIALS)))
                .contains("total=\"1\"", "| x\n");
    }

    @Test
    void filtersByPeriod_inclusive() {
        when(facade.findDocuments(PARSED, CREDENTIALS)).thenReturn(List.of(
                document("a", "2023-01-10", "COR"),
                document("b", "2025-02-01", "DEC"),
                document("c", "2024-12-31", "DEC"),
                document("d", null, "COR")));

        String text = text(tool.list(NAVS, null, "2024-01-01", "2024-12-31", null, CREDENTIALS));
        assertThat(text).contains("from=\"2024-01-01\" to=\"2024-12-31\" total=\"1\"", "| c\n");

        assertThat(text(tool.list(NAVS, null, "2025-02-01", null, null, CREDENTIALS))).contains("total=\"1\"", "| b\n");
        assertThat(text(tool.list(NAVS, null, null, "2023-01-10", null, CREDENTIALS))).contains("total=\"1\"", "| a\n");
    }

    @Test
    void truncatesToTheLimit_andSaysSo() {
        List<GaimeDocument> many = new ArrayList<>();
        for (int i = 1; i <= 250; i++) {
            many.add(document("doc" + i, LocalDate.of(2000, 1, 1).plusDays(i).toString(), "COR"));
        }
        when(facade.findDocuments(PARSED, CREDENTIALS)).thenReturn(many);

        String byDefault = text(tool.list(NAVS, null, null, null, null, CREDENTIALS));
        assertThat(byDefault).contains("total=\"250\" returned=\"50\" truncated=\"true\"",
                "| doc250\n", "Liste tronquée : les 50 documents les plus récents sur 250.").doesNotContain("| doc200\n");

        assertThat(text(tool.list(NAVS, null, null, null, 3, CREDENTIALS))).contains("returned=\"3\"");
        assertThat(text(tool.list(NAVS, null, null, null, 1000, CREDENTIALS))).contains("returned=\"200\"");
        InsuredDocumentsTool.DocumentList structured = (InsuredDocumentsTool.DocumentList)
                tool.list(NAVS, null, null, null, 200, CREDENTIALS).structuredContent();
        assertThat(structured.total()).isEqualTo(250);
        assertThat(structured.returned()).isEqualTo(200);
        assertThat(structured.truncated()).isTrue();
        assertThat(structured.documents()).hasSize(200);
    }

    @Test
    void emptyFolder_isNoDocumentFound() {
        when(facade.findDocuments(PARSED, CREDENTIALS)).thenReturn(List.of(
                new GaimeDocument("c", LocalDate.parse("2025-06-01"), 1, "COR", null, null, null, "RENTES", true)));

        assertThat(text(tool.list(NAVS, null, null, null, null, CREDENTIALS))).isEqualTo(
                "<no_document_found>Aucun document visible par l'utilisateur dans le dossier GED de l'assuré "
                        + "756.1234.5678.97.</no_document_found>");
        assertThat(tool.list(NAVS, null, null, null, null, CREDENTIALS).structuredContent())
                .isEqualTo(new InsuredDocumentsTool.DocumentList(NAVS, 0, 0, false, List.of()));
        verify(facade, never()).documentTypes(any());
    }

    @Test
    void noMatch_isNoDocumentFound_withTheCriteria() {
        when(facade.findDocuments(PARSED, CREDENTIALS)).thenReturn(List.of(document("a", "2023-01-10", "COR")));

        assertThat(text(tool.list(NAVS, "décision", "2024-01-01", null, null, CREDENTIALS))).isEqualTo(
                "<no_document_found>Aucun document du dossier GED de l'assuré 756.1234.5678.97 ne correspond aux "
                        + "critères (type « décision » période 2024-01-01 à …).</no_document_found>");
        assertThat(text(tool.list(NAVS, null, null, "2020-01-01", null, CREDENTIALS)))
                .contains("(période … à 2020-01-01)");
    }

    @Test
    void labelsUnavailable_aTypeFilterWithoutCodeMatch_isARetryableError() {
        when(facade.documentTypes(any())).thenThrow(new GaimeException(GaimeException.Kind.UNAVAILABLE, "ko", null));
        when(facade.findDocuments(PARSED, CREDENTIALS)).thenReturn(List.of(document("b", "2025-02-01", "DEC")));

        CallToolResult byLabel = tool.list(NAVS, "decision", null, null, null, CREDENTIALS);
        assertThat(byLabel.isError()).isTrue();
        assertThat(text(byLabel)).contains("momentanément indisponibles", "« decision »", "type_code");

        assertThat(text(tool.list(NAVS, "DEC", null, null, null, CREDENTIALS))).contains("total=\"1\"", "| DEC | DEC |");
        assertThat(text(tool.list(NAVS, null, null, null, null, CREDENTIALS))).contains("total=\"1\"");
    }

    @Test
    void invalidArguments_areErrorsWithoutCallingTheFacade() {
        assertThat(text(tool.list("756.1234.5678.98", null, null, null, null, CREDENTIALS)))
                .startsWith("<error>NAVS invalide : la clé de contrôle")
                .contains("vérifier le numéro AVS");
        assertThat(text(tool.list(null, null, null, null, null, CREDENTIALS))).startsWith("<error>NAVS invalide");
        assertThat(text(tool.list(NAVS, null, "12.03.2024", null, null, CREDENTIALS)))
                .isEqualTo("<error>Paramètre from invalide : date attendue au format AAAA-MM-JJ.</error>");
        assertThat(text(tool.list(NAVS, null, null, "demain", null, CREDENTIALS)))
                .startsWith("<error>Paramètre to invalide");
        assertThat(text(tool.list(NAVS, null, "2025-01-01", "2024-01-01", null, CREDENTIALS)))
                .isEqualTo("<error>Période vide : from est postérieur à to.</error>");
        assertThat(text(tool.list(NAVS, null, null, null, 0, CREDENTIALS)))
                .startsWith("<error>Paramètre limit invalide");
        verifyNoInteractions(facade);
    }

    @Test
    void facadeFailure_isAToolError_withItsReadableMessage() {
        when(facade.findDocuments(PARSED, CREDENTIALS)).thenThrow(new GaimeException(GaimeException.Kind.FORBIDDEN,
                "L'utilisateur n'a pas les droits nécessaires pour consulter ce dossier dans la GED.", null));

        CallToolResult result = tool.list(NAVS, null, null, null, null, CREDENTIALS);

        assertThat(result.isError()).isTrue();
        assertThat(text(result)).isEqualTo(
                "L'utilisateur n'a pas les droits nécessaires pour consulter ce dossier dans la GED.");
    }

    @Test
    void unexpectedFailure_isAGenericToolError() {
        when(facade.findDocuments(PARSED, CREDENTIALS)).thenThrow(new IllegalStateException("NPE interne 756..."));

        CallToolResult result = tool.list(NAVS, null, null, null, null, CREDENTIALS);

        assertThat(result.isError()).isTrue();
        assertThat(text(result)).isEqualTo("Erreur inattendue de zia-mcp lors de la consultation de la GED.");
    }

    @Test
    void entryPoint_readsTheTransportContext_andSetsTheCorrelation() {
        AtomicReference<String> correlationSeen = new AtomicReference<>();
        when(facade.findDocuments(PARSED, CREDENTIALS)).thenAnswer(invocation -> {
            correlationSeen.set(MDC.get(CorrelationIdFilter.MDC_KEY));
            return List.of();
        });

        CallToolResult result = tool.listInsuredDocuments(NAVS, null, null, null, null,
                CREDENTIALS.toTransportContext());

        assertThat(text(result)).startsWith("<no_document_found>");
        assertThat(correlationSeen).hasValue("corr-7");
    }

    @Test
    void cell_isSingleLineAndBounded() {
        assertThat(InsuredDocumentsTool.cell(" a\tb ")).isEqualTo("a b");
        assertThat(InsuredDocumentsTool.cell(" ")).isEqualTo("-");
        assertThat(InsuredDocumentsTool.cell("x".repeat(500)))
                .hasSize(InsuredDocumentsTool.MAX_FIELD_LENGTH).endsWith("…");
    }
}
