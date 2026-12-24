package export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import kgu.developers.admin.export.application.PeerEvaluationExportSheetProvider;
import kgu.developers.domain.evaluation.application.query.PeerEvaluationExportData;
import kgu.developers.domain.evaluation.application.query.PeerEvaluationExportQueryService;
import kgu.developers.domain.evaluation.domain.PeerEvaluationAnswer;
import kgu.developers.domain.evaluation.domain.PeerEvaluationForm;
import kgu.developers.domain.evaluation.domain.PeerEvaluationQuestion;
import kgu.developers.domain.evaluation.domain.PeerEvaluationResponse;
import kgu.developers.domain.evaluation.domain.PeerEvaluationSubmission;
import kgu.developers.domain.evaluation.domain.PeerEvaluationSubmissionStatus;
import kgu.developers.domain.evaluation.domain.PeerEvaluationTeammateAnswer;

class PeerEvaluationExportSheetProviderTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 19, 13, 15);

    @Test
    void writesBothCurrentAndLegacyPeerEvaluationData() throws Exception {
        PeerEvaluationExportQueryService query = mock(PeerEvaluationExportQueryService.class);
        given(query.getBySectionId(7L)).willReturn(data());

        try (var workbook = new XSSFWorkbook()) {
            new PeerEvaluationExportSheetProvider(query).prepareSheet(7L).writeTo(workbook);

            assertThat(workbook.getNumberOfSheets()).isEqualTo(6);
            assertThat(workbook.getSheet("상호평가양식").getRow(1).getCell(1).getStringCellValue()).isEqualTo("7");
            assertThat(workbook.getSheet("상호평가질문").getRow(1).getCell(5).getStringCellValue()).isEqualTo("협업 점수");
            assertThat(workbook.getSheet("상호평가응답").getRow(1).getCell(2).getStringCellValue()).isEqualTo("202600001");
            assertThat(workbook.getSheet("상호평가답변").getRow(1).getCell(3).getCellType())
                    .isEqualTo(CellType.NUMERIC);
            assertThat(workbook.getSheet("상호평가제출").getRow(1).getCell(5).getStringCellValue())
                    .isEqualTo("다음에는 더 일찍 공유하겠습니다.");
            assertThat(workbook.getSheet("상호평가팀원답변").getRow(1).getCell(3).getNumericCellValue())
                    .isEqualTo(80.0);
            assertThat(workbook.getSheet("상호평가팀원답변").getRow(1).getCell(5).getCellStyle().getQuotePrefixed())
                    .isTrue();
        }
    }

    private PeerEvaluationExportData data() {
        PeerEvaluationForm form = PeerEvaluationForm.restore(
                11L, 7L, 31L, true, NOW.minusDays(2), NOW.plusDays(2), NOW.minusDays(3), NOW, null);
        PeerEvaluationQuestion question = PeerEvaluationQuestion.restore(
                21L, 11L, "협업 점수", kgu.developers.domain.evaluation.domain.PeerEvaluationQuestionType.SCALE,
                BigDecimal.TEN, 1, NOW, NOW, null);
        PeerEvaluationResponse response = PeerEvaluationResponse.restore(
                41L, 11L, "202600001", "202600002", NOW, new BigDecimal("50"), "좋았습니다.", NOW, NOW, null);
        PeerEvaluationAnswer answer = PeerEvaluationAnswer.restore(
                51L, 41L, 21L, new BigDecimal("8"), null, NOW, NOW, null);
        PeerEvaluationSubmission submission = PeerEvaluationSubmission.builder()
                .id(61L).formId(11L).evaluatorId("202600001")
                .selfContribution("백엔드 구현").projectReviewComment("협업이 좋았습니다.")
                .reflectionComment("다음에는 더 일찍 공유하겠습니다.")
                .status(PeerEvaluationSubmissionStatus.SUBMITTED).submittedAt(NOW).createdAt(NOW).updatedAt(NOW)
                .build();
        PeerEvaluationTeammateAnswer teammateAnswer = PeerEvaluationTeammateAnswer.builder()
                .id(71L).submissionId(61L).targetUserId("202600002").contributionPercent(80)
                .contributionDetail("API 구현").teammateAssessment("=WEBSERVICE(\"https://example.com\")")
                .build();
        return new PeerEvaluationExportData(
                List.of(form), List.of(question), List.of(response), List.of(answer),
                List.of(submission), List.of(teammateAnswer));
    }
}
