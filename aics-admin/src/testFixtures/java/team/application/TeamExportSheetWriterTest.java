package team.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.LongStream;
import kgu.developers.admin.team.application.TeamExportSheetWriter;
import kgu.developers.domain.team.application.query.TeamExportData;
import kgu.developers.domain.team.domain.Status;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class TeamExportSheetWriterTest {
    private static final LocalDateTime TIME=LocalDateTime.of(2026,12,18,10,20);

    @Test
    void roundTripsEveryFieldAndAllLeadersWithoutLiteralApostrophe() throws Exception {
        try(var book=roundTrip(List.of(team(1,"규칙","금",List.of(member(1,true,"01012345678"),member(2,true,"+821011112222"))),
                team(2,"","",List.of(member(3,false,""))),team(3,"","",List.of())))) {
            assertThat(book.getNumberOfSheets()).isEqualTo(2);
            var summary=book.getSheet("팀현황");
            assertThat(summary.getRow(0).getCell(0).getStringCellValue()).isEqualTo("분반 ID");
            assertThat(summary.getRow(1).getCell(3).getStringCellValue()).isEqualTo("팀1");
            assertThat(summary.getRow(1).getCell(4).getStringCellValue()).isEqualTo("CONFIRMED");
            assertThat(summary.getRow(1).getCell(5).getStringCellValue()).isEqualTo("2");
            assertThat(summary.getRow(1).getCell(6).getStringCellValue()).isEqualTo("2");
            assertThat(summary.getRow(1).getCell(7).getStringCellValue()).isEqualTo("001 학생1, 002 학생2");
            assertThat(summary.getRow(2).getCell(6).getStringCellValue()).isEqualTo("0");
            assertThat(summary.getRow(2).getCell(7).getStringCellValue()).isEmpty();
            assertThat(summary.getRow(3).getCell(5).getStringCellValue()).isEqualTo("0");
            var row=book.getSheet("팀원명단").getRow(1);
            assertThat(row).extracting(c -> c.getStringCellValue()).containsExactly(
                "7","1","1","1","팀1","001","학생1","컴공","3","student@test.invalid","01012345678",
                "팀장","=개발","STUDENT","ACTIVE","활성",TIME.toString(),TIME.toString());
            assertThat(row.getCell(5).getCellType()).isEqualTo(CellType.STRING);
            assertThat(row.getCell(10).getCellStyle().getQuotePrefixed()).isFalse();
            assertThat(row.getCell(12).getCellStyle().getQuotePrefixed()).isTrue();
            var international=book.getSheet("팀원명단").getRow(2).getCell(10);
            assertThat(international.getStringCellValue()).isEqualTo("+821011112222");
            assertThat(international.getCellStyle().getQuotePrefixed()).isTrue();
        }
    }

    @Test
    void splitsLongValuesWithoutBreakingSurrogatesAndSurvivesStreamingWindow() throws Exception {
        var random=new java.util.Random(360);
        String prefix=random.ints(32766,0xAC00,0xD7A3).collect(StringBuilder::new,StringBuilder::appendCodePoint,StringBuilder::append).toString();
        String longText=prefix+"😀"+prefix.substring(0,10000);
        var data=LongStream.rangeClosed(1,205).mapToObj(id -> team(id,id==1 ? longText : "규칙",id==1 ? longText : "금",List.of(member(id,false,"010")))).toList();
        try(var book=roundTrip(data)) {
            var summary=book.getSheet("팀현황");
            assertThat(summary.getLastRowNum()).isEqualTo(206);
            assertThat(summary.getRow(1).getCell(8).getStringCellValue().length()).isEqualTo(32766);
            for(int i=0;i<1;i++) {
                var first=summary.getRow(i*2+1); var next=summary.getRow(i*2+2);
                assertThat(next.getCell(0).getStringCellValue()).isEqualTo("7");
                assertThat(next.getCell(1).getStringCellValue()).isEqualTo(Long.toString(i+1));
                assertThat(next.getCell(2).getStringCellValue()).isEqualTo("2");
                for(int col : new int[]{8,9}) assertThat(first.getCell(col).getStringCellValue()+next.getCell(col).getStringCellValue()).isEqualTo(longText);
            }
            assertThat(book.getSheet("팀원명단").getLastRowNum()).isEqualTo(205);
            assertThat(book.getSheet("팀원명단").getRow(205).getCell(5).getStringCellValue()).isEqualTo("205");
        }
    }

    @Test
    void emptySectionHasTwoHeaderOnlySheets() throws Exception {
        try(var book=roundTrip(List.of())) {
            assertThat(book.getNumberOfSheets()).isEqualTo(2);
            assertThat(book.getSheetAt(0).getLastRowNum()).isZero();
            assertThat(book.getSheetAt(1).getLastRowNum()).isZero();
        }
    }

    private static Workbook roundTrip(List<TeamExportData> data) throws Exception {
        var out=new ByteArrayOutputStream();
        try(var book=new SXSSFWorkbook(100)) { TeamExportSheetWriter.write(book,data); book.write(out); }
        return new XSSFWorkbook(new ByteArrayInputStream(out.toByteArray()));
    }
    static TeamExportData team(long id,String rules,String schedule,List<TeamExportData.Member> members) {
        return new TeamExportData(7L,id,"팀"+id,Status.CONFIRMED,rules,schedule,TIME,TIME,members);
    }
    static TeamExportData.Member member(long id,boolean leader,String phone) {
        return new TeamExportData.Member(id,"%03d".formatted(id),"학생"+id,"컴공","3","student@test.invalid",phone,
            leader,"=개발","STUDENT","ACTIVE","활성",TIME,TIME);
    }
}
