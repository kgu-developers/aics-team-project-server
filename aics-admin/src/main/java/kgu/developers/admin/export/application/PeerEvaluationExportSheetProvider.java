package kgu.developers.admin.export.application;

import org.apache.poi.ss.usermodel.Workbook;
import org.springframework.stereotype.Component;

import kgu.developers.domain.evaluation.application.query.PeerEvaluationExportData;
import kgu.developers.domain.evaluation.application.query.PeerEvaluationExportQueryService;
import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class PeerEvaluationExportSheetProvider implements ExportSheetProvider {
    private final PeerEvaluationExportQueryService queryService;

    @Override
    public String key() {
        return "peerEvaluation";
    }

    @Override
    public PreparedSheet prepareSheet(Long sectionId) {
        PeerEvaluationExportData data = queryService.getBySectionId(sectionId);

        return workbook -> writeResponses(workbook, data);
    }

    private void writeResponses(Workbook workbook, PeerEvaluationExportData data) {
        ExportTable forms = new ExportTable(workbook, "상호평가양식",
                "양식ID", "분반ID", "마일스톤ID", "익명여부", "시작시각", "종료시각", "생성시각", "수정시각");
        data.forms().forEach(form -> forms.row(
                form.getId(), form.getSectionId(), form.getMilestoneId(), form.isAnonymous(),
                form.getOpensAt(), form.getClosesAt(), form.getCreatedAt(), form.getUpdatedAt()));

        ExportTable questions = new ExportTable(workbook, "상호평가질문",
                "질문ID", "양식ID", "표시순서", "유형", "최대점수", "질문", "생성시각", "수정시각");
        data.questions().forEach(question -> questions.row(
                question.getId(), question.getFormId(), question.getDisplayOrder(), question.getType(),
                question.getMaxScore(), question.getText(), question.getCreatedAt(), question.getUpdatedAt()));

        ExportTable responses = new ExportTable(workbook, "상호평가응답",
                "응답ID", "양식ID", "평가자학번", "평가대상학번", "제출시각", "본인기여도",
                "프로젝트회고", "생성시각", "수정시각");
        data.responses().forEach(response -> responses.row(
                response.getId(), response.getFormId(), response.getEvaluatorId(), response.getTargetId(),
                response.getSubmittedAt(), response.getSelfContribution(), response.getProjectReviewComment(),
                response.getCreatedAt(), response.getUpdatedAt()));

        ExportTable answers = new ExportTable(workbook, "상호평가답변",
                "답변ID", "응답ID", "질문ID", "점수", "서술답변", "생성시각", "수정시각");
        data.answers().forEach(answer -> answers.row(
                answer.getId(), answer.getResponseId(), answer.getQuestionId(), answer.getScore(),
                answer.getTextAnswer(), answer.getCreatedAt(), answer.getUpdatedAt()));

        ExportTable submissions = new ExportTable(workbook, "상호평가제출",
                "제출ID", "양식ID", "평가자학번", "본인기여내용", "프로젝트회고", "성찰내용",
                "상태", "제출시각", "생성시각", "수정시각");
        data.submissions().forEach(submission -> submissions.row(
                submission.getId(), submission.getFormId(), submission.getEvaluatorId(),
                submission.getSelfContribution(), submission.getProjectReviewComment(), submission.getReflectionComment(),
                submission.getStatus(), submission.getSubmittedAt(), submission.getCreatedAt(), submission.getUpdatedAt()));

        ExportTable teammateAnswers = new ExportTable(workbook, "상호평가팀원답변",
                "팀원답변ID", "제출ID", "평가대상학번", "기여도", "기여상세", "팀원평가");
        data.teammateAnswers().forEach(answer -> teammateAnswers.row(
                answer.getId(), answer.getSubmissionId(), answer.getTargetUserId(), answer.getContributionPercent(),
                answer.getContributionDetail(), answer.getTeammateAssessment()));
    }
}
