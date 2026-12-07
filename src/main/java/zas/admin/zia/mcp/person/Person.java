package zas.admin.zia.mcp.person;

import zas.admin.zia.mcp.navs.Navs;

import java.time.LocalDate;

/**
 * Identité d'une personne assurée.
 *
 * @param sex         {@code F} ou {@code M}
 * @param nationality code pays ISO 3166-1 alpha-2
 * @param navsActive  {@code false} si le NAVS a été désactivé (doublon, annulation)
 * @param fictitious  {@code true} pour des données inventées (bouchon) : à signaler à l'utilisateur
 */
public record Person(Navs navs, String lastName, String firstName, LocalDate birthDate, String sex,
                     String nationality, boolean navsActive, boolean fictitious) {
}