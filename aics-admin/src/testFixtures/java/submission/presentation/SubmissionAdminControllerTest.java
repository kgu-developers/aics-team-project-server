package submission.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import kgu.developers.admin.submission.application.SubmissionAdminFacade;
import kgu.developers.admin.submission.application.SubmissionArtifactsZipDownload;
import kgu.developers.admin.submission.presentation.SubmissionAdminControllerImpl;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

class SubmissionAdminControllerTest {
    @ParameterizedTest
    @NullSource
    @ValueSource(longs = 123456L)
    void passesOriginalTokenIssuedAtToDownload(Long issuedAt) {
        var facade = mock(SubmissionAdminFacade.class);
        var authentication = new UsernamePasswordAuthenticationToken("professor", null);
        authentication.setDetails(issuedAt);
        var download = new SubmissionArtifactsZipDownload("submission.zip", output -> { });
        given(facade.downloadArtifactsZip(1L, "professor", issuedAt)).willReturn(download);

        var response = new SubmissionAdminControllerImpl(facade).downloadArtifacts(1L, authentication);

        assertThat(response.getBody()).isSameAs(download.body());
        verify(facade).downloadArtifactsZip(1L, "professor", issuedAt);
    }
}
