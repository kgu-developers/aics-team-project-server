package kgu.developers.domain.evaluation.application.query;

import java.util.List;

import kgu.developers.domain.evaluation.domain.PeerEvaluationAnswer;
import kgu.developers.domain.evaluation.domain.PeerEvaluationForm;
import kgu.developers.domain.evaluation.domain.PeerEvaluationQuestion;
import kgu.developers.domain.evaluation.domain.PeerEvaluationResponse;
import kgu.developers.domain.evaluation.domain.PeerEvaluationSubmission;
import kgu.developers.domain.evaluation.domain.PeerEvaluationTeammateAnswer;

public record PeerEvaluationExportData(
        List<PeerEvaluationForm> forms,
        List<PeerEvaluationQuestion> questions,
        List<PeerEvaluationResponse> responses,
        List<PeerEvaluationAnswer> answers,
        List<PeerEvaluationSubmission> submissions,
        List<PeerEvaluationTeammateAnswer> teammateAnswers
) {
}
