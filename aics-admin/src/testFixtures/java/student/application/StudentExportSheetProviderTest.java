package student.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Clock;
import kgu.developers.domain.user.application.query.UserQueryService;
import kgu.developers.domain.user.domain.User;
import kgu.developers.domain.user.domain.UserGlobalRole;
import kgu.developers.domain.user.domain.UserRepository;
import kgu.developers.domain.enrollment.domain.EnrollmentRepository;
import kgu.developers.globalutils.jwt.TokenRevocationStore;
import java.time.LocalDateTime;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import kgu.developers.admin.export.application.ExportSheetProvider;
import kgu.developers.admin.export.application.SectionExportFacade;
import kgu.developers.admin.export.presentation.SectionExportAdminControllerImpl;
import kgu.developers.admin.student.application.StudentExportSheetProvider;
import kgu.developers.domain.course.domain.Course;
import kgu.developers.domain.course.domain.SemesterType;
import kgu.developers.domain.enrollment.application.query.StudentExportData;
import kgu.developers.domain.enrollment.application.query.StudentExportQueryService;
import kgu.developers.domain.enrollment.domain.Role;
import kgu.developers.domain.enrollment.domain.Status;
import kgu.developers.domain.section.application.query.SectionQueryService;
import kgu.developers.domain.section.domain.Section;
import kgu.developers.domain.section.domain.SectionDetail;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;

class StudentExportSheetProviderTest {
    private final StudentExportQueryService query = mock(StudentExportQueryService.class);
    private final SectionQueryService sections = mock(SectionQueryService.class);
    private final UserQueryService users = mock(UserQueryService.class);
    private final TokenRevocationStore revocations = mock(TokenRevocationStore.class);
    private final User admin = mock(User.class);
    private SectionExportFacade facade;

    @BeforeEach
    void setUp() {
        var roleResolver = new UserQueryService(mock(UserRepository.class), mock(EnrollmentRepository.class));
        given(users.getUserRole(admin)).willAnswer(call -> roleResolver.getUserRole(admin));
        given(users.getUserByStudentNumber("professor")).willReturn(admin);
        given(admin.getGlobalRole()).willReturn(UserGlobalRole.ADMIN);
        var section = Section.builder().id(7L).code("01").classTime("금").build();
        var course = Course.builder().year(2026).semester(SemesterType.FALL).build();
        given(sections.getSectionsByProfessorId("professor", null, 2026, SemesterType.FALL))
            .willReturn(List.of(new SectionDetail(section, course, null)));
        given(query.getBySectionId(7L)).willReturn(List.of(new StudentExportData(7L, 1L, "001", "학생", "x@y",
            "+8210", "컴공", "3", Role.STUDENT, Status.ACTIVE, LocalDateTime.now())));
        ExportSheetProvider other = new ExportSheetProvider() {
            @Override
            public String key() {
                return "other";
            }

            @Override
            public PreparedSheet prepareSheet(Long sectionId) {
                return workbook -> workbook.createSheet("기타");
            }
        };
        facade = new SectionExportFacade(sections, List.of(new StudentExportSheetProvider(query), other),
            Clock.systemUTC(), mock(PlatformTransactionManager.class), users, revocations);
    }

    @Test
    void preparedSheetWritesCapturedRowsWithoutAnotherQuery() throws Exception {
        var prepared = new StudentExportSheetProvider(query).prepareSheet(7L);
        org.mockito.Mockito.verify(query).getBySectionId(7L);
        org.mockito.Mockito.clearInvocations(query);

        try (var workbook = new XSSFWorkbook()) {
            prepared.writeTo(workbook);
            assertThat(workbook.getSheet("학생명단").getRow(1).getCell(3).getStringCellValue())
                    .isEqualTo("001");
        }
        verifyNoInteractions(query);
    }

    @Test
    void otherSelectionSkipsStudentQuery() throws Exception {
        facade.download(2026, SemesterType.FALL, null, List.of("other"), "professor", 1L)
            .writeTo(new ByteArrayOutputStream());

        verifyNoInteractions(query);
    }

    @ParameterizedTest
    @EnumSource(value = UserGlobalRole.class, names = {"ADMIN", "SUPER_ADMIN"})
    void studentsSelectionDownloadsRosterSheet(UserGlobalRole role) throws Exception {
        given(admin.getGlobalRole()).willReturn(role);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new SectionExportAdminControllerImpl(facade)).build();
        MvcResult pending = mvc.perform(get("/api/v1/admin/exports?year=2026&semester=FALL&include=students")
                .principal(new UsernamePasswordAuthenticationToken("professor", null)))
            .andExpect(request().asyncStarted())
            .andReturn();
        byte[] body = mvc.perform(asyncDispatch(pending)).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsByteArray();

        int workbooks = 0;
        try (var zip = new ZipInputStream(new ByteArrayInputStream(body))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (!entry.getName().endsWith(".xlsx")) continue;
                workbooks++;
                try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(zip.readAllBytes()))) {
                    assertThat(workbook.getSheet("학생명단").getRow(1).getCell(3).getStringCellValue()).isEqualTo("001");
                    assertThat(workbook.getSheet("학생명단").getRow(0).getCell(8).getStringCellValue()).isEqualTo("학년");
                    assertThat(workbook.getSheet("학생명단").getRow(1).getCell(8).getStringCellValue()).isEqualTo("3");
                    assertThat(workbook.getSheet("기타")).isNull();
                }
            }
        }
        assertThat(workbooks).isEqualTo(1);
    }
}
