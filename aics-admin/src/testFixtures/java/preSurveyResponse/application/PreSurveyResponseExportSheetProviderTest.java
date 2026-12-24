package preSurveyResponse.application;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;
import java.io.*;
import java.time.LocalDateTime;
import java.util.List;
import kgu.developers.admin.export.application.*;
import kgu.developers.admin.preSurveyResponse.application.*;
import kgu.developers.domain.course.domain.*;
import kgu.developers.domain.preSurveyResponse.application.query.*;
import kgu.developers.domain.preSurveyResponse.domain.*;
import kgu.developers.domain.section.application.query.SectionQueryService;
import kgu.developers.domain.section.domain.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.transaction.PlatformTransactionManager;
class PreSurveyResponseExportSheetProviderTest {
 @Test void addsLegacySurveyContentToSharedWorkbookAndSplitsLongOpinions() throws Exception {
  var query=mock(PreSurveyResponseQueryService.class);
  String opinion=new java.util.Random(362).ints(40000,0xAC00,0xD7A3).collect(StringBuilder::new,StringBuilder::appendCodePoint,StringBuilder::append).toString();
  var response=PreSurveyResponse.builder().id(1L).userId("001").preferredRoles(new ObjectMapper().readTree("[\"BACKEND\",\"AI\"]"))
    .topicOpinion(opinion).etcOpinion("=formula").preferredPeerUserId("002").preferredPeerStatus(PreferredPeerStatus.PENDING)
    .submittedAt(LocalDateTime.of(2026,1,1,12,0)).build();
  given(query.getSectionResponseRows(7L)).willReturn(List.of(
    new PreSurveyResponseRow("001","학생",response,"친구",true),new PreSurveyResponseRow("003","미응답",null)));
  var prepared = new PreSurveyResponseExportSheetProvider(query).prepareSheet(7L);
  verify(query).getSectionResponseRows(7L);
  clearInvocations(query);
  var workbook = new XSSFWorkbook();
  prepared.writeTo(workbook);
  verifyNoInteractions(query);
  var sheet=workbook.getSheet("사전조사 응답");
  assertThat(sheet.getRow(0).getCell(1).getStringCellValue()).isEqualTo("분할번호");
  assertThat(sheet.getRow(1).getCell(2).getStringCellValue()).isEqualTo("학생");
  assertThat(sheet.getRow(1).getCell(3).getStringCellValue()).contains("서로 지목");
  assertThat(sheet.getRow(1).getCell(4).getStringCellValue()).isEqualTo("BACKEND, AI");
  assertThat(sheet.getRow(3).getCell(2).getStringCellValue()).isEqualTo("미응답");
  assertThat(sheet.getRow(3).getCell(7).getStringCellValue()).isEqualTo("미제출");
  String joined=sheet.getRow(1).getCell(5).getStringCellValue()+sheet.getRow(2).getCell(5).getStringCellValue();
  assertThat(joined).isEqualTo(opinion);
  assertThat(sheet.getRow(1).getCell(6).getCellStyle().getQuotePrefixed()).isTrue();
  assertThat(sheet.getRow(1).getCell(0).getStringCellValue()).isEqualTo("001");
  workbook.close();
 }
}
