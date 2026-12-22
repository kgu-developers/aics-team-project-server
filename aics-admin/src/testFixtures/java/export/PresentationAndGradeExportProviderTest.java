package export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import kgu.developers.admin.export.application.GradeExportProvider;
import kgu.developers.admin.export.application.PresentationEvaluationExportProvider;
import kgu.developers.domain.evaluation.domain.Grade;
import kgu.developers.domain.evaluation.domain.GradeRepository;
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
import kgu.developers.domain.milestone.domain.MilestoneSchedule;
import kgu.developers.domain.milestone.domain.MilestoneStatus;
import kgu.developers.domain.milestone.domain.MilestoneType;
import kgu.developers.domain.team.domain.Team;
import kgu.developers.domain.team.domain.TeamRepository;

@ExtendWith(MockitoExtension.class)
class PresentationAndGradeExportProviderTest {

    private static final Long SECTION_ID = 7L;

    @Mock MilestoneRepository milestoneRepository;
    @Mock TeamRepository teamRepository;
    @Mock TeamEvaluationCriterionRepository criterionRepository;
    @Mock ProfessorPresentationEvaluationRepository professorEvaluationRepository;
    @Mock ProfessorPresentationEvaluationScoreRepository professorScoreRepository;
    @Mock TeamEvaluationRepository teamEvaluationRepository;
    @Mock TeamEvaluationScoreRepository teamScoreRepository;
    @Mock GradeRepository gradeRepository;

    @Test
    void 발표평가는_교수와_학생_원본을_분반_범위로_내보낸다() throws Exception {
        Milestone presentation = presentationMilestone(100L, SECTION_ID);
        Milestone general = generalMilestone(200L, SECTION_ID);
        Team owned = Team.builder().id(10L).sectionId(SECTION_ID).name("알파").build();
        Team foreign = Team.builder().id(20L).sectionId(99L).name("외부").build();
        TeamEvaluationCriterion criterion = TeamEvaluationCriterion.restore(
                30L, SECTION_ID, "발표 완성도", 10, 0, null, null, null);
        ProfessorPresentationEvaluation ownedProfessor = ProfessorPresentationEvaluation.restore(
                40L, 100L, 10L, "professor", "메모", LocalDateTime.of(2026, 12, 1, 10, 0), null, null);
        ProfessorPresentationEvaluation foreignProfessor = ProfessorPresentationEvaluation.restore(
                41L, 100L, 20L, "professor", null, LocalDateTime.of(2026, 12, 1, 10, 1), null, null);
        TeamEvaluation ownedStudent = TeamEvaluation.restore(
                50L, 100L, "202600001", 10L, LocalDateTime.of(2026, 12, 1, 11, 0), null, null, null);
        TeamEvaluation foreignStudent = TeamEvaluation.restore(
                51L, 100L, "202600002", 20L, LocalDateTime.of(2026, 12, 1, 11, 1), null, null, null);
        TeamEvaluation unsubmittedStudent = TeamEvaluation.restore(
                52L, 100L, "202600003", 10L, null, null, null, null);

        given(milestoneRepository.findAllBySectionIdOrderByWeekNumber(SECTION_ID))
                .willReturn(List.of(presentation, general));
        given(teamRepository.findAllBySectionId(SECTION_ID)).willReturn(List.of(owned));
        given(criterionRepository.findAllBySectionIdOrderByDisplayOrder(SECTION_ID))
                .willReturn(List.of(criterion));
        given(professorEvaluationRepository.findAllByMilestoneId(100L))
                .willReturn(List.of(ownedProfessor, foreignProfessor));
        given(professorScoreRepository.findAllByEvaluationIdIn(List.of(40L)))
                .willReturn(List.of(new ProfessorPresentationEvaluationScore(60L, 40L, 30L, 8)));
        given(teamEvaluationRepository.findAllByMilestoneId(100L))
                .willReturn(List.of(ownedStudent, foreignStudent, unsubmittedStudent));
        given(teamScoreRepository.findAllByTeamEvaluationIds(List.of(50L)))
                .willReturn(List.of(TeamEvaluationScore.restore(70L, 50L, 30L, 9, null, null, null)));

        PresentationEvaluationExportProvider provider = new PresentationEvaluationExportProvider(
                milestoneRepository, teamRepository, criterionRepository,
                professorEvaluationRepository, professorScoreRepository,
                teamEvaluationRepository, teamScoreRepository);

        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            provider.prepareSheet(SECTION_ID).writeTo(workbook);

            assertThat(workbook.getSheet("팀 발표평가 항목").getRow(1).getCell(2).getStringCellValue())
                    .isEqualTo("발표 완성도");
            Sheet professor = workbook.getSheet("교수 발표평가");
            Sheet student = workbook.getSheet("학생 발표평가");
            assertThat(professor.getLastRowNum()).isEqualTo(1);
            assertThat(professor.getRow(1).getCell(3).getStringCellValue()).isEqualTo("알파");
            assertThat(professor.getRow(1).getCell(9).getNumericCellValue()).isEqualTo(8);
            assertThat(student.getLastRowNum()).isEqualTo(2);
            assertThat(student.getRow(1).getCell(2).getStringCellValue()).isEqualTo("202600001");
            assertThat(student.getRow(1).getCell(10).getNumericCellValue()).isEqualTo(9);
            assertThat(student.getRow(2).getCell(2).getStringCellValue()).isEqualTo("202600003");
            assertThat(student.getRow(2).getCell(5).getStringCellValue()).isEqualTo("false");
            assertThat(student.getRow(2).getCell(10).getStringCellValue()).isEmpty();
        }
    }

    @Test
    void 성적은_해당_분반_팀의_행만_내보낸다() throws Exception {
        Team owned = Team.builder().id(10L).sectionId(SECTION_ID).name("알파").build();
        Grade included = Grade.restore(1L, SECTION_ID, 10L, "202600001",
                BigDecimal.valueOf(80), BigDecimal.valueOf(1.1), BigDecimal.valueOf(88),
                BigDecimal.ZERO, "조정 없음", "{}", LocalDateTime.of(2026, 12, 2, 10, 0),
                null, null, null);
        Grade foreignTeam = Grade.restore(2L, SECTION_ID, 20L, "202600002",
                BigDecimal.valueOf(70), BigDecimal.ONE, BigDecimal.valueOf(70),
                BigDecimal.ZERO, null, "{}", LocalDateTime.of(2026, 12, 2, 10, 0),
                null, null, null);
        given(teamRepository.findAllBySectionId(SECTION_ID)).willReturn(List.of(owned));
        given(gradeRepository.findAllBySectionId(SECTION_ID)).willReturn(List.of(included, foreignTeam));

        GradeExportProvider provider = new GradeExportProvider(gradeRepository, teamRepository);

        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            provider.prepareSheet(SECTION_ID).writeTo(workbook);

            Sheet sheet = workbook.getSheet("성적");
            assertThat(sheet.getLastRowNum()).isEqualTo(1);
            assertThat(sheet.getRow(1).getCell(2).getStringCellValue()).isEqualTo("알파");
            assertThat(sheet.getRow(1).getCell(3).getStringCellValue()).isEqualTo("202600001");
            assertThat(sheet.getRow(1).getCell(6).getNumericCellValue()).isEqualTo(88);
        }
    }

    private Milestone presentationMilestone(Long id, Long sectionId) {
        return Milestone.restore(id, sectionId, "발표", null, 10, MilestoneStatus.CLOSED,
                new MilestoneSchedule(null, LocalDateTime.of(2026, 12, 1, 9, 0),
                        null, null, null, null),
                MilestoneType.PRESENTATION);
    }

    private Milestone generalMilestone(Long id, Long sectionId) {
        return Milestone.restore(id, sectionId, "일반", null, 11, MilestoneStatus.CLOSED,
                new MilestoneSchedule(null, LocalDateTime.of(2026, 12, 8, 9, 0),
                        null, null, null, null),
                MilestoneType.GENERAL);
    }
}
