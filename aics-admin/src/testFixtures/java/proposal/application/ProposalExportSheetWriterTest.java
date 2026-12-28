package proposal.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import com.fasterxml.jackson.databind.ObjectMapper;
import kgu.developers.admin.proposal.application.ProposalExportSheetWriter;
import kgu.developers.domain.project.application.query.ProposalExportData;
import kgu.developers.domain.project.domain.ApprovalStatus;
import kgu.developers.domain.project.domain.ProposalSectionType;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class ProposalExportSheetWriterTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void writesAllSheetsIncludingCurrentTeamOperationAndConsent() throws Exception {
        try (Workbook workbook = export(List.of(data("설명", "[{\"name\":\"주문\",\"description\":\"주문 목록\",\"expectedCount\":100}]",
                "[{\"title\":\"첫 화면\",\"description\":\"검색\",\"imageFileId\":5}]", "[{\"url\":\"https://example.com\"}]")))) {
            assertThat(workbook.getNumberOfSheets()).isEqualTo(7);
            Sheet summary = workbook.getSheet("제안서목록");
            assertThat(value(summary, 1, "팀 ID")).isEqualTo("1");
            assertThat(value(summary, 1, "프로젝트 ID")).isEqualTo("11");
            assertThat(value(summary, 1, "제안 완료 여부")).isEqualTo("미완료");
            assertThat(value(summary, 1, "승인 상태")).isEqualTo("수정 요청");
            assertThat(value(summary, 1, "내보내기 유의사항")).isEmpty();
            assertThat(value(workbook.getSheet("제안서데이터"), 1, "데이터명")).isEqualTo("주문");
            assertThat(value(workbook.getSheet("제안서화면"), 1, "이미지 상태")).isEqualTo("확인됨");
            assertThat(value(workbook.getSheet("제안서화면"), 1, "파일명")).isEqualTo("screen.png");
            assertThat(value(workbook.getSheet("제안서링크"), 1, "JSON 원문")).contains("https://example.com");
            Sheet body = workbook.getSheet("제안서본문");
            assertThat(value(body, 4, "본문")).isEqualTo("팀 규칙");
            assertThat(value(body, 5, "본문")).isEqualTo("정기 회의");
            Sheet consent = workbook.getSheet("제안서팀원동의");
            assertThat(value(consent, 1, "학번")).isEqualTo("00123");
            assertThat(value(consent, 1, "역할")).isEqualTo("개발");
            assertThat(value(consent, 1, "현재 리비전 동의 여부")).isEqualTo("동의");
        }
    }

    @Test
    void keepsHeadersForEmptySectionAndListsUnwrittenTeams() throws Exception {
        try (Workbook workbook = export(List.of())) {
            assertThat(workbook.getNumberOfSheets()).isEqualTo(7);
            for (Sheet sheet : workbook) assertThat(sheet.getPhysicalNumberOfRows()).isEqualTo(1);
        }
        var unwritten = new ProposalExportData(7L, 1L, "팀", "규칙", "회의", null, List.of(), List.of(), Map.of(), 0);
        try (Workbook workbook = export(List.of(unwritten))) {
            assertThat(value(workbook.getSheet("제안서목록"), 1, "작성 여부")).isEqualTo("미작성");
            assertThat(workbook.getSheet("제안서본문").getPhysicalNumberOfRows()).isEqualTo(3);
        }
    }

    @Test
    void exportsTeamOperationAndMemberRolesWithoutAProjectOrConsent() throws Exception {
        var unwritten = new ProposalExportData(7L, 1L, "미작성 팀", "=팀 규칙", "매주 월요일", null,
            List.of(new ProposalExportData.Member("00123", "김학생", true, "개발", null),
                new ProposalExportData.Member("00456", "이학생", false, "기획", null)),
            List.of(), Map.of(), 0);
        try (Workbook workbook = export(List.of(unwritten))) {
            Sheet summary = workbook.getSheet("제안서목록");
            assertThat(value(summary, 1, "작성 여부")).isEqualTo("미작성");
            assertThat(value(summary, 1, "프로젝트 ID")).isEmpty();
            assertThat(value(summary, 1, "내보내기 유의사항")).isEmpty();
            Sheet body = workbook.getSheet("제안서본문");
            assertThat(body.getPhysicalNumberOfRows()).isEqualTo(3);
            assertThat(value(body, 1, "팀 ID")).isEqualTo("1");
            assertThat(value(body, 1, "프로젝트 ID")).isEmpty();
            assertThat(value(body, 1, "필드")).isEqualTo("팀 규칙");
            assertThat(value(body, 1, "본문")).isEqualTo("=팀 규칙");
            var rule = body.getRow(1).getCell(column(body, "본문"));
            assertThat(rule.getCellType()).isEqualTo(CellType.STRING);
            assertThat(rule.getCellStyle().getQuotePrefixed()).isTrue();
            assertThat(value(body, 2, "필드")).isEqualTo("회의 일정");
            assertThat(value(body, 2, "본문")).isEqualTo("매주 월요일");
            Sheet members = workbook.getSheet("제안서팀원동의");
            assertThat(members.getPhysicalNumberOfRows()).isEqualTo(3);
            assertThat(value(members, 1, "학번")).isEqualTo("00123");
            assertThat(value(members, 1, "이름")).isEqualTo("김학생");
            assertThat(value(members, 1, "팀장 여부")).isEqualTo("팀장");
            assertThat(value(members, 1, "역할")).isEqualTo("개발");
            assertThat(value(members, 2, "학번")).isEqualTo("00456");
            assertThat(value(members, 2, "팀장 여부")).isEqualTo("팀원");
            assertThat(value(members, 2, "역할")).isEqualTo("기획");
            for (int row = 1; row <= 2; row++) {
                assertThat(value(members, row, "팀 ID")).isEqualTo("1");
                for (String header : List.of("프로젝트 ID", "제안 리비전", "현재 리비전 동의 여부", "동의 시각")) {
                    assertThat(value(members, row, header)).isEmpty();
                }
            }
            for (String name : List.of("제안서데이터", "제안서화면", "제안서링크", "제안서작성현황")) {
                assertThat(workbook.getSheet(name).getPhysicalNumberOfRows()).isEqualTo(1);
            }
        }
    }

    @Test
    void preservesLongTextAndSurrogatePairsAcrossContinuationRows() throws Exception {
        var random = new java.util.Random(358);
        String prefix = random.ints(32766, 0xAC00, 0xD7A4)
            .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
        String text = prefix + "😀\n" + prefix.substring(0, 8000);
        try (Workbook workbook = export(List.of(data(text, "[]", "[]", "[]")))) {
            Sheet sheet = workbook.getSheet("제안서본문");
            StringBuilder restored = new StringBuilder();
            for (int i = 1; i <= sheet.getLastRowNum(); i++) {
                if (!value(sheet, i, "필드").equals("설명")) continue;
                String part = value(sheet, i, "본문");
                assertThat(part.length()).isLessThanOrEqualTo(32767);
                if (!part.isEmpty()) assertThat(Character.isHighSurrogate(part.charAt(part.length() - 1))).isFalse();
                restored.append(part);
            }
            assertThat(restored.toString()).isEqualTo(text);
            assertThat(value(sheet, 2, "분할번호")).isEqualTo("2");
        }
    }

    @Test
    void preservesLegacyJsonAndUnknownFieldsWithoutDroppingContent() throws Exception {
        try (Workbook workbook = export(List.of(data("설명", "{\"legacy\":\"데이터 원문\"}",
                "[\"레거시 화면\",{\"title\":\"화면\",\"newField\":\"미래 값\"}]", "\"링크 원문\"")))) {
            assertThat(value(workbook.getSheet("제안서데이터"), 1, "JSON 원문")).isEqualTo("{\"legacy\":\"데이터 원문\"}");
            assertThat(value(workbook.getSheet("제안서화면"), 1, "JSON 원문")).isEqualTo("\"레거시 화면\"");
            assertThat(value(workbook.getSheet("제안서화면"), 2, "JSON 원문")).contains("미래 값");
            assertThat(value(workbook.getSheet("제안서링크"), 1, "JSON 원문")).isEqualTo("\"링크 원문\"");
        }
    }

    @Test
    void ordinaryCellsDoNotHaveQuotePrefix() throws Exception {
        try (Workbook workbook = export(List.of(data("일반 본문", "[]", "[]", "[]")))) {
            for (Sheet sheet : workbook) {
                for (var row : sheet) {
                    for (var cell : row) {
                        assertThat(cell.getCellStyle().getQuotePrefixed())
                            .as("%s!%s", sheet.getSheetName(), cell.getAddress()).isFalse();
                    }
                }
            }
            assertThat(value(workbook.getSheet("제안서팀원동의"), 1, "학번")).isEqualTo("00123");
        }
    }

    @Test
    void keepsFormulaLikeValuesAsQuotedStringsAndPreservesExactCellLimit() throws Exception {
        for (String text : List.of("=HYPERLINK(\"https://example.com\")", "+1", "-1", "@SUM(A1)", "가".repeat(32767))) {
            try (Workbook workbook = export(List.of(data(text, "[]", "[]", "[]")))) {
                Sheet sheet = workbook.getSheet("제안서본문");
                var cell = sheet.getRow(1).getCell(column(sheet, "본문"));
                assertThat(cell.getCellType()).isEqualTo(CellType.STRING);
                assertThat(cell.getStringCellValue()).isEqualTo(text);
                if (text.length() < 32767) assertThat(cell.getCellStyle().getQuotePrefixed()).isTrue();
            }
        }
    }

    @Test
    void writesBeyondSxssfWindowWithoutRevisitingFlushedRows() throws Exception {
        var data = data("설명", "[]", "[]", "[]");
        try (Workbook workbook = export(IntStream.range(0, 205).mapToObj(i -> data).toList())) {
            Sheet summary = workbook.getSheet("제안서목록");
            assertThat(summary.getPhysicalNumberOfRows()).isEqualTo(206);
            assertThat(value(summary, 205, "제목")).isEqualTo("제목");
        }
    }

    @Test
    void marksInvalidAndMissingImageReferencesWithoutExternalUrls() throws Exception {
        try (Workbook workbook = export(List.of(data("설명", "[]",
                "[{\"imageFileId\":\"5\"},{\"imageFileId\":9223372036854775808},{\"title\":\"이미지 없음\"}]", "[]")))) {
            Sheet screens = workbook.getSheet("제안서화면");
            assertThat(value(screens, 1, "이미지 상태")).isEqualTo("잘못된 파일 ID");
            assertThat(value(screens, 2, "이미지 상태")).isEqualTo("잘못된 파일 ID");
            assertThat(value(screens, 3, "이미지 상태")).isEqualTo("미등록");
        }
    }

    @Test
    void warnsAboutDuplicateProjectsAndExcludedProposalAndApprovalHistory() throws Exception {
        var row = data("설명", "[]", "[]", "[]");
        var duplicate = new ProposalExportData(row.sectionId(), row.teamId(), row.teamName(), row.kickoffRule(),
            row.meetingSchedule(), row.proposal(), row.members(), row.sections(), row.images(), 3);
        try (Workbook workbook = export(List.of(duplicate, row))) {
            Sheet summary = workbook.getSheet("제안서목록");
            assertThat(value(summary, 1, "내보내기 유의사항"))
                .isEqualTo("활성 프로젝트 3건 중 최소 ID 11만 내보냄. 나머지 2건의 제안서 및 승인 이력은 제외됨.");
            assertThat(value(summary, 2, "내보내기 유의사항")).isEmpty();
        }
    }

    private Workbook export(List<ProposalExportData> rows) throws Exception {
        try (SXSSFWorkbook workbook = new SXSSFWorkbook(100); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ProposalExportSheetWriter.write(workbook, rows);
            workbook.write(out);
            return new XSSFWorkbook(new ByteArrayInputStream(out.toByteArray()));
        }
    }

    private ProposalExportData data(String description, String data, String screens, String links) throws Exception {
        var proposal = new ProposalExportData.Proposal(11L, 12L, "제목", description, "목표",
            mapper.readTree(data), mapper.readTree(screens), "https://github.com/example", mapper.readTree(links),
            "진행 일정", ApprovalStatus.REVISION_REQUESTED, null, 3L, null, null);
        return new ProposalExportData(7L, 1L, "팀", "팀 규칙", "정기 회의", proposal,
            List.of(new ProposalExportData.Member("00123", "김학생", true, "개발", LocalDateTime.of(2026, 12, 18, 15, 0))),
            List.of(new ProposalExportData.Section(ProposalSectionType.TOPIC, null, null, null, null)),
            Map.of(5L, new ProposalExportData.Image("screen.png", "확인됨", "screen-key")), 1);
    }

    private int column(Sheet sheet, String header) {
        for (var cell : sheet.getRow(0)) if (cell.getStringCellValue().equals(header)) return cell.getColumnIndex();
        throw new AssertionError("Missing column: " + header);
    }

    private String value(Sheet sheet, int row, String header) {
        return sheet.getRow(row).getCell(column(sheet, header)).getStringCellValue();
    }
}
