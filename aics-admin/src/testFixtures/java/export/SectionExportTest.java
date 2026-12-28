package export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.time.Clock;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import kgu.developers.admin.export.application.ExportSheetProvider;
import kgu.developers.admin.export.application.SectionExportFacade;
import kgu.developers.admin.export.presentation.SectionExportAdminControllerImpl;
import kgu.developers.common.exception.CustomException;
import kgu.developers.common.exception.GlobalExceptionHandler;
import kgu.developers.domain.section.application.query.SectionQueryService;
import kgu.developers.domain.user.application.query.UserQueryService;
import kgu.developers.domain.user.domain.User;
import kgu.developers.domain.user.domain.UserGlobalRole;
import kgu.developers.domain.user.domain.UserRepository;
import kgu.developers.domain.enrollment.domain.EnrollmentRepository;
import kgu.developers.globalutils.jwt.TokenRevocationStore;

class SectionExportTest {

    private static final String URL = "/api/v1/admin/exports?year=2026&semester=FALL";
    private static final Long TOKEN_ISSUED_AT = 1234L;
    private final UserQueryService users = mock(UserQueryService.class);
    private final TokenRevocationStore revocations = mock(TokenRevocationStore.class);
    private final SectionQueryService sections = mock(SectionQueryService.class);
    private final TestProvider meeting = new TestProvider("meeting");
    private final TestProvider students = new TestProvider("students");
    private final List<TransactionDefinition> transactionDefinitions = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final AbstractPlatformTransactionManager transactions = new AbstractPlatformTransactionManager() {
        protected Object doGetTransaction() { return new Object(); }
        protected void doBegin(Object transaction, TransactionDefinition definition) { transactionDefinitions.add(definition); }
        protected void doCommit(DefaultTransactionStatus status) { }
        protected void doRollback(DefaultTransactionStatus status) { }
    };
    private SectionExportFacade facade;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        var roleResolver = new UserQueryService(mock(UserRepository.class), mock(EnrollmentRepository.class));
        given(users.getUserRole(org.mockito.ArgumentMatchers.any(User.class)))
                .willAnswer(call -> roleResolver.getUserRole(call.getArgument(0)));
        given(users.getUserByStudentNumber("professor")).willReturn(
                User.builder().studentNumber("professor").globalRole(UserGlobalRole.ADMIN).build());
        List<SectionDetail> owned = List.of(section(1L));
        given(sections.getSectionsByProfessorId("professor", null, 2026, SemesterType.FALL)).willReturn(owned);
        facade = new SectionExportFacade(sections, List.of(students, meeting), Clock.systemUTC(), transactions, users, revocations);
        mvc = MockMvcBuilders.standaloneSetup(new SectionExportAdminControllerImpl(facade))
                .setControllerAdvice(new GlobalExceptionHandler(event -> { }))
                .build();
    }

    @Test
    void limitsQueriesAndReleasesPermitsAfterFailureAndInterruption() throws Exception {
        CountDownLatch querying = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        ExportSheetProvider blocking = new TestProvider("blocking") {
            @Override
            public PreparedSheet prepareSheet(Long sectionId) {
                assertReadTransaction();
                querying.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("timeout");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
                throw new IllegalStateException("provider failure");
            }
        };
        SectionExportFacade exporter = new SectionExportFacade(sections, List.of(blocking), Clock.systemUTC(), transactions, users, revocations);
        var body = exporter.download(2026, SemesterType.FALL, null, null, "professor", TOKEN_ISSUED_AT);
        var executor = Executors.newFixedThreadPool(3);
        try {
            var first = executor.submit(() -> {
                assertThatThrownBy(() -> body.writeTo(new ByteArrayOutputStream()))
                        .isInstanceOf(IllegalStateException.class).hasMessage("provider failure");
            });
            var second = executor.submit(() -> {
                assertThatThrownBy(() -> body.writeTo(new ByteArrayOutputStream()))
                        .isInstanceOf(IllegalStateException.class).hasMessage("provider failure");
            });
            try {
                assertThat(querying.await(5, TimeUnit.SECONDS)).isTrue();
                CountDownLatch waiting = new CountDownLatch(1);
                CountDownLatch interrupted = new CountDownLatch(1);
                var cancelled = executor.submit(() -> {
                    waiting.countDown();
                    try {
                        exporter.download(2026, SemesterType.FALL, null, null, "professor", TOKEN_ISSUED_AT);
                        throw new AssertionError("조회 제한을 초과함");
                    } catch (java.util.concurrent.CancellationException e) {
                        if (Thread.currentThread().isInterrupted()) interrupted.countDown();
                    }
                });
                assertThat(waiting.await(5, TimeUnit.SECONDS)).isTrue();
                cancelled.cancel(true);
                assertThat(interrupted.await(5, TimeUnit.SECONDS)).isTrue();
                CountDownLatch started = new CountDownLatch(1);
                var next = executor.submit(() -> {
                    started.countDown();
                    return exporter.download(2026, SemesterType.FALL, null, null, "professor", TOKEN_ISSUED_AT);
                });
                assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(() -> next.get(100, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
                release.countDown();
                first.get(5, TimeUnit.SECONDS);
                second.get(5, TimeUnit.SECONDS);
                assertThat(next.get(5, TimeUnit.SECONDS)).isNotNull();
            } finally {
                release.countDown();
            }
        } finally {
            release.countDown();
            executor.shutdownNow();
            assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void sheetWritingDoesNotHoldTransactionsOrQueryPermits() throws Exception {
        CountDownLatch writing = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        TestProvider slow = new TestProvider("slow") {
            public PreparedSheet prepareSheet(Long sectionId) {
                assertReadTransaction();
                return workbook -> {
                    assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                    writing.countDown();
                    try {
                        if (!release.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("timeout");
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(e);
                    }
                    workbook.createSheet("slow");
                };
            }
        };
        var exporter = new SectionExportFacade(sections, List.of(slow), Clock.systemUTC(), transactions, users, revocations);
        var body = exporter.download(2026, SemesterType.FALL, null, null, "professor", TOKEN_ISSUED_AT);
        var executor = Executors.newFixedThreadPool(3);
        try {
            var first = executor.submit(() -> { body.writeTo(new ByteArrayOutputStream()); return null; });
            var second = executor.submit(() -> { body.writeTo(new ByteArrayOutputStream()); return null; });
            assertThat(writing.await(5, TimeUnit.SECONDS)).isTrue();
            var next = executor.submit(() -> exporter.download(2026, SemesterType.FALL, null, null, "professor", TOKEN_ISSUED_AT));
            assertThat(next.get(5, TimeUnit.SECONDS)).isNotNull();
            release.countDown();
            first.get(5, TimeUnit.SECONDS);
            second.get(5, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            executor.shutdownNow();
            assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void sheetWritingDoesNotBlockOtherExportQueriesAndReleasesLimitOnFailure() throws Exception {
        TestProvider writing = new TestProvider("writing") {
            @Override
            public void write(Workbook workbook, Long sectionId) {
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                var executor = Executors.newSingleThreadExecutor();
                try {
                    var next = executor.submit(() -> facade.download(2026, SemesterType.FALL, null, null, "professor", TOKEN_ISSUED_AT));
                    try {
                        assertThat(next.get(5, TimeUnit.SECONDS)).isNotNull();
                    } catch (Exception e) {
                        next.cancel(true);
                        throw new AssertionError(e);
                    }
                } finally {
                    executor.shutdownNow();
                }
                super.write(workbook, sectionId);
                throw new IllegalStateException("sheet writing failure");
            }
        };
        facade = new SectionExportFacade(sections, List.of(writing), Clock.systemUTC(), transactions, users, revocations);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> facade.download(2026, SemesterType.FALL, null, null, "professor", TOKEN_ISSUED_AT).writeTo(output))
                .isInstanceOf(IllegalStateException.class).hasMessage("sheet writing failure");
        assertClosed(writing);
        assertIncomplete(output);
        assertThat(facade.download(2026, SemesterType.FALL, null, null, "professor", TOKEN_ISSUED_AT)).isNotNull();
    }

    @Test
    void fileTransferDoesNotBlockOtherExportQueries() throws Exception {
        TestProvider files = new TestProvider("files") {
            @Override
            public PreparedFiles prepareFiles(Long sectionId) {
                return (zip, folder) -> {
                    var executor = Executors.newSingleThreadExecutor();
                    try {
                        var next = executor.submit(() -> facade.download(2026, SemesterType.FALL, null, null, "professor", TOKEN_ISSUED_AT));
                        try {
                            assertThat(next.get(5, TimeUnit.SECONDS)).isNotNull();
                        } catch (Exception e) {
                            next.cancel(true);
                            throw new IOException(e);
                        }
                    } finally {
                        executor.shutdownNow();
                    }
                };
            }
        };
        facade = new SectionExportFacade(sections, List.of(files), Clock.systemUTC(), transactions, users, revocations);
        facade.download(2026, SemesterType.FALL, null, null, "professor", TOKEN_ISSUED_AT).writeTo(new ByteArrayOutputStream());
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
        assertThat(meeting.sheetPreparations).isZero();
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
        assertThat(meeting.sheetPreparations).isZero();
    }

    @Test
    void rejectsOtherProfessorsBeforeCallingProviders() throws Exception {
        given(sections.getSectionsByProfessorId("professor", null, 2026, SemesterType.FALL)).willReturn(List.of());
        mvc.perform(get(URL).param("sectionIds", "1").principal(principal()))
                .andExpect(status().isForbidden()).andExpect(request().asyncNotStarted());
        assertThat(meeting.workbook).isNull();
        assertThat(meeting.sheetPreparations).isZero();
    }

    @Test
    void checksAuthorityAndReadsEachProviderInANewReadOnlySnapshot() throws Exception {
        facade.download(2026, SemesterType.FALL, null, List.of("meeting"), "professor", TOKEN_ISSUED_AT)
                .writeTo(new ByteArrayOutputStream());
        assertThat(transactionDefinitions).hasSize(2).allSatisfy(definition -> {
            assertThat(definition.isReadOnly()).isTrue();
            assertThat(definition.getIsolationLevel()).isEqualTo(TransactionDefinition.ISOLATION_REPEATABLE_READ);
            assertThat(definition.getPropagationBehavior()).isEqualTo(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        });
    }

    @Test
    void rejectsEmptyRegistryAndDuplicateOrBlankKeys() {
        assertThatThrownBy(() -> new SectionExportFacade(sections, List.of(), Clock.systemUTC(), transactions, users, revocations)
                .download(2026, SemesterType.FALL, null, null, "professor", TOKEN_ISSUED_AT)).isInstanceOf(CustomException.class);
        assertThatThrownBy(() -> new SectionExportFacade(sections, List.of(meeting, meeting), Clock.systemUTC(), transactions, users, revocations))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SectionExportFacade(sections, List.of(new TestProvider(" ")), Clock.systemUTC(), transactions, users, revocations))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void closesWorkbookWhenProviderFails() {
        ExportSheetProvider failure = new TestProvider("failure") {
            public void write(Workbook workbook, Long sectionId) {
                meeting.write(workbook, sectionId);
                throw new IllegalStateException("provider failure");
            }
        };
        SectionExportFacade failing = new SectionExportFacade(sections, List.of(failure), Clock.systemUTC(), transactions, users, revocations);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> failing.download(2026, SemesterType.FALL, null, null, "professor", TOKEN_ISSUED_AT).writeTo(output))
                .isInstanceOf(IllegalStateException.class);
        assertClosed(meeting);
        // 목차(End of Central Directory, PK\5\6)가 없어야 일부만 담긴 ZIP이 정상 파일로 열리지 않는다.
        assertThat(new String(output.toByteArray(), java.nio.charset.StandardCharsets.ISO_8859_1))
                .doesNotContain("README.txt", "PK\u0005\u0006");
    }

    @Test
    void closesWorkbookWhenClientOutputFails() {
        OutputStream disconnected = new OutputStream() {
            public void write(int value) throws IOException {
                if (meeting.workbook != null) throw new IOException("disconnected");
            }
        };
        assertThatThrownBy(() -> facade.download(2026, SemesterType.FALL, null, List.of("meeting"), "professor", TOKEN_ISSUED_AT).writeTo(disconnected))
                .isInstanceOf(IOException.class);
        assertClosed(meeting);
    }

    @Test
    void selectsSectionsAndDefaultsToAllOwnedSections() throws Exception {
        List<SectionDetail> owned = List.of(section(1L), section(2L));
        given(sections.getSectionsByProfessorId("professor", null, 2026, SemesterType.FALL)).willReturn(owned);
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        facade.download(2026, SemesterType.FALL, null, null, "professor", TOKEN_ISSUED_AT).writeTo(all);
        assertThat(entryNames(all.toByteArray())).hasSize(5).anyMatch(name -> name.contains("분반02/분반02_학기결과.xlsx"));
        ByteArrayOutputStream one = new ByteArrayOutputStream();
        facade.download(2026, SemesterType.FALL, List.of(2L, 2L), null, "professor", TOKEN_ISSUED_AT).writeTo(one);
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
            public PreparedFiles prepareFiles(Long sectionId) {
                assertReadTransaction();
                return (zip, folder) -> {
                    assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                    calls[0]++;
                    assertThat(sectionId).isEqualTo(1L);
                    assertThat(folder).isEqualTo("2026-2_학기종료_데이터/분반01/");
                    zip.putNextEntry(new java.util.zip.ZipEntry(folder + "제출원본/팀명/제안서/원본.txt"));
                    zip.write("original".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    zip.closeEntry();
                };
            }
        };
        SectionExportFacade exporter = new SectionExportFacade(sections, List.of(students, files), Clock.systemUTC(), transactions, users, revocations);
        ByteArrayOutputStream excluded = new ByteArrayOutputStream();
        exporter.download(2026, SemesterType.FALL, null, List.of("students"), "professor", TOKEN_ISSUED_AT).writeTo(excluded);
        assertThat(calls[0]).isZero();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        exporter.download(2026, SemesterType.FALL, null, null, "professor", TOKEN_ISSUED_AT).writeTo(output);
        assertThat(calls[0]).isEqualTo(1);
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(output.toByteArray()))) {
            assertThat(zip.getNextEntry().getName()).endsWith("학기결과.xlsx");
            try (Workbook workbook = new XSSFWorkbook(new ByteArrayInputStream(zip.readAllBytes()))) {
                assertThat(workbook.getNumberOfSheets()).isEqualTo(2);
            }
            zip.getNextEntry();
            assertThat(zip.getNextEntry().getName()).endsWith("제출원본/팀명/제안서/원본.txt");
            assertThat(new String(zip.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)).isEqualTo("original");
            assertThat(zip.getNextEntry().getName()).endsWith("README.txt");
            assertThat(zip.getNextEntry()).isNull();
        }
    }

    @Test
    void abortsArchiveWhenFileProviderFails() {
        TestProvider failure = new TestProvider("failure") {
            @Override
            public PreparedFiles prepareFiles(Long sectionId) {
                return (zip, folder) -> { throw new IOException("file download failed"); };
            }
        };
        SectionExportFacade exporter = new SectionExportFacade(sections, List.of(failure), Clock.systemUTC(), transactions, users, revocations);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> exporter.download(2026, SemesterType.FALL, null, null, "professor", TOKEN_ISSUED_AT).writeTo(output))
                .isInstanceOf(IOException.class).hasMessage("file download failed");
        assertClosed(failure);
        assertThat(new String(output.toByteArray(), java.nio.charset.StandardCharsets.ISO_8859_1))
                .doesNotContain("README.txt", "PK\u0005\u0006");
    }

    @Test
    void rejectsReassignmentBeforeStreamingWithoutCallingProvider() {
        var response = facade.download(2026, SemesterType.FALL, null, null, "professor", TOKEN_ISSUED_AT);
        given(sections.getSectionsByProfessorId("professor", null, 2026, SemesterType.FALL))
                .willReturn(List.of());
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> response.writeTo(output)).isInstanceOf(AccessDeniedException.class);
        assertThat(meeting.workbook).isNull();
        assertThat(meeting.sheetPreparations).isZero();
        assertThat(students.workbook).isNull();
        assertThat(students.sheetPreparations).isZero();
        assertThat(output.toByteArray()).isEmpty();
        assertIncomplete(output);
    }

    @Test
    void rechecksOwnershipBeforeNextProvider() {
        List<SectionDetail> owned = List.of(section(1L), section(2L));
        given(sections.getSectionsByProfessorId("professor", null, 2026, SemesterType.FALL))
                .willReturn(owned);
        TestProvider reassigning = new TestProvider("first") {
            public void write(Workbook workbook, Long sectionId) {
                super.write(workbook, sectionId);
                given(sections.getSectionsByProfessorId("professor", null, 2026, SemesterType.FALL))
                        .willReturn(List.of());
            }
        };
        SectionExportFacade exporter = new SectionExportFacade(sections, List.of(reassigning, students),
                Clock.systemUTC(), transactions, users, revocations);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> exporter.download(2026, SemesterType.FALL, null, null, "professor", TOKEN_ISSUED_AT).writeTo(output))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(students.workbook).isNull();
        assertThat(students.sheetPreparations).isZero();
        assertClosed(reassigning);
        assertIncomplete(output);
    }

    @Test
    void rechecksOwnershipBeforeNextSection() {
        List<SectionDetail> remaining = List.of(section(1L));
        List<SectionDetail> owned = List.of(section(1L), section(2L));
        given(sections.getSectionsByProfessorId("professor", null, 2026, SemesterType.FALL))
                .willReturn(owned);
        TestProvider files = new TestProvider("files") {
            public PreparedFiles prepareFiles(Long sectionId) {
                assertThat(sectionId).isEqualTo(1L);
                return (zip, folder) ->
                    given(sections.getSectionsByProfessorId("professor", null, 2026, SemesterType.FALL))
                            .willReturn(remaining);
            }
            public void write(Workbook workbook, Long sectionId) {
                assertThat(sectionId).isEqualTo(1L);
                super.write(workbook, sectionId);
            }
        };
        SectionExportFacade exporter = new SectionExportFacade(sections, List.of(files),
                Clock.systemUTC(), transactions, users, revocations);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> exporter.download(2026, SemesterType.FALL, null, null, "professor", TOKEN_ISSUED_AT).writeTo(output))
                .isInstanceOf(AccessDeniedException.class);
        assertIncomplete(output);
    }

    @Test
    void reassignmentOfLaterSectionOmitsReadmeAfterEarlierSectionWasWritten() {
        var first = section(1L);
        var second = section(2L);
        given(sections.getSectionsByProfessorId("professor", null, 2026, SemesterType.FALL))
                .willReturn(List.of(first, second));
        var response = facade.download(2026, SemesterType.FALL, null, List.of("meeting"),
                "professor", TOKEN_ISSUED_AT);
        given(sections.getSectionsByProfessorId("professor", null, 2026, SemesterType.FALL))
                .willReturn(List.of(first));
        var output = new ByteArrayOutputStream();

        assertThatThrownBy(() -> response.writeTo(output)).isInstanceOf(AccessDeniedException.class);
        assertThat(new String(output.toByteArray(), java.nio.charset.StandardCharsets.ISO_8859_1))
                .contains(".xlsx");
        assertIncomplete(output);
    }

    @Test
    void rechecksOwnershipBeforeTransferringFiles() {
        TestProvider reassigning = new TestProvider("files") {
            public void write(Workbook workbook, Long sectionId) {
                super.write(workbook, sectionId);
                given(sections.getSectionsByProfessorId("professor", null, 2026, SemesterType.FALL))
                        .willReturn(List.of());
            }
            public PreparedFiles prepareFiles(Long sectionId) {
                return (zip, folder) -> { throw new AssertionError("권한 상실 후 파일 전송이 실행됨"); };
            }
        };
        SectionExportFacade exporter = new SectionExportFacade(sections, List.of(reassigning),
                Clock.systemUTC(), transactions, users, revocations);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> exporter.download(2026, SemesterType.FALL, null, null, "professor", TOKEN_ISSUED_AT).writeTo(output))
                .isInstanceOf(AccessDeniedException.class);
        assertIncomplete(output);
    }

    @Test
    void checksAccessAndProviderInSameNewReadTransaction() throws Exception {
        given(users.getUserByStudentNumber("professor")).willAnswer(call -> {
            assertReadTransaction();
            TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() { });
            return User.builder().globalRole(UserGlobalRole.ADMIN).build();
        });
        given(sections.getSectionsByProfessorId("professor", null, 2026, SemesterType.FALL)).willAnswer(call -> {
            if (TransactionSynchronizationManager.isActualTransactionActive()) {
                assertReadTransaction();
                assertThat(TransactionSynchronizationManager.getSynchronizations()).hasSize(1);
                TransactionSynchronizationManager.registerSynchronization(
                        new org.springframework.transaction.support.TransactionSynchronization() { });
            }
            return List.of(section(1L));
        });
        TestProvider checking = new TestProvider("checking") {
            public PreparedSheet prepareSheet(Long sectionId) {
                assertReadTransaction();
                assertThat(TransactionSynchronizationManager.getSynchronizations()).hasSize(2);
                return workbook -> {
                    assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                    assertThat(TransactionSynchronizationManager.isSynchronizationActive()).isFalse();
                    super.write(workbook, sectionId);
                };
            }
            public PreparedFiles prepareFiles(Long sectionId) {
                assertReadTransaction();
                assertThat(TransactionSynchronizationManager.getSynchronizations()).hasSize(2);
                return (zip, folder) -> assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            }
        };
        SectionExportFacade exporter = new SectionExportFacade(sections, List.of(checking),
                Clock.systemUTC(), transactions, users, revocations);
        exporter.download(2026, SemesterType.FALL, null, null, "professor", TOKEN_ISSUED_AT).writeTo(new ByteArrayOutputStream());
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = UserGlobalRole.class, names = {"ADMIN", "SUPER_ADMIN"})
    void adminRolesCanDownload(UserGlobalRole role) throws Exception {
        given(users.getUserByStudentNumber("professor")).willReturn(User.builder().globalRole(role).build());
        var output = new ByteArrayOutputStream();
        facade.download(2026, SemesterType.FALL, null, null, "professor", TOKEN_ISSUED_AT).writeTo(output);
        try (var zip = new ZipInputStream(new ByteArrayInputStream(output.toByteArray()))) {
            assertThat(zip.getNextEntry().getName()).endsWith("학기결과.xlsx");
            try (Workbook workbook = new XSSFWorkbook(new ByteArrayInputStream(zip.readAllBytes()))) {
                assertThat(workbook.getNumberOfSheets()).isEqualTo(2);
            }
        }
    }

    @Test
    void roleRevocationBeforeStreamingPreventsDataReadsEvenWhenSectionRemainsOwned() {
        var response = facade.download(2026, SemesterType.FALL, null, null, "professor", TOKEN_ISSUED_AT);
        given(users.getUserByStudentNumber("professor")).willReturn(
                User.builder().globalRole(UserGlobalRole.USER).build());
        var output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> response.writeTo(output)).isInstanceOf(AccessDeniedException.class);
        assertThat(meeting.workbook).isNull();
        assertThat(meeting.sheetPreparations).isZero();
        assertThat(students.workbook).isNull();
        assertThat(students.sheetPreparations).isZero();
        assertThat(output.toByteArray()).isEmpty();
        assertIncomplete(output);
    }

    @ParameterizedTest
    @EnumSource(value = UserGlobalRole.class, names = {"ADMIN", "SUPER_ADMIN"})
    void roleRevocationBetweenProvidersPreventsNextRead(UserGlobalRole role) {
        given(users.getUserByStudentNumber("professor")).willReturn(
                User.builder().globalRole(role).build(),
                User.builder().globalRole(UserGlobalRole.USER).build());
        var output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> facade.download(2026, SemesterType.FALL, null, null,
                "professor", TOKEN_ISSUED_AT).writeTo(output)).isInstanceOf(AccessDeniedException.class);
        assertThat(meeting.workbook).isNotNull();
        assertThat(students.workbook).isNull();
        assertThat(students.sheetPreparations).isZero();
        assertClosed(meeting);
        assertIncomplete(output);
    }

    @Test
    void controllerPassesTokenIssueTimeToStreamingChecks() throws Exception {
        download();
        verify(revocations, org.mockito.Mockito.atLeastOnce()).isRevoked("professor", TOKEN_ISSUED_AT);
    }

    @Test
    void roleRevocationBeforeFileTransferPreventsFileReads() {
        TestProvider files = new TestProvider("files") {
            public PreparedFiles prepareFiles(Long sectionId) {
                return (zip, folder) -> { throw new AssertionError("권한 해제 후 파일 전송가 실행됨"); };
            }
        };
        var exporter = new SectionExportFacade(sections, List.of(files), Clock.systemUTC(), transactions, users, revocations);
        given(users.getUserByStudentNumber("professor")).willReturn(
                User.builder().globalRole(UserGlobalRole.ADMIN).build(),
                User.builder().globalRole(UserGlobalRole.USER).build());
        var output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> exporter.download(2026, SemesterType.FALL, null, null,
                "professor", TOKEN_ISSUED_AT).writeTo(output)).isInstanceOf(AccessDeniedException.class);
        assertClosed(files);
        assertIncomplete(output);
    }

    @Test
    void explicitTokenRevocationBeforeStreamingPreventsDataReads() {
        var response = facade.download(2026, SemesterType.FALL, null, null, "professor", TOKEN_ISSUED_AT);
        given(revocations.isRevoked("professor", TOKEN_ISSUED_AT)).willReturn(true);
        var output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> response.writeTo(output)).isInstanceOf(AccessDeniedException.class);
        assertThat(meeting.workbook).isNull();
        assertThat(meeting.sheetPreparations).isZero();
        verifyNoInteractions(users);
        assertThat(output.toByteArray()).isEmpty();
        assertIncomplete(output);
    }

    @Test
    void explicitTokenRevocationBetweenProvidersPreventsNextRead() {
        given(revocations.isRevoked("professor", TOKEN_ISSUED_AT)).willReturn(false, true);
        var output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> facade.download(2026, SemesterType.FALL, null, null,
                "professor", TOKEN_ISSUED_AT).writeTo(output)).isInstanceOf(AccessDeniedException.class);
        assertThat(meeting.workbook).isNotNull();
        assertThat(students.workbook).isNull();
        assertThat(students.sheetPreparations).isZero();
        assertClosed(meeting);
        assertIncomplete(output);
    }

    @Test
    void tokenRevocationBeforeFileTransferPreventsFileReads() {
        TestProvider files = new TestProvider("files") {
            public PreparedFiles prepareFiles(Long sectionId) {
                return (zip, folder) -> { throw new AssertionError("철회 후 파일 전송가 실행됨"); };
            }
        };
        var exporter = new SectionExportFacade(sections, List.of(files), Clock.systemUTC(), transactions, users, revocations);
        given(revocations.isRevoked("professor", TOKEN_ISSUED_AT)).willReturn(false, true);
        var output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> exporter.download(2026, SemesterType.FALL, null, null,
                "professor", TOKEN_ISSUED_AT).writeTo(output)).isInstanceOf(AccessDeniedException.class);
        assertClosed(files);
        assertIncomplete(output);
    }

    @Test
    void revocationStoreFailureStopsReadsBeforeOpeningDatabaseTransaction() {
        given(revocations.isRevoked("professor", TOKEN_ISSUED_AT)).willThrow(
                new org.springframework.data.redis.RedisConnectionFailureException("unavailable"));
        var output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> facade.download(2026, SemesterType.FALL, null, null,
                "professor", TOKEN_ISSUED_AT).writeTo(output))
                .isInstanceOf(org.springframework.data.redis.RedisConnectionFailureException.class);
        assertThat(transactionDefinitions).isEmpty();
        assertThat(meeting.workbook).isNull();
        assertThat(meeting.sheetPreparations).isZero();
        verifyNoInteractions(users);
        assertThat(output.size()).isZero();
        assertIncomplete(output);
    }

    @Test
    void missingTokenIssueTimeIsPassedToExistingRevocationPolicy() {
        given(revocations.isRevoked("professor", null)).willReturn(true);
        var output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> facade.download(2026, SemesterType.FALL, null, null,
                "professor", null).writeTo(output)).isInstanceOf(AccessDeniedException.class);
        verify(revocations).isRevoked("professor", null);
        assertThat(meeting.workbook).isNull();
        assertThat(meeting.sheetPreparations).isZero();
    }

    private static void assertReadTransaction() {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
        assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isTrue();
        assertThat(TransactionSynchronizationManager.getCurrentTransactionIsolationLevel())
                .isEqualTo(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }

    private void assertIncomplete(ByteArrayOutputStream output) {
        assertThat(new String(output.toByteArray(), java.nio.charset.StandardCharsets.ISO_8859_1))
                .doesNotContain("README.txt", "PK\u0005\u0006");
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
        var authentication = new UsernamePasswordAuthenticationToken("professor", null);
        authentication.setDetails(TOKEN_ISSUED_AT);
        return authentication;
    }

    private void assertArchive(byte[] bytes, String... names) throws Exception {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            assertThat(zip.getNextEntry().getName()).isEqualTo("2026-2_학기종료_데이터/분반01/분반01_학기결과.xlsx");
            byte[] excel = zip.readAllBytes();
            assertThat(zip.getNextEntry().getName()).isEqualTo("2026-2_학기종료_데이터/분반01/제출원본/");
            assertThat(zip.getNextEntry().getName()).isEqualTo("2026-2_학기종료_데이터/README.txt");
            assertThat(new String(zip.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8))
                    .contains("Provider가 제공하지 않는 제출 원본과 PDF", "분반01");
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
        private int sheetPreparations;

        TestProvider(String key) { this.key = key; }
        public String key() { return key; }
        public PreparedSheet prepareSheet(Long sectionId) {
            sheetPreparations++;
            return workbook -> write(workbook, sectionId);
        }
        public void write(Workbook workbook, Long sectionId) {
            this.workbook = workbook;
            Sheet sheet = workbook.createSheet(key);
            for (int i = 0; i < 205; i++) {
                sheet.createRow(i).createCell(0).setCellValue(sectionId);
            }
        }
    }
}
