package zas.admin.zia.mcp.documents;

import ch.admin.zas.jweb.translation.client.OcrClient;
import ch.admin.zas.jweb.translation.model.ocr.OcrJob;
import ch.admin.zas.jweb.translation.model.ocr.OcrJobStatus;
import ch.admin.zas.jweb.translation.model.ocr.OcrPage;
import ch.admin.zas.jweb.translation.model.ocr.OcrRequest;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import zas.admin.zia.mcp.transport.RequestCredentials;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TranslationDocumentOcrTest {

    private static final RequestCredentials CREDENTIALS = new RequestCredentials("Bearer user", "fr", "c");

    private final OcrClient client = mock(OcrClient.class);

    @SuppressWarnings("unchecked")
    private static ObjectProvider<OcrClient> provider(OcrClient client) {
        ObjectProvider<OcrClient> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(client);
        when(provider.getObject()).thenReturn(client);
        return provider;
    }

    private static OcrJob job(OcrJobStatus status, List<OcrPage> pages, List<Integer> failed) {
        return new OcrJob("job-1", status, null, 3, List.of(2, 3), pages, failed, List.of(), null);
    }

    @Test
    void available_onlyWithAConfiguredClient() {
        assertThat(new TranslationDocumentOcr(provider(client)).available()).isTrue();
        assertThat(new TranslationDocumentOcr(provider(null)).available()).isFalse();
        assertThat(new TranslationOcrConfig().translationDocumentOcr(provider(client))).isNotNull();
    }

    @Test
    void submit_sendsThePagesWithTheUserToken() {
        when(client.submitOcr(any(OcrRequest.class), eq("Bearer user")))
                .thenReturn(job(OcrJobStatus.PENDING, List.of(), List.of()));

        String jobId = new TranslationDocumentOcr(provider(client)).submit(new byte[]{1}, "d.pdf", List.of(2, 3),
                CREDENTIALS);

        assertThat(jobId).isEqualTo("job-1");
        ArgumentCaptor<OcrRequest> request = ArgumentCaptor.forClass(OcrRequest.class);
        verify(client).submitOcr(request.capture(), eq("Bearer user"));
        assertThat(request.getValue().pages()).containsExactly(2, 3);
    }

    @Test
    void progress_mapsTheTextsFailuresAndEnd() {
        when(client.getOcrJob("job-1", "Bearer user")).thenReturn(
                job(OcrJobStatus.RUNNING, List.of(new OcrPage(2, "Texte"), new OcrPage(3, null)), List.of()),
                job(OcrJobStatus.SUCCEEDED, List.of(new OcrPage(2, "Texte")), List.of(3)));
        TranslationDocumentOcr ocr = new TranslationDocumentOcr(provider(client));

        DocumentOcr.Progress running = ocr.progress("job-1", CREDENTIALS);
        DocumentOcr.Progress done = ocr.progress("job-1", CREDENTIALS);

        assertThat(running.texts()).containsOnlyKeys(2);
        assertThat(running.finished()).isFalse();
        assertThat(done.failedPages()).containsExactly(3);
        assertThat(done.finished()).isTrue();
    }

    @Test
    void withoutUserToken_neverFallsBackToTheTechnicalAccount() {
        RequestCredentials anonymous = new RequestCredentials(null, "fr", null);
        TranslationDocumentOcr ocr = new TranslationDocumentOcr(provider(client));

        assertThatThrownBy(() -> ocr.submit(new byte[]{1}, "d.pdf", List.of(1), anonymous))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> ocr.progress("job-1", anonymous)).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(client);
    }
}
