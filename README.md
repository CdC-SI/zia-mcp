# zia-mcp

Serveur MCP (Model Context Protocol) de ZIA : il expose à l'agent du backend des outils vers les systèmes métier
externes de la Centrale de Compensation. Chaque appel s'exécute avec les droits de l'utilisateur (jeton Blue propagé).

## Endpoints

| Chemin | Rôle |
|---|---|
| `POST /zia-mcp/mcp` | Endpoint MCP, transport Streamable HTTP **sans état** (JSON-RPC : `initialize`, `tools/list`, `tools/call`). |
| `GET /zia-mcp/api/documents/{externalId}/pdf` | PDF d'un document du dossier GED pour l'affichage (relais du backend), mêmes en-têtes et limites que `read_insured_document`. |
| `GET /zia-mcp/actuator/health` | Santé (public). |

## En-têtes d'une requête MCP

| En-tête | Usage |
|---|---|
| `Blue` | Jeton de l'utilisateur (`Bearer <jwt>`), validé avec le profil `internal` et transmis aux services appelés. |
| `Accept-Language` | Langue de l'utilisateur (`fr`, `de`, `it` ; défaut `fr`) pour les libellés renvoyés. |
| `X-Correlation-Id` | Corrélation des logs (généré s'il est absent), propagée aux appels sortants. |

## Outils

### `list_insured_documents`

Documents du dossier GED (façade Gaime) d'un assuré, avec les droits de l'utilisateur (jeton Blue transmis à
`GET /api/documents?navs=` et `GET /api/documents/types`). Lecture seule.

| Argument | Requis | Description |
|---|---|---|
| `navs` | oui | NAVS à 13 chiffres (`756.1234.5678.97` ou `7561234567897`), validé (préfixe 756, clé EAN-13). |
| `documentType` | non | Code du type, type externe, ou partie du libellé (casse et accents ignorés). |
| `from`, `to` | non | Période incluse, dates `AAAA-MM-JJ`. |
| `limit` | non | Nombre maximal de documents (défaut 50, plafonné à 200). |

Documents supprimés exclus, tri du plus récent au plus ancien, libellés des types dans la langue d'`Accept-Language`
(cache, repli fr/de/it puis code). Sorties :

- succès : bloc `<insured_documents navs="…" total="…" returned="…" truncated="…">` avec une ligne d'en-tête
  `date | type | type_code | description | comment | pages | business_item | external_id` et une ligne par document
  (troncature annoncée) ;
- aucun document : `<no_document_found>…</no_document_found>` ;
- `structuredContent` (succès et aucun document), pour un appel direct par le backend (panneau « Dossier ») :
  `{navs, total, returned, truncated, documents: [{externalId, date, type, typeCode, description, comment, pages,
  businessItem}]}`, valeurs non abrégées (`date` ISO ou `null`) ;
- arguments invalides (NAVS, dates, `limit`) : `<error>…</error>`, sans appel à la façade ;
- jeton absent ou refusé, droits insuffisants, façade injoignable ou en erreur : résultat MCP `isError` avec un
  message lisible ; de même si un filtre `documentType` ne correspond à aucun code alors que les libellés des types
  n'ont pas encore pu être chargés (absence non fiable, réessayable).

Façade simulée (`ZIA_GAIME_STUB=true`) : dossier fictif de 8 documents (dont un supprimé) pour tout NAVS valide,
dossier vide pour `756.0000.0000.02`.

### `read_insured_document`

Contenu d'un document du dossier GED, par pages, avec les droits de l'utilisateur. Lecture seule.

| Argument | Requis | Description |
|---|---|---|
| `externalId` | oui | `external_id` renvoyé par `list_insured_documents` (200 caractères au plus). |
| `fromPage` | non | Première page à lire (défaut 1) : `next_from_page` d'un appel précédent pour la suite. |

Métadonnées par `GET /api/documents/{externalId}` (document supprimé refusé), PDF par
`GET /api/documents?externalId=&pdf=true`, ou par préparation asynchrone de la façade
(`POST /api/documents/download-requests`, suivi puis `…/{taskId}/content`) au-delà de 10 Mo ; 50 Mo au plus. Texte
des pages par PDFBox ; une page avec image et presque sans texte est numérisée et lue par l'OCR de zia-translation
(profil `internal`, `ZIA_OCR_URL`), avec le jeton de l'utilisateur. Chaque appel renvoie des pages entières dans
un budget de caractères (une première page plus longue est tronquée) et de temps : le document ouvert (texte, OCR en
cours) reste en cache, par utilisateur, pour les appels suivants. Sorties :

- succès : bloc `<insured_document external_id type type_code date description total_pages pages ocr_pages
  next_from_page>` avec un `<page number="…">` par page (`ocr="true"`, `truncated="true"`, ou
  `unreadable="true"` avec la raison : OCR non disponible ou en échec), texte échappé (`&`, `<`, `>`) ; une
  `<reading_note>` indique comment lire la suite (`fromPage`), qu'un document volumineux est en préparation ou qu'un
  OCR est en cours (rappeler l'outil), ou que des pages sont illisibles ;
- arguments invalides, `fromPage` au-delà de la dernière page : `<error>…</error>` ;
- document inconnu ou supprimé, droits insuffisants, document trop volumineux, vide ou illisible, façade injoignable :
  résultat MCP `isError` avec un message lisible.

Façade simulée : PDF générés (texte ASCII fictif), la page 2 de `stub-0004` est une image (page numérisée) ;
`stub-0007` est supprimé.

### PDF d'un document (REST)

`GET /zia-mcp/api/documents/{externalId}/pdf`, en-têtes `Blue`, `Accept-Language`, `X-Correlation-Id` : PDF sans
extraction du texte, mêmes contrôles et limites que `read_insured_document`. Réponses : 200 `application/pdf` ;
401 sans jeton ; 403 droits insuffisants ; 404 document inconnu, supprimé ou vide ; 413 au-delà de 50 Mo ; 503 façade
indisponible, ou document volumineux encore en préparation (`Retry-After`, la préparation est reprise à l'appel
suivant).

### `get_person_info` (bouchon)

Identité d'un assuré à partir de son NAVS. **Bouchon à données fictives** (`FakePersonRegistry`) : aucun registre
réel n'est consulté ; le service cible (WS UPI ou autre), son jeton et ses droits restent à choisir. Lecture seule.

| Argument | Requis | Description |
|---|---|---|
| `navs` | oui | NAVS à 13 chiffres, validé comme pour `list_insured_documents`. |

Sorties :

- succès : bloc `<person navs="…" fictitious="true">` (`last_name`, `first_name`, `birth_date`, `sex`, `nationality`,
  `navs_active`), suivi d'une `<reading_note>` demandant à l'agent de signaler des données fictives ; identité
  déterministe dérivée du NAVS ;
- NAVS inconnu (`756.0000.0000.02`) : `<no_person_found>…</no_person_found>` ;
- `structuredContent` (succès et NAVS inconnu) : `{person: {navs, lastName, firstName, birthDate, sex, nationality,
  navsActive, fictitious} | null}` ;
- NAVS invalide : `<error>…</error>`.

Hors de la liste blanche par défaut du backend. Pour l'essayer : ajouter `get_person_info` à `ZIA_MCP_TOOLS` et à
`ZIA_TOOLS_APPROVAL_REQUIRED_TOOLS` (copilot-backend). Le backend ne reconnaît pas encore `<no_person_found>` comme
« aucun résultat » (`ToolCallRecorder`) ni de libellé d'étape côté frontend : à ajouter avec l'implémentation réelle.

## Configuration

| Variable | Défaut | Rôle |
|---|---|---|
| `SERVER_PORT` | `8089` | Port HTTP. |
| `GATEWAY_PUBLIC_KEY` | — | Clé publique de la gateway pour valider le jeton Blue (profil `internal`). |
| `GAIME_FACADE_BASE_URL` | `http://localhost:8084/gaime-facade` | URL de la façade Gaime, context path compris (dev : `https://gaime-d.zas.admin.ch/gaime-facade`). |
| `GAIME_FACADE_READ_TIMEOUT` | `30s` | Délai de réponse de la façade. |
| `ZIA_GAIME_STUB` | `false` | Façade simulée (dev local, e2e). Jamais en production. |
| `ZIA_DOCUMENTS_MAX_CHARS` | `24000` | Caractères de texte renvoyés au plus par appel de `read_insured_document`. |
| `ZIA_DOCUMENTS_TIME_BUDGET` | `30s` | Durée maximale d'un appel (sous le timeout MCP du backend, 40 s). |
| `ZIA_DOCUMENTS_MAX_SIZE` | `50MB` | Taille maximale d'un document lu. |
| `ZIA_OCR_URL` | — | URL racine de zia-translation (ex. `https://gateway-d.zas.admin.ch/zia-trad`, sans `/api/…`) : active l'OCR des pages numérisées (profil `internal`, `jweb-zia-starter`). |

Autres réglages de lecture (`zia.documents.*` : intervalles de suivi, taille des lots d'OCR, cache, texte
extrait au plus d'un document) : voir `DocumentReadingProperties`.

## Développement

```powershell
mvn -o clean verify                 # tests unitaires, *IT, couverture JaCoCo
mvn -o spring-boot:run              # serveur local sur http://localhost:8089/zia-mcp/mcp
```

Le profil Maven `internal` (registre interne ZAS) est utilisé par le `Jenkinsfile` (`-Pinternal`) : il valide le jeton
Blue (`zas-common-security-starter`) et ajoute les adaptateurs des librairies internes (`src/internal/java`, tests dans
`src/internal-test/java`). Sans ce profil (dev local, CI GitHub), toutes les requêtes sont autorisées et les
implémentations de repli du code commun s'appliquent.

Conventions pour contribuer (agents compris) : `AGENTS.md`.