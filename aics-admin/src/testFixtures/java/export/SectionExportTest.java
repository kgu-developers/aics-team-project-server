package export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
import java.time.Clock;
import kgu.developers.domain.user.application.query.UserQueryService;
import kgu.developers.domain.user.domain.User;
import kgu.developers.domain.user.domain.UserGlobalRole;
import kgu.developers.globalutils.jwt.TokenRevocationStore;
import kgu.developers.domain.course.domain.SemesterType;
import kgu.developers.domain.course.domain.Course;
import kgu.developers.domain.section.domain.Section;
import kgu.developers.domain.section.domain.SectionDetail;
import java.util.zip.ZipInputStream;

import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.mockito.ArgumentCaptor;

import kgu.developers.admin.export.application.ExportSheetProvider;
import kgu.developers.admin.export.application.SectionExportFacade;
import kgu.developers.admin.export.presentation.SectionExportAdminControllerImpl;
import kgu.developers.common.exception.CustomException;
import kgu.developers.common.exception.GlobalExceptionHandler;
import kgu.developers.domain.section.application.query.SectionQueryService;

class SectionExportTest {

    private static final String URL = "/api/v1/admin/exports?year=2026&semester=FALL";
    private final SectionQueryService sections = mock(SectionQueryService.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final TestProvider meeting = new TestProvider("meeting");
    private final TestProvider students = new TestProvider("students");
    private final UserQueryService users = mock(UserQueryService.class);
    private final TokenRevocationStore revocations = mock(TokenRevocationStore.class);
    private final User admin = mock(User.class);
    private SectionExportFacade facade;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        given(users.getUserByStudentNumber("professor")).willReturn(admin);
        given(admin.getGlobalRole()).willReturn(UserGlobalRole.ADMIN);
        List<SectionDetail> owned = List.of(section(1L));
        given(sections.getSectionsByProfessorId("professor", null, 2026, SemesterType.FALL)).willReturn(owned);
        given(sections.isActiveSectionOwnedByProfessor(anyLong(), eq("professor"))).willReturn(true);
        facade = new SectionExportFacade(sections, List.of(students, meeting), Clock.systemUTC(), transactions, users, revocations);
        mvc = MockMvcBuilders.standaloneSetup(new SectionExportAdminControllerImpl(facade))
                .setControllerAdvice(new GlobalExceptionHandler(event -> { }))
                .build();
    }

    @Test
    void omittedOrEmptyIncludeExportsAll() throws Exception {
        assertArchive(download(), "meeting", "students");
        assertArchive(download(""), "meeting", "students");
        assertClosed(meeting);
        assertClosed(students);
    }

    @Test
    void selectedIncludeExportsOnlySelectedProvider() throws Exception {
        assertArchive(download("students"), "students");
        assertThat(meeting.workbook).isNull();
    }

    @Test
    void supportsCommaSeparatedAndRepeatedIncludesWithoutDuplicateSheets() throws Exception {
        assertArchive(download("students,meeting"), "meeting", "students");
        assertArchive(download("students", "meeting", "meeting"), "meeting", "students");
    }

    @Test
    void rejectsUnknownIncludeBeforeStreaming() throws Exception {
        mvc.perform(get(URL).param("include", "meeting,unknown").principal(principal()))
                .andExpect(status().isBadRequest()).andExpect(request().asyncNotStarted());
        assertThat(meeting.workbook).isNull();
    }

    @Test
    void rejectsOtherProfessorsBeforeCallingProviders() throws Exception {
        given(sections.getSectionsByProfessorId("professor", null, 2026, SemesterType.FALL)).willReturn(List.of());
        mvc.perform(get(URL).param("sectionIds", "1").principal(principal()))
                .andExpect(status().isForbidden()).andExpect(request().asyncNotStarted());
        assertThat(meeting.workbook).isNull();
    }

    @Test
    void checksAuthorityAndReadsEachProviderInANewReadOnlySnapshot() throws Exception {
        var output = new ByteArrayOutputStream();
        facade.download(2026, SemesterType.FALL, null, List.of("meeting"), "professor", 1L).writeTo(output);

        var definitions = ArgumentCaptor.forClass(TransactionDefinition.class);
        verify(transactions, times(2)).getTransaction(definitions.capture());
        assertThat(definitions.getAllValues()).allSatisfy(definition -> {
            assertThat(definition.isReadOnly()).isTrue();
            assertThat(definition.getIsolationLevel()).isEqualTo(TransactionDefinition.ISOLATION_REPEATABLE_READ);
            assertThat(definition.getPropagationBehavior()).isEqualTo(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        });
    }

    @Test
    void revokedTokenAfterRequestPreventsProviderReads() {
        var download = facade.download(2026, SemesterType.FALL, null, null, "professor", 1L);
        given(revocations.isRevoked("professor", 1L)).willReturn(true);

        assertThatThrownBy(() -> download.writeTo(new ByteArrayOutputStream()))
            .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        assertThat(meeting.workbook).isNull();
        assertThat(students.workbook).isNull();
        org.mockito.Mockito.verifyNoInteractions(users);
    }

    @Test
    void revokedTokenBetweenProvidersPreventsLaterSheetReads() {
        given(revocations.isRevoked("professor", 1L)).willReturn(false, true);

        assertThatThrownBy(() -> facade.download(2026, SemesterType.FALL, null, null, "professor", 1L)
            .writeTo(new ByteArrayOutputStream()))
            .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        assertThat(meeting.workbook).isNotNull();
        assertThat(students.workbook).isNull();
        assertClosed(meeting);
    }

    @Test
    void removedAdminRoleBetweenProvidersPreventsLaterSheetReads() {
        given(admin.getGlobalRole()).willReturn(UserGlobalRole.ADMIN, UserGlobalRole.USER);

        assertThatThrownBy(() -> facade.download(2026, SemesterType.FALL, null, null, "professor", 1L)
            .writeTo(new ByteArrayOutputStream()))
            .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        assertThat(meeting.workbook).isNotNull();
        assertThat(students.workbook).isNull();
        assertClosed(meeting);
    }

    @Test
    void revocationStoreFailurePreventsProviderReads() {
        given(revocations.isRevoked("professor", 1L))
            .willThrow(new org.springframework.dao.DataAccessResourceFailureException("Redis unavailable"));

        assertThatThrownBy(() -> facade.download(2026, SemesterType.FALL, null, null, "professor", 1L)
            .writeTo(new ByteArrayOutputStream()))
            .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(meeting.workbook).isNull();
        assertThat(students.workbook).isNull();
    }

    @Test
    void reassignmentAfterRequestDeniesProviderBeforeReadingData() {
        var download = facade.download(2026, SemesterType.FALL, null, List.of("meeting"), "professor", 1L);
        given(sections.isActiveSectionOwnedByProfessor(1L, "professor")).willReturn(false);
        var output = new ByteArrayOutputStream();

        assertThatThrownBy(() -> download.writeTo(output)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        assertThat(meeting.workbook).isNull();
        assertThat(new String(output.toByteArray(), java.nio.charset.StandardCharsets.ISO_8859_1))
            .doesNotContain("PK\u0005\u0006");
    }

    @Test
    void reassignmentBetweenProvidersPreventsLaterSheetReads() {
        given(sections.isActiveSectionOwnedByProfessor(1L, "professor")).willReturn(true, false);
        var output = new ByteArrayOutputStream();

        assertThatThrownBy(() -> facade.download(2026, SemesterType.FALL, null, null, "professor", 1L).writeTo(output))
            .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        assertThat(meeting.workbook).isNotNull();
        assertThat(students.workbook).isNull();
        assertClosed(meeting);
    }

    @Test
    void reassignmentBeforeFilePhasePreventsFileReads() {
        boolean[] called = {false};
        TestProvider files = new TestProvider("files") {
            @Override
            public void writeFiles(java.util.zip.ZipOutputStream zip, String folder, Long sectionId) {
                called[0] = true;
            }
        };
        var exporter = new SectionExportFacade(sections, List.of(files), Clock.systemUTC(), transactions, users, revocations);
        var download = exporter.download(2026, SemesterType.FALL, null, null, "professor", 1L);
        given(sections.isActiveSectionOwnedByProfessor(1L, "professor")).willReturn(true, false);
        var output = new ByteArrayOutputStream();

        assertThatThrownBy(() -> download.writeTo(output)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        assertThat(files.workbook).isNotNull();
        assertThat(called[0]).isFalse();
        assertThat(new String(output.toByteArray(), java.nio.charset.StandardCharsets.ISO_8859_1))
            .doesNotContain("PK\u0005\u0006");
    }

    @Test
    void rejectsEmptyRegistryAndDuplicateOrBlankKeys() {
        assertThatThrownBy(() -> new SectionExportFacade(sections, List.of(), Clock.systemUTC(), transactions, users, revocations)
                .download(2026, SemesterType.FALL, null, null, "professor", 1L)).isInstanceOf(CustomException.class);
        assertThatThrownBy(() -> new SectionExportFacade(sections, List.of(meeting, meeting), Clock.systemUTC(), transactions, users, revocations))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SectionExportFacade(sections, List.of(new TestProvider(" ")), Clock.systemUTC(), transactions, users, revocations))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void closesWorkbookWhenProviderFails() {
        ExportSheetProvider failure = new ExportSheetProvider() {
            public String key() { return "failure"; }
            public void write(Workbook workbook, Long sectionId) {
                meeting.write(workbook, sectionId);
                throw new IllegalStateException("provider failure");
            }
        };
        SectionExportFacade failing = new SectionExportFacade(sections, List.of(failure), Clock.systemUTC(), transactions, users, revocations);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> failing.download(2026, SemesterType.FALL, null, null, "professor", 1L).writeTo(output))
                .isInstanceOf(IllegalStateException.class);
        assertClosed(meeting);
        // 목차(End of Central Directory, PK\5\6)가 없어야 일부만 담긴 ZIP이 정상 파일로 열리지 않는다.
        assertThat(new String(output.toByteArray(), java.nio.charset.StandardCharsets.ISO_8859_1))
                .contains("README.txt").doesNotContain("PK\u0005\u0006");
    }

    @Test
    void closesWorkbookWhenClientOutputFails() {
        OutputStream disconnected = new OutputStream() {
            public void write(int value) throws IOException {
                if (meeting.workbook != null) throw new IOException("disconnected");
            }
        };
        assertThatThrownBy(() -> facade.download(2026, SemesterType.FALL, null, List.of("meeting"), "professor", 1L).writeTo(disconnected))
                .isInstanceOf(IOException.class);
        assertClosed(meeting);
    }

    @Test
    void selectsSectionsAndDefaultsToAllOwnedSections() throws Exception {
        List<SectionDetail> owned = List.of(section(1L), section(2L));
        given(sections.getSectionsByProfessorId("professor", null, 2026, SemesterType.FALL)).willReturn(owned);
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        facade.download(2026, SemesterType.FALL, null, null, "professor", 1L).writeTo(all);
        assertThat(entryNames(all.toByteArray())).hasSize(5).anyMatch(name -> name.contains("분반02/분반02_학기결과.xlsx"));
        ByteArrayOutputStream one = new ByteArrayOutputStream();
        facade.download(2026, SemesterType.FALL, List.of(2L, 2L), null, "professor", 1L).writeTo(one);
        assertThat(entryNames(one.toByteArray())).hasSize(3).noneMatch(name -> name.contains("분반01/"));
        mvc.perform(get(URL).param("sectionIds", "1,2").principal(principal()))
                .andExpect(request().asyncStarted()).andReturn().getAsyncResult();
        mvc.perform(get(URL).param("sectionIds", "999").principal(principal()))
                .andExpect(status().isForbidden()).andExpect(request().asyncNotStarted());
        mvc.perform(get("/api/v1/admin/exports?year=2025&semester=FALL&sectionIds=1")
                .principal(principal())).andExpect(status().isForbidden());
    }

    @Test
    void writesFilesOnlyForSelectedProvidersAfterExcelEntry() throws Exception {
        int[] calls = {0};
        TestProvider files = new TestProvider("files") {
            @Override
            public void writeFiles(java.util.zip.ZipOutputStream zip, String folder, Long sectionId)
                    throws IOException {
                calls[0]++;
                assertThat(sectionId).isEqualTo(1L);
                assertThat(folder).isEqualTo("2026-2_학기종료_데이터/분반01/");
                zip.putNextEntry(new java.util.zip.ZipEntry(folder + "제출원본/팀명/제안서/원본.txt"));
                zip.write("original".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        };
        SectionExportFacade exporter = new SectionExportFacade(sections, List.of(students, files), Clock.systemUTC(), transactions, users, revocations);
        ByteArrayOutputStream excluded = new ByteArrayOutputStream();
        exporter.download(2026, SemesterType.FALL, null, List.of("students"), "professor", 1L).writeTo(excluded);
        assertThat(calls[0]).isZero();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        exporter.download(2026, SemesterType.FALL, null, null, "professor", 1L).writeTo(output);
        assertThat(calls[0]).isEqualTo(1);
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(output.toByteArray()))) {
            zip.getNextEntry();
            assertThat(zip.getNextEntry().getName()).endsWith("학기결과.xlsx");
            try (Workbook workbook = new XSSFWorkbook(new ByteArrayInputStream(zip.readAllBytes()))) {
                assertThat(workbook.getNumberOfSheets()).isEqualTo(2);
            }
            zip.getNextEntry();
            assertThat(zip.getNextEntry().getName()).endsWith("제출원본/팀명/제안서/원본.txt");
            assertThat(new String(zip.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)).isEqualTo("original");
            assertThat(zip.getNextEntry()).isNull();
        }
    }

    @Test
    void abortsArchiveWhenFileProviderFails() {
        TestProvider failure = new TestProvider("failure") {
            @Override
            public void writeFiles(java.util.zip.ZipOutputStream zip, String folder, Long sectionId)
                    throws IOException {
                throw new IOException("file download failed");
            }
        };
        SectionExportFacade exporter = new SectionExportFacade(sections, List.of(failure), Clock.systemUTC(), transactions, users, revocations);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> exporter.download(2026, SemesterType.FALL, null, null, "professor", 1L).writeTo(output))
                .isInstanceOf(IOException.class).hasMessage("file download failed");
        assertClosed(failure);
        assertThat(new String(output.toByteArray(), java.nio.charset.StandardCharsets.ISO_8859_1))
                .doesNotContain("PK\u0005\u0006");
    }

    private List<String> entryNames(byte[] bytes) throws IOException {
        List<String> names = new java.util.ArrayList<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            java.util.zip.ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) names.add(entry.getName());
        }
        return names;
    }

    private SectionDetail section(Long id) {
        Section section = mock(Section.class);
        given(section.getId()).willReturn(id);
        given(section.getName()).willReturn("분반" + id);
        return new SectionDetail(section, Course.builder().year(2026).semester(SemesterType.FALL).build(), null);
    }

    private byte[] download(String... include) throws Exception {
        var request = get(URL).principal(principal());
        if (include.length > 0) {
            request.param("include", include);
        }
        MvcResult pending = mvc.perform(request).andExpect(request().asyncStarted()).andReturn();
        return mvc.perform(asyncDispatch(pending))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/zip"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().exists("Content-Disposition"))
                .andReturn().getResponse().getContentAsByteArray();
    }

    private UsernamePasswordAuthenticationToken principal() {
        return new UsernamePasswordAuthenticationToken("professor", null);
    }

    private void assertArchive(byte[] bytes, String... names) throws Exception {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            assertThat(zip.getNextEntry().getName()).isEqualTo("2026-2_학기종료_데이터/README.txt");
            assertThat(new String(zip.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8))
                    .contains("Provider가 제공하지 않는 제출 원본과 PDF", "분반01");
            assertThat(zip.getNextEntry().getName()).isEqualTo("2026-2_학기종료_데이터/분반01/분반01_학기결과.xlsx");
            byte[] excel = zip.readAllBytes();
            assertThat(zip.getNextEntry().getName()).isEqualTo("2026-2_학기종료_데이터/분반01/제출원본/");
            assertThat(zip.getNextEntry()).isNull();
            try (Workbook workbook = new XSSFWorkbook(new ByteArrayInputStream(excel))) {
                assertThat(workbook.getNumberOfSheets()).isEqualTo(names.length);
                for (int i = 0; i < names.length; i++) {
                    Sheet sheet = workbook.getSheetAt(i);
                    assertThat(sheet.getSheetName()).isEqualTo(names[i]);
                    assertThat(sheet.getPhysicalNumberOfRows()).isEqualTo(205);
                    assertThat(sheet.getRow(0).getCell(0).getNumericCellValue()).isEqualTo(1);
                    assertThat(sheet.getRow(204).getCell(0).getNumericCellValue()).isEqualTo(1);
                }
            }
        }
    }

    private void assertClosed(TestProvider provider) {
        assertThat(((SXSSFWorkbook) provider.workbook).getXSSFWorkbook().getPackage()).isNull();
    }

    private static class TestProvider implements ExportSheetProvider {
        private final String key;
        private Workbook workbook;

        TestProvider(String key) { this.key = key; }
        public String key() { return key; }
        public void write(Workbook workbook, Long sectionId) {
            this.workbook = workbook;
            Sheet sheet = workbook.createSheet(key);
            for (int i = 0; i < 205; i++) {
                sheet.createRow(i).createCell(0).setCellValue(sectionId);
            }
        }
    }
}
