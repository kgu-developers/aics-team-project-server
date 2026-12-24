package evaluation.application.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import kgu.developers.domain.evaluation.application.query.PeerEvaluationExportData;
import kgu.developers.domain.evaluation.application.query.PeerEvaluationExportQueryService;
import kgu.developers.domain.evaluation.domain.PeerEvaluationAnswer;
import kgu.developers.domain.evaluation.domain.PeerEvaluationAnswerRepository;
import kgu.developers.domain.evaluation.domain.PeerEvaluationForm;
import kgu.developers.domain.evaluation.domain.PeerEvaluationFormRepository;
import kgu.developers.domain.evaluation.domain.PeerEvaluationQuestion;
import kgu.developers.domain.evaluation.domain.PeerEvaluationQuestionRepository;
import kgu.developers.domain.evaluation.domain.PeerEvaluationQuestionType;
import kgu.developers.domain.evaluation.domain.PeerEvaluationResponse;
import kgu.developers.domain.evaluation.domain.PeerEvaluationResponseRepository;
import kgu.developers.domain.evaluation.domain.PeerEvaluationSubmission;
import kgu.developers.domain.evaluation.domain.PeerEvaluationSubmissionRepository;
import kgu.developers.domain.evaluation.domain.PeerEvaluationSubmissionStatus;
import kgu.developers.domain.evaluation.domain.PeerEvaluationTeammateAnswer;
import kgu.developers.domain.evaluation.domain.PeerEvaluationTeammateAnswerRepository;

@ExtendWith(MockitoExtension.class)
class PeerEvaluationExportQueryServiceTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 19, 13, 15);

    @Mock PeerEvaluationFormRepository formRepository;
    @Mock PeerEvaluationQuestionRepository questionRepository;
    @Mock PeerEvaluationResponseRepository responseRepository;
    @Mock PeerEvaluationAnswerRepository answerRepository;
    @Mock PeerEvaluationSubmissionRepository submissionRepository;
    @Mock PeerEvaluationTeammateAnswerRepository teammateAnswerRepository;
    @InjectMocks PeerEvaluationExportQueryService queryService;

    @Test
    void followsOnlyFormsOwnedByTheRequestedSection() {
        PeerEvaluationForm form = PeerEvaluationForm.restore(
                11L, 7L, 31L, false, NOW.minusDays(1), NOW.plusDays(1), NOW, NOW, null);
        PeerEvaluationQuestion question = PeerEvaluationQuestion.restore(
                21L, 11L, "회고", PeerEvaluationQuestionType.TEXT, null, 0, NOW, NOW, null);
        PeerEvaluationResponse response = PeerEvaluationResponse.restore(
                41L, 11L, "202600001", "202600002", NOW, null, "회고", NOW, NOW, null);
        PeerEvaluationAnswer answer = PeerEvaluationAnswer.restore(
                51L, 41L, 21L, null, "답변", NOW, NOW, null);
        PeerEvaluationSubmission submission = PeerEvaluationSubmission.builder().id(61L).formId(11L)
                .evaluatorId("202600001").status(PeerEvaluationSubmissionStatus.SUBMITTED).build();
        PeerEvaluationTeammateAnswer teammateAnswer = PeerEvaluationTeammateAnswer.builder()
                .id(71L).submissionId(61L).targetUserId("202600002").build();

        given(formRepository.findAllBySectionIdOrderByIdDesc(7L)).willReturn(List.of(form));
        given(questionRepository.findAllByFormIdOrderByDisplayOrder(11L)).willReturn(List.of(question));
        given(responseRepository.findAllByFormId(11L)).willReturn(List.of(response));
        given(answerRepository.findAllByResponseIdIn(List.of(41L))).willReturn(List.of(answer));
        given(submissionRepository.findAllByFormId(11L)).willReturn(List.of(submission));
        given(teammateAnswerRepository.findAllBySubmissionIdIn(List.of(61L))).willReturn(List.of(teammateAnswer));

        PeerEvaluationExportData result = queryService.getBySectionId(7L);

        assertThat(result.forms()).containsExactly(form);
        assertThat(result.questions()).containsExactly(question);
        assertThat(result.responses()).containsExactly(response);
        assertThat(result.answers()).containsExactly(answer);
        assertThat(result.submissions()).containsExactly(submission);
        assertThat(result.teammateAnswers()).containsExactly(teammateAnswer);
        verify(formRepository).findAllBySectionIdOrderByIdDesc(7L);
    }

    @Test
    void excludesDraftsAndAnswersNotLinkedToAnExportedQuestion() {
        PeerEvaluationForm form = PeerEvaluationForm.restore(
                11L, 7L, 31L, true, NOW.minusDays(1), NOW.plusDays(1), NOW, NOW, null);
        PeerEvaluationQuestion question = PeerEvaluationQuestion.restore(
                21L, 11L, "회고", PeerEvaluationQuestionType.TEXT, null, 0, NOW, NOW, null);
        PeerEvaluationResponse draftResponse = PeerEvaluationResponse.restore(
                40L, 11L, "202600001", "202600002", null, null, "임시 저장", NOW, NOW, null);
        PeerEvaluationResponse submittedResponse = PeerEvaluationResponse.restore(
                41L, 11L, "202600002", "202600001", NOW, null, "제출", NOW, NOW, null);
        PeerEvaluationAnswer validAnswer = PeerEvaluationAnswer.restore(
                51L, 41L, 21L, null, "정상", NOW, NOW, null);
        PeerEvaluationAnswer foreignQuestionAnswer = PeerEvaluationAnswer.restore(
                52L, 41L, 99L, null, "다른 양식 질문", NOW, NOW, null);
        PeerEvaluationSubmission draftSubmission = PeerEvaluationSubmission.builder().id(60L).formId(11L)
                .evaluatorId("202600001").status(PeerEvaluationSubmissionStatus.DRAFT).build();
        PeerEvaluationSubmission submittedSubmission = PeerEvaluationSubmission.builder().id(61L).formId(11L)
                .evaluatorId("202600002").status(PeerEvaluationSubmissionStatus.SUBMITTED).build();

        given(formRepository.findAllBySectionIdOrderByIdDesc(7L)).willReturn(List.of(form));
        given(questionRepository.findAllByFormIdOrderByDisplayOrder(11L)).willReturn(List.of(question));
        given(responseRepository.findAllByFormId(11L)).willReturn(List.of(draftResponse, submittedResponse));
        given(answerRepository.findAllByResponseIdIn(List.of(41L)))
                .willReturn(List.of(validAnswer, foreignQuestionAnswer));
        given(submissionRepository.findAllByFormId(11L)).willReturn(List.of(draftSubmission, submittedSubmission));
        given(teammateAnswerRepository.findAllBySubmissionIdIn(List.of(61L))).willReturn(List.of());

        PeerEvaluationExportData result = queryService.getBySectionId(7L);

        assertThat(result.responses()).containsExactly(submittedResponse);
        assertThat(result.answers()).containsExactly(validAnswer);
        assertThat(result.submissions()).containsExactly(submittedSubmission);
    }

    @Test
    void emptySectionDoesNotRunBulkQueriesWithNullIds() {
        given(formRepository.findAllBySectionIdOrderByIdDesc(7L)).willReturn(List.of());
        given(answerRepository.findAllByResponseIdIn(List.of())).willReturn(List.of());
        given(teammateAnswerRepository.findAllBySubmissionIdIn(List.of())).willReturn(List.of());

        PeerEvaluationExportData result = queryService.getBySectionId(7L);

        assertThat(result.forms()).isEmpty();
        assertThat(result.answers()).isEmpty();
        assertThat(result.teammateAnswers()).isEmpty();
    }
}
