package kgu.developers.admin.export.application;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import kgu.developers.domain.evaluation.domain.ProfessorPresentationEvaluation;
import kgu.developers.domain.evaluation.domain.ProfessorPresentationEvaluationRepository;
import kgu.developers.domain.evaluation.domain.ProfessorPresentationEvaluationScore;
import kgu.developers.domain.evaluation.domain.ProfessorPresentationEvaluationScoreRepository;
import kgu.developers.domain.evaluation.domain.TeamEvaluation;
import kgu.developers.domain.evaluation.domain.TeamEvaluationCriterion;
import kgu.developers.domain.evaluation.domain.TeamEvaluationCriterionRepository;
import kgu.developers.domain.evaluation.domain.TeamEvaluationRepository;
import kgu.developers.domain.evaluation.domain.TeamEvaluationScore;
import kgu.developers.domain.evaluation.domain.TeamEvaluationScoreRepository;
import kgu.developers.domain.milestone.domain.Milestone;
import kgu.developers.domain.milestone.domain.MilestoneRepository;
import kgu.developers.domain.milestone.domain.MilestoneStatus;
import kgu.developers.domain.milestone.domain.MilestoneType;
import kgu.developers.domain.team.domain.Team;
import kgu.developers.domain.team.domain.TeamRepository;
import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PresentationEvaluationExportProvider implements ExportSheetProvider {

    private final MilestoneRepository milestoneRepository;
    private final TeamRepository teamRepository;
    private final TeamEvaluationCriterionRepository criterionRepository;
    private final ProfessorPresentationEvaluationRepository professorEvaluationRepository;
    private final ProfessorPresentationEvaluationScoreRepository professorScoreRepository;
    private final TeamEvaluationRepository teamEvaluationRepository;
    private final TeamEvaluationScoreRepository teamScoreRepository;

    @Override
    public String key() {
        return "presentationEvaluation";
    }

    @Override
    public PreparedSheet prepareSheet(Long sectionId) {
        List<Milestone> milestones = milestoneRepository.findAllBySectionIdOrderByWeekNumber(sectionId)
                .stream()
                .filter(milestone -> milestone.getType() == MilestoneType.PRESENTATION
                        && milestone.getStatus() != MilestoneStatus.DRAFT)
                .toList();
        Map<Long, String> teamNames = teamRepository.findAllBySectionId(sectionId).stream()
                .collect(Collectors.toMap(Team::getId, Team::getName));
        List<TeamEvaluationCriterion> orderedCriteria = criterionRepository
                .findAllBySectionIdOrderByDisplayOrder(sectionId);
        PreparedExportTable rubric = new PreparedExportTable("팀 발표평가 항목", "평가 항목 ID", "표시 순서", "평가 항목", "최대 점수");
        orderedCriteria.forEach(item -> rubric.row(item.getId(), item.getDisplayOrder(), item.getTitle(), item.getMaxScore()));
        Map<Long, TeamEvaluationCriterion> criteria = orderedCriteria.stream()
                .collect(Collectors.toMap(TeamEvaluationCriterion::getId, Function.identity()));

        PreparedSheet professor = prepareProfessorEvaluations(milestones, teamNames, criteria);
        PreparedSheet student = prepareStudentEvaluations(milestones, teamNames, criteria);
        return workbook -> {
            rubric.writeTo(workbook);
            professor.writeTo(workbook);
            student.writeTo(workbook);
        };
    }

    private PreparedSheet prepareProfessorEvaluations(List<Milestone> milestones,
            Map<Long, String> teamNames, Map<Long, TeamEvaluationCriterion> criteria) {
        PreparedExportTable table = new PreparedExportTable("교수 발표평가",
                "마일스톤 ID", "마일스톤", "팀 ID", "팀명", "교수자 ID", "제출 시각",
                "평가 항목 ID", "평가 항목", "최대 점수", "점수", "교수자 메모");

        for (Milestone milestone : milestones) {
            List<ProfessorPresentationEvaluation> evaluations = professorEvaluationRepository
                    .findAllByMilestoneId(milestone.getId()).stream()
                    .filter(evaluation -> teamNames.containsKey(evaluation.getTeamId()))
                    .sorted(Comparator.comparing(ProfessorPresentationEvaluation::getTeamId))
                    .toList();
            List<Long> ids = evaluations.stream().map(ProfessorPresentationEvaluation::getId).toList();
            Map<Long, List<ProfessorPresentationEvaluationScore>> scores = professorScoreRepository
                    .findAllByEvaluationIdIn(ids).stream()
                    .filter(score -> criteria.containsKey(score.criterionId()))
                    .collect(Collectors.groupingBy(ProfessorPresentationEvaluationScore::evaluationId));
            evaluations.forEach(evaluation -> writeProfessorEvaluation(table, milestone, evaluation,
                    teamNames, criteria, scores.getOrDefault(evaluation.getId(), List.of())));
        }
        return table;
    }

    private void writeProfessorEvaluation(PreparedExportTable table, Milestone milestone,
            ProfessorPresentationEvaluation evaluation, Map<Long, String> teamNames,
            Map<Long, TeamEvaluationCriterion> criteria, List<ProfessorPresentationEvaluationScore> scores) {
        if (scores.isEmpty()) {
            table.row(milestone.getId(), milestone.getTitle(), evaluation.getTeamId(),
                    teamNames.get(evaluation.getTeamId()), evaluation.getProfessorId(),
                    evaluation.getSubmittedAt(), null, null, null, null, evaluation.getMemo());
            return;
        }
        scores.stream().sorted(Comparator.comparingInt(score -> criteria.get(score.criterionId()).getDisplayOrder()))
                .forEach(score -> {
                    TeamEvaluationCriterion criterion = criteria.get(score.criterionId());
                    table.row(milestone.getId(), milestone.getTitle(), evaluation.getTeamId(),
                            teamNames.get(evaluation.getTeamId()), evaluation.getProfessorId(),
                            evaluation.getSubmittedAt(), criterion.getId(), criterion.getTitle(),
                            criterion.getMaxScore(), score.score(), evaluation.getMemo());
                });
    }

    private PreparedSheet prepareStudentEvaluations(List<Milestone> milestones,
            Map<Long, String> teamNames, Map<Long, TeamEvaluationCriterion> criteria) {
        PreparedExportTable table = new PreparedExportTable("학생 발표평가",
                "마일스톤 ID", "마일스톤", "평가자 학번", "평가 대상 팀 ID", "평가 대상 팀명",
                "제출 여부", "제출 시각", "평가 항목 ID", "평가 항목", "최대 점수", "점수");

        for (Milestone milestone : milestones) {
            List<TeamEvaluation> evaluations = teamEvaluationRepository
                    .findAllByMilestoneId(milestone.getId()).stream()
                    .filter(evaluation -> teamNames.containsKey(evaluation.getRateeTeamId()))
                    .sorted(Comparator.comparing(TeamEvaluation::getRateeTeamId)
                            .thenComparing(TeamEvaluation::getRaterId))
                    .toList();
            Map<Long, List<TeamEvaluationScore>> scores = scoresByEvaluation(
                    evaluations.stream().filter(TeamEvaluation::isSubmitted).toList(), criteria.keySet());
            evaluations.forEach(evaluation -> writeStudentEvaluation(table, milestone, evaluation,
                    teamNames, criteria, scores.getOrDefault(evaluation.getId(), List.of())));
        }
        return table;
    }

    private Map<Long, List<TeamEvaluationScore>> scoresByEvaluation(List<TeamEvaluation> evaluations,
            Set<Long> criterionIds) {
        List<Long> evaluationIds = evaluations.stream().map(TeamEvaluation::getId).toList();
        if (evaluationIds.isEmpty()) {
            return Map.of();
        }
        return teamScoreRepository.findAllByTeamEvaluationIds(evaluationIds).stream()
                .filter(score -> criterionIds.contains(score.getCriterionId()))
                .collect(Collectors.groupingBy(TeamEvaluationScore::getTeamEvaluationId));
    }

    private void writeStudentEvaluation(PreparedExportTable table, Milestone milestone,
            TeamEvaluation evaluation, Map<Long, String> teamNames,
            Map<Long, TeamEvaluationCriterion> criteria, List<TeamEvaluationScore> scores) {
        if (scores.isEmpty()) {
            table.row(milestone.getId(), milestone.getTitle(), evaluation.getRaterId(),
                    evaluation.getRateeTeamId(), teamNames.get(evaluation.getRateeTeamId()),
                    evaluation.isSubmitted(), evaluation.getSubmittedAt(), null, null, null, null);
            return;
        }
        scores.stream()
                .sorted(Comparator.comparingInt(score -> criteria.get(score.getCriterionId()).getDisplayOrder()))
                .forEach(score -> {
                    TeamEvaluationCriterion criterion = criteria.get(score.getCriterionId());
                    table.row(milestone.getId(), milestone.getTitle(), evaluation.getRaterId(),
                            evaluation.getRateeTeamId(), teamNames.get(evaluation.getRateeTeamId()),
                            evaluation.isSubmitted(), evaluation.getSubmittedAt(), criterion.getId(),
                            criterion.getTitle(), criterion.getMaxScore(), score.getScore());
                });
    }
}
