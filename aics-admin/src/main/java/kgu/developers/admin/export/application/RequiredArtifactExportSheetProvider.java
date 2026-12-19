package kgu.developers.admin.export.application;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.apache.poi.ss.usermodel.Workbook;
import org.springframework.stereotype.Component;

import kgu.developers.domain.feedback.application.query.RequiredArtifactQueryService;
import kgu.developers.domain.feedback.domain.RequiredArtifact;
import kgu.developers.domain.milestone.application.query.MilestoneQueryService;
import kgu.developers.domain.milestone.domain.Milestone;
import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class RequiredArtifactExportSheetProvider implements ExportSheetProvider {
    private final MilestoneQueryService milestoneQueryService;
    private final RequiredArtifactQueryService requiredArtifactQueryService;

    @Override
    public String key() {
        return "requiredArtifact";
    }

    @Override
    public void write(Workbook workbook, Long sectionId) {
        ExportTable table = new ExportTable(workbook, "필수 산출물",
                "마일스톤 ID", "주차", "마일스톤", "산출물 ID", "산출물명", "유형", "필수 여부",
                "허용 확장자", "최대 크기(MB)", "등록 시각", "수정 시각");
        List<Milestone> milestones = milestoneQueryService.getMilestones(sectionId, null);
        List<Long> ids = milestones.stream().map(Milestone::getId).toList();
        Map<Long, List<RequiredArtifact>> byMilestone = requiredArtifactQueryService.getRequiredArtifactsByMilestones(ids)
                .stream().collect(Collectors.groupingBy(RequiredArtifact::getMilestoneId));
        for (Milestone milestone : milestones) {
            for (RequiredArtifact artifact : byMilestone.getOrDefault(milestone.getId(), List.of())) {
                table.row(milestone.getId(), milestone.getWeekNumber(), milestone.getTitle(), artifact.getId(),
                        artifact.getLabel(), artifact.getType().getDescription(), artifact.isRequired() ? "필수" : "선택",
                        artifact.getAllowedExtensions(), artifact.getMaxFileSizeMb(), artifact.getCreatedAt(),
                        artifact.getUpdatedAt());
            }
        }
    }
}
