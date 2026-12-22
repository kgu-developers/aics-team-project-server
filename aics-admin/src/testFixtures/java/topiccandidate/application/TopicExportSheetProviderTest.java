package topiccandidate.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Clock;
import java.util.List;
import java.util.zip.ZipInputStream;
import kgu.developers.admin.export.application.ExportSheetProvider;
import kgu.developers.admin.export.application.SectionExportFacade;
import kgu.developers.admin.export.presentation.SectionExportAdminControllerImpl;
import kgu.developers.admin.topiccandidate.application.TopicExportSheetProvider;
import kgu.developers.domain.course.domain.SemesterType;
import kgu.developers.domain.user.application.query.UserQueryService;
import kgu.developers.domain.user.domain.User;
import kgu.developers.domain.user.domain.UserGlobalRole;
import kgu.developers.domain.user.domain.UserRepository;
import kgu.developers.domain.enrollment.domain.EnrollmentRepository;
import kgu.developers.globalutils.jwt.TokenRevocationStore;
import kgu.developers.domain.section.application.query.SectionQueryService;
import kgu.developers.domain.section.domain.Section;
import kgu.developers.domain.section.domain.SectionDetail;
import kgu.developers.domain.topicCandidate.application.query.TopicExportData;
import kgu.developers.domain.topicCandidate.application.query.TopicExportQueryService;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class TopicExportSheetProviderTest {
    private static final Long TOKEN_ISSUED_AT = 1234L;
    private final UserQueryService users=mock(UserQueryService.class);
    private final TokenRevocationStore revocations=mock(TokenRevocationStore.class);
    private final TopicExportQueryService query=mock(TopicExportQueryService.class);
    private final SectionQueryService sections=mock(SectionQueryService.class);
    private final PlatformTransactionManager transactions=mock(PlatformTransactionManager.class);
    private final TopicExportSheetProvider topic=new TopicExportSheetProvider(query);
    private final ExportSheetProvider other=new ExportSheetProvider() {
        public String key() { return "other"; }
        public PreparedSheet prepareSheet(Long sectionId) { return workbook -> workbook.createSheet("다른 항목"); }
    };
    private final SectionExportFacade facade=new SectionExportFacade(sections,List.of(topic,other),Clock.systemUTC(),transactions,users,revocations);

    @BeforeEach void setUp() {
        var roleResolver=new UserQueryService(mock(UserRepository.class),mock(EnrollmentRepository.class));
        given(users.getUserRole(org.mockito.ArgumentMatchers.any(User.class)))
            .willAnswer(call -> roleResolver.getUserRole(call.getArgument(0)));
        given(users.getUserByStudentNumber("professor")).willReturn(
            User.builder().studentNumber("professor").globalRole(UserGlobalRole.ADMIN).build());
        given(sections.getSectionsByProfessorId("professor",null,2026,SemesterType.FALL)).willReturn(List.of(
            new SectionDetail(Section.builder().id(7L).code("TEST").classTime("금").build(),null,null)));
        given(query.getBySectionId(7L)).willReturn(List.of(new TopicExportData(1L,"팀",null,List.of(),List.of(),List.of(),0)));
    }

    @ParameterizedTest
    @EnumSource(value=UserGlobalRole.class,names={"ADMIN","SUPER_ADMIN"})
    void selectedTopicAddsFourActualSheetsAndNoFiles(UserGlobalRole role) throws Exception {
        given(users.getUserByStudentNumber("professor")).willReturn(User.builder().globalRole(role).build());
        try(var zip=archive(List.of("topic"))) {
            assertThat(zip.getNextEntry().getName()).endsWith("분반07_학기결과.xlsx");
            try(Workbook workbook=new XSSFWorkbook(new ByteArrayInputStream(zip.readAllBytes()))) {
                assertThat(workbook.getNumberOfSheets()).isEqualTo(4);
                assertThat(workbook.getSheet("주제선정현황").getRow(1).getCell(0).getStringCellValue()).isEqualTo("1");
            }
            assertThat(zip.getNextEntry().getName()).endsWith("제출원본/");
            assertThat(zip.getNextEntry().getName()).endsWith("README.txt");
            assertThat(zip.getNextEntry()).isNull();
        }
    }

    @Test void preparesTopicDataBeforeWritingWithoutFurtherQueries() throws Exception {
        var prepared = topic.prepareSheet(7L);
        verify(query).getBySectionId(7L);
        clearInvocations(query);
        given(query.getBySectionId(7L)).willThrow(new AssertionError("writing must not query"));
        try (Workbook workbook = new XSSFWorkbook()) {
            prepared.writeTo(workbook);
            assertThat(workbook.getSheet("주제선정현황").getRow(1).getCell(0).getStringCellValue()).isEqualTo("1");
        }
        verifyNoInteractions(query);
    }

    @Test void httpDownloadStreamsTopicWorkbook() throws Exception {
        var mvc=MockMvcBuilders.standaloneSetup(new SectionExportAdminControllerImpl(facade)).build();
        var pending=mvc.perform(get("/api/v1/admin/exports?year=2026&semester=FALL&include=topic")
            .principal(principal()))
            .andExpect(request().asyncStarted()).andReturn();
        var response=mvc.perform(asyncDispatch(pending)).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(response.getContentType()).isEqualTo("application/zip");
        verify(revocations,times(2)).isRevoked("professor",TOKEN_ISSUED_AT);
        verify(users,times(2)).getUserByStudentNumber("professor");
        try(var zip=new ZipInputStream(new ByteArrayInputStream(response.getContentAsByteArray()))) {
            assertThat(zip.getNextEntry().getName()).endsWith("분반07_학기결과.xlsx");
            try(Workbook workbook=new XSSFWorkbook(new ByteArrayInputStream(zip.readAllBytes()))) {
                assertThat(workbook.getNumberOfSheets()).isEqualTo(4);
            }
        }
    }

    @Test void omittedIncludeCombinesTopicWithOtherProviders() throws Exception {
        try(var zip=archive(null)) {
            assertThat(zip.getNextEntry().getName()).endsWith("분반07_학기결과.xlsx");
            try(Workbook workbook=new XSSFWorkbook(new ByteArrayInputStream(zip.readAllBytes()))) {
                assertThat(workbook.getNumberOfSheets()).isEqualTo(5);
                assertThat(workbook.getSheet("다른 항목")).isNotNull();
                assertThat(workbook.getSheet("주제후보")).isNotNull();
            }
        }
    }

    @Test void selectingOnlyOtherProviderDoesNotQueryTopics() throws Exception {
        try(var zip=archive(List.of("other"))) { while(zip.getNextEntry()!=null) zip.readAllBytes(); }
        verifyNoInteractions(query);
    }

    @Test void reassignmentAfterInitialAuthorizationPreventsTopicQuery() {
        var download=facade.download(2026,SemesterType.FALL,null,List.of("topic"),"professor",TOKEN_ISSUED_AT);
        given(sections.getSectionsByProfessorId("professor",null,2026,SemesterType.FALL)).willReturn(List.of());
        assertThatThrownBy(() -> download.writeTo(new ByteArrayOutputStream())).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(query);
    }

    @Test void tokenRevocationAfterInitialAuthorizationPreventsTopicQuery() {
        var download=facade.download(2026,SemesterType.FALL,null,List.of("topic"),"professor",TOKEN_ISSUED_AT);
        given(revocations.isRevoked("professor",TOKEN_ISSUED_AT)).willReturn(true);
        assertThatThrownBy(() -> download.writeTo(new ByteArrayOutputStream())).isInstanceOf(AccessDeniedException.class);
        verify(revocations).isRevoked("professor",TOKEN_ISSUED_AT);
        verifyNoInteractions(query,users);
    }

    @Test void roleRevocationAfterInitialAuthorizationPreventsTopicQuery() {
        var download=facade.download(2026,SemesterType.FALL,null,List.of("topic"),"professor",TOKEN_ISSUED_AT);
        given(users.getUserByStudentNumber("professor")).willReturn(User.builder().globalRole(UserGlobalRole.USER).build());
        assertThatThrownBy(() -> download.writeTo(new ByteArrayOutputStream())).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(query);
    }

    @Test void queryFailureAbortsArchiveWithoutNormalZipDirectory() {
        given(query.getBySectionId(7L)).willThrow(new IllegalStateException("query failed"));
        var output=new ByteArrayOutputStream();
        assertThatThrownBy(() -> facade.download(2026,SemesterType.FALL,null,List.of("topic"),"professor",TOKEN_ISSUED_AT).writeTo(output))
            .isInstanceOf(IllegalStateException.class).hasMessage("query failed");
        assertThat(new String(output.toByteArray(),java.nio.charset.StandardCharsets.ISO_8859_1)).doesNotContain("PK\u0005\u0006");
    }

    private UsernamePasswordAuthenticationToken principal() {
        var authentication=new UsernamePasswordAuthenticationToken("professor","unused",List.of());
        authentication.setDetails(TOKEN_ISSUED_AT);
        return authentication;
    }

    private ZipInputStream archive(List<String> include) throws Exception {
        var output=new ByteArrayOutputStream();
        facade.download(2026,SemesterType.FALL,null,include,"professor",TOKEN_ISSUED_AT).writeTo(output);
        return new ZipInputStream(new ByteArrayInputStream(output.toByteArray()));
    }
}
