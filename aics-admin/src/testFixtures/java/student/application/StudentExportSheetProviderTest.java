package student.application;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;
import java.io.*;import java.time.*;import java.util.*;import java.util.zip.*;
import kgu.developers.admin.export.application.*;import kgu.developers.admin.student.application.*;
import kgu.developers.domain.course.domain.*;import kgu.developers.domain.enrollment.application.query.*;import kgu.developers.domain.enrollment.domain.*;
import kgu.developers.domain.section.application.query.SectionQueryService;import kgu.developers.domain.section.domain.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;import org.springframework.test.web.servlet.setup.MockMvcBuilders;import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;import org.springframework.test.web.servlet.result.MockMvcResultMatchers;import org.springframework.transaction.PlatformTransactionManager;
class StudentExportSheetProviderTest {
 @Test void facadeDownloadsStudentsSelectionAndSkipsQueryForOtherSelection() throws Exception {
  var query=mock(StudentExportQueryService.class);var sections=mock(SectionQueryService.class);
  var section=Section.builder().id(7L).code("01").classTime("금").build();var detail=new SectionDetail(section,Course.builder().year(2026).semester(SemesterType.FALL).build(),null);
  given(sections.getSectionsByProfessorId("professor",null,2026,SemesterType.FALL)).willReturn(List.of(detail));given(sections.isActiveSectionOwnedByProfessor(7L,"professor")).willReturn(true);
  given(query.getBySectionId(7L)).willReturn(List.of(new StudentExportData(7L,1L,"001","학생","x@y","+8210","컴공",Role.STUDENT,Status.ACTIVE,LocalDateTime.now())));
  var students=new StudentExportSheetProvider(query);var other=new ExportSheetProvider(){public String key(){return "other";}public void write(org.apache.poi.ss.usermodel.Workbook w,Long id){w.createSheet("기타");}};
  var facade=new SectionExportFacade(sections,List.of(students,other),Clock.systemUTC(),mock(PlatformTransactionManager.class));
  facade.download(2026,SemesterType.FALL,null,List.of("other"),"professor").writeTo(new ByteArrayOutputStream());verifyNoInteractions(query);
  var mvc=MockMvcBuilders.standaloneSetup(new kgu.developers.admin.export.presentation.SectionExportAdminControllerImpl(facade)).build();
  var pending=mvc.perform(MockMvcRequestBuilders.get("/api/v1/admin/exports?year=2026&semester=FALL&include=students").principal(new UsernamePasswordAuthenticationToken("professor",null))).andExpect(MockMvcResultMatchers.request().asyncStarted()).andReturn();
  var response=mvc.perform(MockMvcRequestBuilders.asyncDispatch(pending)).andExpect(MockMvcResultMatchers.status().isOk()).andReturn();
  try(var zip=new ZipInputStream(new ByteArrayInputStream(response.getResponse().getContentAsByteArray()))){ZipEntry e;while((e=zip.getNextEntry())!=null)if(e.getName().endsWith(".xlsx")){try(var book=new XSSFWorkbook(new ByteArrayInputStream(zip.readAllBytes()))){assertThat(book.getSheet("학생명단").getRow(1).getCell(3).getStringCellValue()).isEqualTo("001");}}}
  assertThat(students.key()).isEqualTo("students");
 }
}
