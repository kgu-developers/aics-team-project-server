package topiccandidate.application;

import static org.assertj.core.api.Assertions.assertThat;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.IntStream;
import kgu.developers.admin.topiccandidate.application.TopicExportSheetWriter;
import kgu.developers.domain.project.domain.ApprovalStatus;
import kgu.developers.domain.topicCandidate.application.query.TopicExportData;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class TopicExportSheetWriterTest {
    private final LocalDateTime now=LocalDateTime.of(2026,12,18,17,0);

    @Test
    void writesFourSheetsWithConsistentCountsAndIndependentCompletionState() throws Exception {
        try(Workbook workbook=export(List.of(data("제목","본문")))) {
            assertThat(workbook.getNumberOfSheets()).isEqualTo(4);
            Sheet summary=workbook.getSheet("주제선정현황");
            assertThat(value(summary,1,"내보내기 유의사항")).isEmpty();
            assertThat(value(summary,1,"유효 후보 수")).isEqualTo("1");
            assertThat(value(summary,1,"유효 득표 수")).isEqualTo("1");
            assertThat(value(summary,1,"동의 인원")).isEqualTo("1");
            assertThat(value(summary,1,"동의 대상 인원")).isEqualTo("2");
            assertThat(value(summary,1,"제안 완료 여부")).isEqualTo("완료");
            assertThat(value(workbook.getSheet("주제후보"),1,"현재 프로젝트 연결 여부")).isEqualTo("연결됨");
            Sheet consent=workbook.getSheet("주제승인현황(제안서동의)");
            assertThat(value(consent,1,"학번")).isEqualTo("00123");
            assertThat(value(consent,1,"동의 상태")).isEqualTo("동의");
            assertThat(value(consent,2,"동의 상태")).isEqualTo("미동의");
            assertThat(value(workbook.getSheet("주제투표"),1,"레코드 생성 시각")).isEqualTo(now.toString());
            assertThat(value(workbook.getSheet("주제투표"),1,"최근 변경 시각")).isEqualTo(now.plusDays(1).toString());
        }
    }

    @Test
    void keepsEmptyHeadersAndTeamsWithoutProjectsOrVotes() throws Exception {
        try(Workbook workbook=export(List.of())) {
            assertThat(workbook.getNumberOfSheets()).isEqualTo(4);
            for(Sheet sheet:workbook) assertThat(sheet.getPhysicalNumberOfRows()).isEqualTo(1);
        }
        var empty=new TopicExportData(1L,"후보 없는 팀",null,List.of(),List.of(),
            List.of(new TopicExportData.Approval("00123",null,false,null,null)),0);
        try(Workbook workbook=export(List.of(empty))) {
            assertThat(value(workbook.getSheet("주제선정현황"),1,"내보내기 유의사항")).isEmpty();
            assertThat(value(workbook.getSheet("주제선정현황"),1,"후보 연결 상태")).isEqualTo("프로젝트 없음");
            assertThat(value(workbook.getSheet("주제선정현황"),1,"유효 후보 수")).isEqualTo("0");
            assertThat(value(workbook.getSheet("주제승인현황(제안서동의)"),1,"동의 상태")).isEqualTo("프로젝트 없음");
            assertThat(value(workbook.getSheet("주제승인현황(제안서동의)"),1,"제안서 리비전")).isEmpty();
        }
    }

    @Test
    void warnsOnlyForDuplicateActiveProjectsWithSelectedIdAndExcludedCount() throws Exception {
        var row=data("제목","본문");
        for (long count : List.of(2L,3L)) {
            var duplicate=new TopicExportData(row.teamId(),row.teamName(),row.project(),
                row.candidates(),row.votes(),row.approvals(),count);
            try(Workbook workbook=export(List.of(duplicate))) {
                Sheet summary=workbook.getSheet("주제선정현황");
                assertThat(value(summary,1,"내보내기 유의사항")).isEqualTo(
                    "활성 프로젝트 " + count + "건 중 최소 ID 21만 내보냄. 나머지 " + (count-1)
                        + "건의 주제 선정 및 승인 이력은 제외됨.");
            }
        }
    }

    @Test
    void preservesLongDescriptionsSurrogatePairsAndContinuationIdentity() throws Exception {
        var random=new java.util.Random(359);
        String prefix=random.ints(32766,0xAC00,0xD7A4)
            .collect(StringBuilder::new,StringBuilder::appendCodePoint,StringBuilder::append).toString();
        String text=prefix+"😀\n"+prefix.substring(0,8000);
        try(Workbook workbook=export(List.of(data("제목",text)))) {
            Sheet candidates=workbook.getSheet("주제후보");
            assertThat(value(candidates,1,"후보 ID")).isEqualTo("11");
            assertThat(value(candidates,2,"후보 ID")).isEqualTo("11");
            assertThat(value(candidates,2,"분할번호")).isEqualTo("2");
            String first=value(candidates,1,"설명");
            String second=value(candidates,2,"설명");
            assertThat(first.length()).isLessThanOrEqualTo(32767);
            assertThat(Character.isHighSurrogate(first.charAt(first.length()-1))).isFalse();
            assertThat(first+second).isEqualTo(text);
        }
    }

    @Test
    void quotesOnlyFormulaLikeInputsAndKeepsIdentifiersAsStrings() throws Exception {
        for(String text:List.of("일반 제목","=HYPERLINK(\"https://example.invalid\")","+1","-1","@SUM(A1)","'원문 따옴표")) {
            try(Workbook workbook=export(List.of(data(text,"설명")))) {
                Sheet candidates=workbook.getSheet("주제후보");
                var cell=candidates.getRow(1).getCell(column(candidates,"제목"));
                assertThat(cell.getCellType()).isEqualTo(CellType.STRING);
                assertThat(cell.getStringCellValue()).isEqualTo(text);
                assertThat(cell.getCellStyle().getQuotePrefixed()).isEqualTo(!text.equals("일반 제목")&&!text.equals("'원문 따옴표"));
                assertThat(value(candidates,1,"제안자 학번")).isEqualTo("00123");
                assertThat(candidates.getRow(1).getCell(0).getCellStyle().getQuotePrefixed()).isFalse();
            }
        }
    }

    @Test
    void retainsFirstAndLastRowsBeyondTheSxssfWindow() throws Exception {
        var data=data("제목","설명");
        try(Workbook workbook=export(IntStream.range(0,205).mapToObj(i -> data).toList())) {
            Sheet summary=workbook.getSheet("주제선정현황");
            assertThat(summary.getPhysicalNumberOfRows()).isEqualTo(206);
            assertThat(value(summary,205,"현재 제목")).isEqualTo("프로젝트");
        }
    }

    private TopicExportData data(String title,String description) {
        return new TopicExportData(1L,"팀",new TopicExportData.Project(21L,"프로젝트",11L,"후보 연결",ApprovalStatus.APPROVED,3,now),
            List.of(new TopicExportData.Candidate(11L,title,description,"00123","김학생",true,1,now,now)),
            List.of(new TopicExportData.Vote(31L,11L,title,"00123","김학생",now,now.plusDays(1))),
            List.of(new TopicExportData.Approval("00123","김학생",true,41L,now),
                new TopicExportData.Approval("00234","이학생",false,null,null)),1);
    }
    private Workbook export(List<TopicExportData> data) throws Exception {
        try(SXSSFWorkbook workbook=new SXSSFWorkbook(100);var output=new ByteArrayOutputStream()) {
            TopicExportSheetWriter.write(workbook,data);
            workbook.write(output);
            return new XSSFWorkbook(new ByteArrayInputStream(output.toByteArray()));
        }
    }
    private int column(Sheet sheet,String header) {
        for(var cell:sheet.getRow(0)) if(cell.getStringCellValue().equals(header)) return cell.getColumnIndex();
        throw new AssertionError(header);
    }
    private String value(Sheet sheet,int row,String header) { return sheet.getRow(row).getCell(column(sheet,header)).getStringCellValue(); }
}
