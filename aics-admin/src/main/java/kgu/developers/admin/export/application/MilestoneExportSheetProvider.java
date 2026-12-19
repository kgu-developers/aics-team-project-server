package kgu.developers.admin.export.application;

import org.apache.poi.ss.usermodel.Workbook;
import org.springframework.stereotype.Component;

import kgu.developers.domain.milestone.application.query.MilestoneQueryService;
import kgu.developers.domain.milestone.domain.Milestone;
import kgu.developers.domain.milestone.domain.MilestoneSchedule;
import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class MilestoneExportSheetProvider implements ExportSheetProvider {
    private final MilestoneQueryService milestoneQueryService;

    @Override
    public String key() {
        return "milestone";
    }

    @Override
    public void write(Workbook workbook, Long sectionId) {
        ExportTable table = new ExportTable(workbook, "마일스톤",
                "마일스톤 ID", "주차", "제목", "유형", "상태", "작성 시작", "마감", "지각 제출 종료", "수정 종료",
                "평가 시작", "평가 종료", "독립 평가 기간", "마감 전 재제출 허용", "설명");
        for (Milestone milestone : milestoneQueryService.getMilestones(sectionId, null)) {
            MilestoneSchedule schedule = milestone.getSchedule();
            table.row(milestone.getId(), milestone.getWeekNumber(), milestone.getTitle(), milestone.getType(),
                    milestone.getStatus(), schedule.opensAt(), schedule.dueAt(), schedule.lateSubmissionUntil(),
                    schedule.revisionUntil(), schedule.evaluationOpensAt(), schedule.evaluationClosesAt(),
                    schedule.independentEvaluationWindow() ? "예" : "아니오",
                    milestone.isAllowResubmissionBeforeDueAt() ? "예" : "아니오", milestone.getDescription());
        }
    }
}
