package kgu.developers.domain.evaluation.application.query;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kgu.developers.domain.evaluation.domain.PeerEvaluationAnswer;
import kgu.developers.domain.evaluation.domain.PeerEvaluationAnswerRepository;
import kgu.developers.domain.evaluation.domain.PeerEvaluationForm;
import kgu.developers.domain.evaluation.domain.PeerEvaluationFormRepository;
import kgu.developers.domain.evaluation.domain.PeerEvaluationQuestion;
import kgu.developers.domain.evaluation.domain.PeerEvaluationQuestionRepository;
import kgu.developers.domain.evaluation.domain.PeerEvaluationResponse;
import kgu.developers.domain.evaluation.domain.PeerEvaluationResponseRepository;
import kgu.developers.domain.evaluation.domain.PeerEvaluationSubmission;
import kgu.developers.domain.evaluation.domain.PeerEvaluationSubmissionRepository;
import kgu.developers.domain.evaluation.domain.PeerEvaluationSubmissionStatus;
import kgu.developers.domain.evaluation.domain.PeerEvaluationTeammateAnswer;
import kgu.developers.domain.evaluation.domain.PeerEvaluationTeammateAnswerRepository;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PeerEvaluationExportQueryService {
    private final PeerEvaluationFormRepository formRepository;
    private final PeerEvaluationQuestionRepository questionRepository;
    private final PeerEvaluationResponseRepository responseRepository;
    private final PeerEvaluationAnswerRepository answerRepository;
    private final PeerEvaluationSubmissionRepository submissionRepository;
    private final PeerEvaluationTeammateAnswerRepository teammateAnswerRepository;

    public PeerEvaluationExportData getBySectionId(Long sectionId) {
        List<PeerEvaluationForm> forms = formRepository.findAllBySectionIdOrderByIdDesc(sectionId);
        List<PeerEvaluationQuestion> questions = forms.stream()
                .flatMap(form -> questionRepository.findAllByFormIdOrderByDisplayOrder(form.getId()).stream())
                .toList();
        List<PeerEvaluationResponse> responses = forms.stream()
                .flatMap(form -> responseRepository.findAllByFormId(form.getId()).stream())
                .filter(response -> response.getSubmittedAt() != null)
                .toList();
        Map<Long, Long> questionForms = questions.stream()
                .collect(Collectors.toMap(PeerEvaluationQuestion::getId, PeerEvaluationQuestion::getFormId));
        Map<Long, Long> responseForms = responses.stream()
                .collect(Collectors.toMap(PeerEvaluationResponse::getId, PeerEvaluationResponse::getFormId));
        List<PeerEvaluationAnswer> answers = answerRepository.findAllByResponseIdIn(
                        responses.stream().map(PeerEvaluationResponse::getId).toList()).stream()
                .filter(answer -> responseForms.containsKey(answer.getResponseId())
                        && responseForms.get(answer.getResponseId()).equals(questionForms.get(answer.getQuestionId())))
                .toList();
        List<PeerEvaluationSubmission> submissions = forms.stream()
                .flatMap(form -> submissionRepository.findAllByFormId(form.getId()).stream())
                .filter(submission -> submission.getStatus() == PeerEvaluationSubmissionStatus.SUBMITTED)
                .toList();
        List<PeerEvaluationTeammateAnswer> teammateAnswers = teammateAnswerRepository.findAllBySubmissionIdIn(
                submissions.stream().map(PeerEvaluationSubmission::getId).toList());

        return new PeerEvaluationExportData(forms, questions, responses, answers, submissions, teammateAnswers);
    }
}
