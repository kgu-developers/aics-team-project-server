package kgu.developers.admin.export.application;

import java.util.Comparator;
import java.util.Map;
import java.util.stream.Collectors;

import org.apache.poi.ss.usermodel.Workbook;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import kgu.developers.domain.evaluation.domain.Grade;
import kgu.developers.domain.evaluation.domain.GradeRepository;
import kgu.developers.domain.team.domain.Team;
import kgu.developers.domain.team.domain.TeamRepository;
import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class GradeExportProvider implements ExportSheetProvider {

    private final GradeRepository gradeRepository;
    private final TeamRepository teamRepository;

    @Override
    public String key() {
        return "grade";
    }

    @Override
    public void write(Workbook workbook, Long sectionId) {
        Map<Long, String> teamNames = teamRepository.findAllBySectionId(sectionId).stream()
                .collect(Collectors.toMap(Team::getId, Team::getName));
        ExportTable table = new ExportTable(workbook, "성적",
                "성적 ID", "팀 ID", "팀명", "학번", "팀 점수", "상호평가 계수", "최종 점수",
                "수동 조정", "조정 사유", "확정 시각", "계산 스냅샷");

        gradeRepository.findAllBySectionId(sectionId).stream()
                .filter(grade -> teamNames.containsKey(grade.getTeamId()))
                .sorted(Comparator.comparing(Grade::getTeamId).thenComparing(Grade::getUserId))
                .forEach(grade -> table.row(grade.getId(), grade.getTeamId(),
                        teamNames.get(grade.getTeamId()), grade.getUserId(), grade.getTeamScore(),
                        grade.getPeerFactor(), grade.getFinalScore(), grade.getManualAdjustment(),
                        grade.getAdjustmentReason(), grade.getFinalizedAt(), grade.getSnapshot()));
    }
}
