package team.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.io.*;
import java.time.*;
import java.util.List;
import java.util.zip.ZipInputStream;
import kgu.developers.admin.export.application.*;
import kgu.developers.admin.export.presentation.SectionExportAdminControllerImpl;
import kgu.developers.admin.team.application.TeamExportSheetProvider;
import kgu.developers.domain.course.domain.*;
import kgu.developers.domain.section.application.query.SectionQueryService;
import kgu.developers.domain.section.domain.*;
import kgu.developers.domain.team.application.query.TeamExportQueryService;
import kgu.developers.domain.user.application.query.UserQueryService;
import kgu.developers.domain.user.domain.User;
import kgu.developers.domain.user.domain.UserGlobalRole;
import kgu.developers.domain.user.domain.UserRepository;
import kgu.developers.domain.enrollment.domain.EnrollmentRepository;
import kgu.developers.globalutils.jwt.TokenRevocationStore;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;

class TeamExportSheetProviderTest {
    private static final long TOKEN_ISSUED_AT = 1000L;
    private final TeamExportQueryService query=mock(TeamExportQueryService.class);
    private final SectionQueryService sections=mock(SectionQueryService.class);
    private final TeamExportSheetProvider provider=new TeamExportSheetProvider(query);

    @ParameterizedTest
    @CsvSource({"ADMIN,unset","ADMIN,future","ADMIN,expired","SUPER_ADMIN,unset"})
    void asyncHttpExportsContactsRegardlessOfVisibilityPeriod(UserGlobalRole role,String period) throws Exception {
        var section=Section.builder().id(7L).code("01").build();
        if(period.equals("future")) section=Section.builder().id(7L).code("01").contactVisibleFrom(LocalDateTime.now().plusDays(1)).build();
        if(period.equals("expired")) section=Section.builder().id(7L).code("01").contactVisibleFrom(LocalDateTime.now().minusDays(2)).contactVisibleUntil(LocalDateTime.now().minusDays(1)).build();
        var detail=new SectionDetail(section,Course.builder().id(1L).name("프로젝트").year(2026).semester(SemesterType.FALL).build(),null);
        given(sections.getSectionsByProfessorId("professor",null,2026,SemesterType.FALL)).willReturn(List.of(detail));
        given(query.getBySectionId(7L)).willReturn(List.of(TeamExportSheetWriterTest.team(1,"규칙","금",
            List.of(TeamExportSheetWriterTest.member(1,true,"01012345678")))));
        var facade=facade(List.of(provider),role);
        var mvc=MockMvcBuilders.standaloneSetup(new SectionExportAdminControllerImpl(facade)).build();
        for(String include : new String[]{"team",""}) {
            var pending=mvc.perform(get("/api/v1/admin/exports").param("year","2026").param("semester","FALL")
                .param("include",include).principal(principal()))
                .andExpect(request().asyncStarted()).andReturn();
            pending.getAsyncResult(10000);
            byte[] bytes=mvc.perform(asyncDispatch(pending)).andExpect(status().isOk())
                .andExpect(content().contentType("application/zip")).andReturn().getResponse().getContentAsByteArray();
            boolean found=false;
            try(var zip=new ZipInputStream(new ByteArrayInputStream(bytes))) {
                java.util.zip.ZipEntry entry;
                while((entry=zip.getNextEntry())!=null) if(entry.getName().endsWith(".xlsx")) {
                    try(var workbook=new XSSFWorkbook(new ByteArrayInputStream(zip.readAllBytes()))) {
                        assertThat(workbook.getNumberOfSheets()).isEqualTo(2);
                        var row=workbook.getSheet("팀원명단").getRow(1);
                        assertThat(row.getCell(9).getStringCellValue()).isEqualTo("student@test.invalid");
                        assertThat(row.getCell(10).getStringCellValue()).isEqualTo("01012345678");
                    }
                    found=true;
                }
            }
            assertThat(found).isTrue();
        }
        assertThat(provider.key()).isEqualTo("team");
    }

    @Test
    void preparationReadsTeamAndMembersOnceBeforeWriting() throws Exception {
        given(query.getBySectionId(7L)).willReturn(List.of(TeamExportSheetWriterTest.team(1,"규칙","금",
            List.of(TeamExportSheetWriterTest.member(1,true,"01012345678")))));
        var sheet=provider.prepareSheet(7L);
        verify(query).getBySectionId(7L);
        try(var workbook=new XSSFWorkbook()) {
            sheet.writeTo(workbook);
            assertThat(workbook.getNumberOfSheets()).isEqualTo(2);
            assertThat(workbook.getSheet("팀원명단").getRow(1).getCell(10).getStringCellValue())
                .isEqualTo("01012345678");
        }
        verifyNoMoreInteractions(query);
    }

    @Test
    void otherSelectionDoesNotReadTeamData() throws Exception {
        owned();
        ExportSheetProvider other=new ExportSheetProvider() {
            public String key() { return "other"; }
            public PreparedSheet prepareSheet(Long id) { return book -> book.createSheet("다른항목"); }
        };
        facade(List.of(provider,other),UserGlobalRole.ADMIN).download(2026,SemesterType.FALL,null,List.of("other"),"professor",TOKEN_ISSUED_AT)
            .writeTo(new ByteArrayOutputStream());
        verifyNoInteractions(query);
    }

    @Test
    void reassignmentBeforeProviderPreventsContactQueryAndZipCompletion() throws Exception {
        owned();
        var stream=facade(List.of(provider),UserGlobalRole.ADMIN).download(2026,SemesterType.FALL,null,List.of("team"),"professor",TOKEN_ISSUED_AT);
        given(sections.getSectionsByProfessorId("professor",null,2026,SemesterType.FALL)).willReturn(List.of());
        var bytes=new ByteArrayOutputStream();
        assertThatThrownBy(() -> stream.writeTo(bytes)).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(query);
        assertThat(java.util.HexFormat.of().formatHex(bytes.toByteArray())).doesNotContain("504b0506");
    }

    private UsernamePasswordAuthenticationToken principal() {
        var authentication=new UsernamePasswordAuthenticationToken("professor",null,List.of());
        authentication.setDetails(TOKEN_ISSUED_AT);
        return authentication;
    }

    private void owned() {
        given(sections.getSectionsByProfessorId("professor",null,2026,SemesterType.FALL)).willReturn(List.of(
            new SectionDetail(Section.builder().id(7L).code("01").build(),Course.builder().name("과목").build(),null)));
    }
    private SectionExportFacade facade(List<ExportSheetProvider> providers,UserGlobalRole role) {
        var users=mock(UserQueryService.class);
        var roleResolver=new UserQueryService(mock(UserRepository.class),mock(EnrollmentRepository.class));
        given(users.getUserRole(any(User.class))).willAnswer(call -> roleResolver.getUserRole(call.getArgument(0)));
        given(users.getUserByStudentNumber("professor")).willReturn(
            User.builder().studentNumber("professor").globalRole(role).build());
        return new SectionExportFacade(sections,providers,Clock.systemUTC(),mock(PlatformTransactionManager.class),
            users,mock(TokenRevocationStore.class));
    }
}
