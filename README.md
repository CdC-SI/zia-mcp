# zia-mcp

Serveur MCP (Model Context Protocol) de ZIA : il expose à l'agent du backend des outils vers les systèmes métier
externes de la Centrale de Compensation. Chaque appel s'exécute avec les droits de l'utilisateur (jeton Blue propagé).

## Endpoints

| Chemin | Rôle |
|---|---|
| `POST /zia-mcp/mcp` | Endpoint MCP, transport Streamable HTTP **sans état** (JSON-RPC : `initialize`, `tools/list`, `tools/call`). |
| `GET /zia-mcp/actuator/health` | Santé (public). |

## En-têtes d'une requête MCP

| En-tête | Usage |
|---|---|
| `Blue` | Jeton de l'utilisateur (`Bearer <jwt>`), validé avec le profil `internal` et transmis aux services appelés. |
| `Accept-Language` | Langue de l'utilisateur (`fr`, `de`, `it` ; défaut `fr`) pour les libellés renvoyés. |
| `X-Correlation-Id` | Corrélation des logs (généré s'il est absent), propagée aux appels sortants. |

## Outils

_Aucun outil dans cette version (amorçage)._

## Configuration

| Variable | Défaut | Rôle |
|---|---|---|
| `SERVER_PORT` | `8089` | Port HTTP. |
| `GATEWAY_PUBLIC_KEY` | — | Clé publique de la gateway pour valider le jeton Blue (profil `internal`). |

## Développement

```powershell
mvn -o clean verify                 # tests unitaires, *IT, couverture JaCoCo
mvn -o spring-boot:run              # serveur local sur http://localhost:8089/zia-mcp/mcp
```

Sans le profil Maven `internal`, toutes les requêtes sont autorisées (dev local, CI GitHub). Le `Jenkinsfile` construit
avec `-Pinternal` (validation du jeton Blue par `zas-common-security-starter`).

Conventions pour contribuer (agents compris) : `AGENTS.md`.