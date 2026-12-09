package zas.admin.zia.mcp.documents;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zas.admin.zia.mcp.gaime.GaimeException;
import zas.admin.zia.mcp.observability.CorrelationIdFilter;
import zas.admin.zia.mcp.transport.RequestCredentials;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DocumentPdfControllerTest {

    private static final String URL = "/api/documents/{externalId}/pdf";

    private final DocumentReader reader = mock(DocumentReader.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new DocumentPdfController(reader)).build();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void returnsThePdf_readWithTheUserCredentials() throws Exception {
        MDC.put(CorrelationIdFilter.MDC_KEY, "corr-1");
        byte[] pdf = {1, 2, 3};
        when(reader.pdf("doc-1", new RequestCredentials("token", "de", "corr-1"))).thenReturn(Optional.of(pdf));

        mvc.perform(get(URL, "doc-1").header(RequestCredentials.BLUE_HEADER, "token")
                        .header(HttpHeaders.ACCEPT_LANGUAGE, "de-CH"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(content().bytes(pdf));
    }

    @Test
    void documentStillPreparing_isRetryLater() throws Exception {
        when(reader.pdf(eq("doc-1"), any())).thenReturn(Optional.empty());

        mvc.perform(get(URL, "doc-1"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, DocumentPdfController.RETRY_AFTER_SECONDS));
    }

    @Test
    void facadeErrors_areMappedToHttpStatuses() throws Exception {
        expect(GaimeException.Kind.UNAUTHORIZED, 401);
        expect(GaimeException.Kind.FORBIDDEN, 403);
        expect(GaimeException.Kind.NOT_FOUND, 404);
        expect(GaimeException.Kind.UNAVAILABLE, 503);
    }

    @Test
    void tooLargeDocument_isContentTooLarge() throws Exception {
        when(reader.pdf(eq("doc-1"), any())).thenThrow(new DocumentReadException("trop volumineux", null));

        mvc.perform(get(URL, "doc-1")).andExpect(status().is(413));
    }

    private void expect(GaimeException.Kind kind, int status) throws Exception {
        when(reader.pdf(eq("doc-1"), any())).thenThrow(new GaimeException(kind, "message", null));

        mvc.perform(get(URL, "doc-1")).andExpect(status().is(status));
    }
}
