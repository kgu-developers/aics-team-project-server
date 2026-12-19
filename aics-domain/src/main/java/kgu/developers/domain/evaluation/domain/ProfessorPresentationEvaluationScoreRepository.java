package kgu.developers.domain.evaluation.domain;

import java.util.List;

public interface ProfessorPresentationEvaluationScoreRepository {
    List<ProfessorPresentationEvaluationScore> findAllByEvaluationId(Long evaluationId);
    List<ProfessorPresentationEvaluationScore> findAllByEvaluationIdIn(List<Long> evaluationIds);
    boolean existsByCriterionId(Long criterionId);
    void replaceAll(Long evaluationId, List<ProfessorPresentationEvaluationScore> scores);
}
