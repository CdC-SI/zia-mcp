package zas.admin.zia.mcp.person;

import org.springframework.stereotype.Component;
import zas.admin.zia.mcp.navs.Navs;
import zas.admin.zia.mcp.transport.RequestCredentials;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Bouchon du registre des personnes : identité <strong>fictive</strong> et déterministe dérivée du NAVS (même NAVS,
 * même personne), sans aucun appel externe ni donnée réelle. NAVS inconnu : {@value #UNKNOWN_NAVS}.
 */
@Component
public class FakePersonRegistry implements PersonRegistry {

    static final String UNKNOWN_NAVS = "7560000000002";

    private static final List<String> LAST_NAMES = List.of("Muster", "Exemple", "Fictif", "Modello", "Beispiel",
            "Esempio", "Testeur", "Probst");
    private static final List<String> FEMALE_FIRST_NAMES = List.of("Anna", "Claire", "Giulia", "Lea", "Sophie");
    private static final List<String> MALE_FIRST_NAMES = List.of("Hans", "Luc", "Marco", "Peter", "Thomas");
    private static final List<String> NATIONALITIES = List.of("CH", "CH", "CH", "FR", "IT", "DE", "PT");
    private static final LocalDate FIRST_BIRTH_DATE = LocalDate.of(1940, 1, 1);
    private static final int BIRTH_DATE_RANGE_DAYS = 365 * 65;

    @Override
    public Optional<Person> find(Navs navs, RequestCredentials credentials) {
        if (UNKNOWN_NAVS.equals(navs.digits())) {
            return Optional.empty();
        }
        long seed = Long.parseLong(navs.digits().substring(3));
        boolean female = seed % 2 == 0;
        List<String> firstNames = female ? FEMALE_FIRST_NAMES : MALE_FIRST_NAMES;
        return Optional.of(new Person(navs,
                pick(LAST_NAMES, seed / 3),
                pick(firstNames, seed / 7),
                FIRST_BIRTH_DATE.plusDays(Math.floorMod(seed * 31, BIRTH_DATE_RANGE_DAYS)),
                female ? "F" : "M",
                pick(NATIONALITIES, seed / 11),
                true,
                true));
    }

    private static String pick(List<String> values, long seed) {
        return values.get((int) Math.floorMod(seed, values.size()));
    }
}