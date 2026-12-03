package zas.admin.zia.mcp.gaime;

import zas.admin.zia.mcp.navs.Navs;
import zas.admin.zia.mcp.transport.RequestCredentials;

import java.util.List;

/** Façade Gaime, appelée avec les droits de l'utilisateur (jeton Blue de {@link RequestCredentials}). */
public interface GaimeFacade {

    /**
     * Documents du dossier de l'assuré visibles par l'utilisateur (supprimés compris, dans l'ordre de la façade).
     *
     * @throws GaimeException jeton absent ou refusé, droits insuffisants, façade indisponible
     */
    List<GaimeDocument> findDocuments(Navs navs, RequestCredentials credentials);

    /**
     * Types de documents et leurs libellés.
     *
     * @throws GaimeException jeton absent ou refusé, droits insuffisants, façade indisponible
     */
    List<GaimeDocumentType> documentTypes(RequestCredentials credentials);
}
