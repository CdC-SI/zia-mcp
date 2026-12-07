package zas.admin.zia.mcp.person;

import zas.admin.zia.mcp.navs.Navs;
import zas.admin.zia.mcp.transport.RequestCredentials;

import java.util.Optional;

/**
 * Registre des personnes (identité d'un assuré à partir de son NAVS). Seule implémentation à ce stade : le bouchon
 * {@link FakePersonRegistry} ; le service réel (UPI ou autre), son jeton et ses droits restent à choisir.
 */
public interface PersonRegistry {

    /** Personne du NAVS, vide si le NAVS est inconnu. */
    Optional<Person> find(Navs navs, RequestCredentials credentials);
}