# AGENTS.md — zia-mcp

Serveur **MCP** (Model Context Protocol) de ZIA : il expose à l'agent du backend (`copilot-backend`, client MCP) des
outils vers les systèmes métier externes de la CdC (façade Gaime, puis WS UPI). Chaque appel s'exécute avec les droits
de l'utilisateur : son jeton Blue accompagne la requête MCP et est transmis tel quel aux services appelés.
Endpoints, variables d'environnement et outils : voir `README.md`.

## Stack

- **Java 25**, **Spring Boot 4.2.x**, **Spring AI 2.1.x** (`spring-ai-starter-mcp-server-webmvc`), **Maven**.
- Transport **Streamable HTTP sans état** (`spring.ai.mcp.server.protocol: STATELESS`) : pas de session serveur,
  plusieurs replicas possibles. Endpoint `/zia-mcp/mcp`, port local 8089.
- Package racine `zas.admin.zia.mcp` :
  - `config/` : sécurité ;
  - `observability/` : `X-Correlation-Id` (filtre, MDC `correlation`, intercepteur `RestClient`) ;
  - `transport/` : contexte de transport MCP (`RequestCredentials` : jeton Blue, langue, corrélation) ;
  - `navs/` : NAVS (`Navs` : normalisation, validation 756 + EAN-13, format `756.xxxx.xxxx.xx`) ;
  - un package par système métier (ex. `gaime/` : client REST, propriétés, DTO, façade simulée) ; `person/` : registre
    des personnes, bouchon `FakePersonRegistry` à données fictives en attendant le choix du WS) ;
  - `documents/` : lecture des documents GED (`DocumentReader` : PDF par la façade, texte par PDFBox, OCR des pages
    numérisées par `DocumentOcr`, cache par jeton, budgets de caractères et de temps ; `DocumentPdfController` : PDF
    pour l'affichage par le backend) ;
  - `tools/` : outils MCP (`@McpTool`).

## Build & tests

- Utiliser `mvn` (pas de wrapper). Privilégier le mode hors-ligne `-o`.
- Validation de référence : `mvn clean verify` (CI GitHub Actions) ; un seul test : `mvn -o test -Dtest=NomDuTest`.
- Tests d'intégration `*IT` (failsafe, exécutés par `verify`) : application démarrée sur un port aléatoire et
  interrogée par un vrai client MCP (`McpServerIT`) ; les services externes sont simulés (serveur HTTP embarqué).
  Le client envoie un jeton Blue signé par une clé de gateway de test (`support/TestBlueTokens`, clé publique
  publiée par `@DynamicPropertySource`) : les IT passent aussi avec `-Pinternal`.
- Couverture JaCoCo (unitaires + IT) vérifiée par `verify` : seuils `jacoco.minimum.line` / `jacoco.minimum.branch` du
  `pom.xml` (cliquet : ne jamais les baisser, les remonter quand la couverture progresse). Rapport :
  `target/site/jacoco/index.html`. Mockito est chargé comme agent Java (surefire/failsafe `argLine`).
- Profil Maven `internal` : dépendances du registre interne ZAS, indisponible sur GitHub. Utilisé par le `Jenkinsfile`
  (`mvn -B clean verify -Pinternal`) et par `zia.ps1` du workspace (`-NoInternal` pour s'en passer). Il ajoute
  `zas-common-security-starter` (validation du jeton Blue ; sans ce profil, toutes les requêtes sont autorisées) et,
  par `build-helper-maven-plugin`, les sources `src/internal/java` et les tests `src/internal-test/java`.
- **Dépendance du registre interne = adaptateur dans `src/internal`** : le code commun (`src/main/java`) définit une
  interface et une implémentation de repli (bouchon ou fonction dégradée, choisie par
  `ObjectProvider.getIfAvailable(Repli::new)` à l'injection, ex. `DocumentsConfig`) ; l'adaptateur
  qui utilise la librairie interne vit dans `src/internal/java` (même arborescence de packages), avec ses tests dans
  `src/internal-test/java`, et la dépendance est déclarée dans le profil `internal`. Le code commun ne référence jamais
  une classe interne : la CI GitHub (sans registre) compile et teste tout le reste.

## Principes d'ingénierie (sobriété)

Les agents de code produisent souvent bien plus de code que nécessaire, sans gain de réussite
(« Don't Over-Engineer It », arXiv:2612.04613). Pour toute tâche :

- Faire le plus petit changement qui satisfait entièrement le besoin.
- Réutiliser les abstractions et les patterns d'architecture existants.
- Pas de fonctionnalité spéculative ni de dépendance inutile.
- Pas de refactoring ni de reformatage sans lien avec la demande.
- Ajouter ou mettre à jour les tests nécessaires pour vérifier le comportement demandé (seuils de couverture compris).
- Préserver les garanties existantes de sécurité et de gestion des erreurs.
- Demander l'accord avant d'élargir le périmètre d'une tâche.
- Justifier chaque fichier modifié (corps de PR).
- Préférer la simplicité à l'extensibilité prématurée.

## Conventions de code

- **Pas de Lombok.** Records pour les DTO et les valeurs ; injection par constructeur ; propriétés typées
  (`@ConfigurationProperties`, validées).
- **Outils MCP** : un bean par domaine, méthodes `@McpTool` (nom en `snake_case`, description en français pensée
  pour le LLM : quand l'utiliser, ce qu'il renvoie) et `@McpToolParam` (description, `required`). Les données qui ne
  viennent pas du LLM (jeton, langue, corrélation) se lisent dans le `McpTransportContext` (paramètre de la méthode)
  via `RequestCredentials.from(...)`, jamais dans le `SecurityContext` ni le MDC : l'outil s'exécute hors du thread
  de la requête. Exécuter le traitement dans `credentials.withCorrelation(...)` pour les logs et les appels sortants.
- **Sorties des outils** : texte compact et balisé, champs utiles seulement, volume borné (troncature annoncée). Les
  balises suivent les conventions du backend (`ToolCallRecorder.statusOf`) : `<error>` pour des arguments invalides,
  `<no_document_found>` pour un résultat vide. Une panne ou un refus du service appelé est une erreur d'outil
  (exception → résultat MCP `isError`), avec un message lisible par le LLM, sans détail technique ni donnée sensible.
- **Appels sortants** : `RestClient` construit depuis le `RestClient.Builder` de Boot, avec timeouts,
  `CorrelationIdFilter.restClientInterceptor()` et le jeton Blue de l'utilisateur (jamais de compte technique, sauf
  exception documentée dans la roadmap, ex. WS UPI).
- **Données personnelles** (NAVS, données d'assurés) : ne jamais les journaliser au-delà du niveau DEBUG ; ne jamais
  les inclure dans un message d'erreur technique.
- Toute évolution d'un outil (nom, paramètres, sortie) est reflétée dans `README.md` et coordonnée avec le backend
  (liste blanche `zia.mcp.tools`, prompts, libellés du frontend).
- Tests obligatoires pour toute nouvelle fonctionnalité (unitaires + parcours MCP de bout en bout pour un outil).

## Git

- Base d'intégration : `develop` ; production : `master`. Jamais de commit direct sur ces branches.
- Branches de travail : `feature/<nom>` (ou `chore/…`, `bugfix/…`) depuis `develop`, PR vers `develop`.
- Messages de commit au format Conventional Commits.
