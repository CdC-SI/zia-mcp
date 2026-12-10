package zas.admin.zia.mcp.tools;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;
import zas.admin.zia.mcp.navs.Navs;
import zas.admin.zia.mcp.person.Person;
import zas.admin.zia.mcp.person.PersonRegistry;
import zas.admin.zia.mcp.transport.RequestCredentials;

import java.util.Optional;

/**
 * Outil {@value #NAME} : identité d'un assuré à partir de son NAVS. <strong>Bouchon</strong> : le registre renvoie des
 * données fictives, signalées comme telles ({@code fictitious="true"}) ; l'outil n'est pas dans la liste blanche par
 * défaut du backend.
 */
@Component
public class PersonInfoTool {

    public static final String NAME = "get_person_info";

    static final String FICTITIOUS_NOTE = "<reading_note>Données fictives (bouchon de développement, aucun registre "
            + "réel consulté) : le dire explicitement à l'utilisateur et ne jamais les présenter comme les données "
            + "réelles de l'assuré.</reading_note>";

    private static final Logger LOG = LoggerFactory.getLogger(PersonInfoTool.class);

    private final PersonRegistry registry;

    public PersonInfoTool(PersonRegistry registry) {
        this.registry = registry;
    }

    @McpTool(name = NAME,
            title = "Identité de l'assuré",
            description = """
                    Identité d'un assuré identifié par son numéro AVS (NAVS) : nom, prénom, date de naissance, sexe, \
                    nationalité et statut du NAVS. EN DÉVELOPPEMENT : renvoie des données FICTIVES \
                    (fictitious="true"), à signaler comme telles à l'utilisateur. À utiliser uniquement avec un NAVS \
                    écrit par l'utilisateur dans la conversation ; ne jamais deviner ni compléter un NAVS.""",
            annotations = @McpTool.McpAnnotations(title = "Identité de l'assuré", readOnlyHint = true,
                    destructiveHint = false, idempotentHint = true, openWorldHint = false))
    public CallToolResult getPersonInfo(
            @McpToolParam(required = true, description = "NAVS de l'assuré : 13 chiffres commençant par 756, avec ou "
                    + "sans points (ex. 756.1234.5678.97).") String navs,
            McpTransportContext transportContext) {
        RequestCredentials credentials = RequestCredentials.from(transportContext);
        return credentials.withCorrelation(() -> find(navs, credentials));
    }

    CallToolResult find(String rawNavs, RequestCredentials credentials) {
        Navs navs;
        try {
            navs = Navs.parse(rawNavs);
        } catch (IllegalArgumentException e) {
            return text("<error>NAVS invalide : " + e.getMessage()
                    + ". Demander à l'utilisateur de vérifier le numéro AVS.</error>");
        }
        try {
            Optional<Person> person = registry.find(navs, credentials);
            LOG.info("{} : personne {}", NAME, person.isPresent() ? "trouvée" : "inconnue");
            return CallToolResult.builder()
                    .addTextContent(person.map(PersonInfoTool::render).orElseGet(() -> "<no_person_found>Aucune "
                            + "personne connue pour le NAVS " + navs + ".</no_person_found>"))
                    .structuredContent(new PersonResult(person.map(PersonItem::of).orElse(null)))
                    .build();
        } catch (RuntimeException e) {
            LOG.error("{} : erreur inattendue ({})", NAME, e.getClass().getSimpleName());
            LOG.debug("{} : erreur inattendue", NAME, e);
            return CallToolResult.builder().isError(true)
                    .addTextContent("Erreur inattendue de zia-mcp lors de la consultation du registre des personnes.")
                    .build();
        }
    }

    private static String render(Person person) {
        StringBuilder out = new StringBuilder("<person navs=\"").append(person.navs()).append('"')
                .append(" fictitious=\"").append(person.fictitious()).append("\">\n")
                .append("last_name: ").append(InsuredDocumentsTool.cell(person.lastName())).append('\n')
                .append("first_name: ").append(InsuredDocumentsTool.cell(person.firstName())).append('\n')
                .append("birth_date: ").append(person.birthDate() == null ? "-" : person.birthDate()).append('\n')
                .append("sex: ").append(InsuredDocumentsTool.cell(person.sex())).append('\n')
                .append("nationality: ").append(InsuredDocumentsTool.cell(person.nationality())).append('\n')
                .append("navs_active: ").append(person.navsActive()).append('\n')
                .append("</person>");
        if (person.fictitious()) {
            out.append('\n').append(FICTITIOUS_NOTE);
        }
        return out.toString();
    }

    private static CallToolResult text(String content) {
        return CallToolResult.builder().addTextContent(content).build();
    }

    /** Contenu structuré du résultat, pour un appel direct par le backend ; {@code person} nul si inconnue. */
    public record PersonResult(PersonItem person) {
    }

    /** Personne de {@link PersonResult} ; {@code navs} au format {@code 756.xxxx.xxxx.xx}, dates ISO. */
    public record PersonItem(String navs, String lastName, String firstName, String birthDate, String sex,
                             String nationality, boolean navsActive, boolean fictitious) {

        static PersonItem of(Person person) {
            return new PersonItem(person.navs().toString(), person.lastName(), person.firstName(),
                    person.birthDate() == null ? null : person.birthDate().toString(), person.sex(),
                    person.nationality(), person.navsActive(), person.fictitious());
        }
    }
}