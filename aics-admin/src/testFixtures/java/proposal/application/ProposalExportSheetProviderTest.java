package proposal.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.verifyNoInteractions;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipInputStream;

import kgu.developers.admin.export.application.ExportSheetProvider;
import kgu.developers.admin.export.application.SectionExportFacade;
import kgu.developers.admin.proposal.application.ProposalExportSheetProvider;
import kgu.developers.domain.course.domain.SemesterType;
import kgu.developers.domain.fileobject.domain.FileStorage;
import kgu.developers.domain.project.application.query.ProposalExportData;
import kgu.developers.domain.project.application.query.ProposalExportQueryService;
import kgu.developers.domain.section.application.query.SectionQueryService;
import kgu.developers.domain.user.application.query.UserQueryService;
import kgu.developers.domain.user.domain.User;
import kgu.developers.domain.user.domain.UserGlobalRole;
import kgu.developers.domain.user.domain.UserRepository;
import kgu.developers.domain.enrollment.domain.EnrollmentRepository;
import kgu.developers.globalutils.jwt.TokenRevocationStore;
import kgu.developers.domain.section.domain.Section;
import kgu.developers.domain.section.domain.SectionDetail;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.PlatformTransactionManager;

class ProposalExportSheetProviderTest {
    private final ProposalExportQueryService query = mock(ProposalExportQueryService.class);
    private static final Long TOKEN_ISSUED_AT = 1234L;
    private final UserQueryService users = mock(UserQueryService.class);
    private final TokenRevocationStore revocations = mock(TokenRevocationStore.class);
    private final SectionQueryService sections = mock(SectionQueryService.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final FileStorage storage = mock(FileStorage.class);
    private final ProposalExportSheetProvider provider = new ProposalExportSheetProvider(query, storage);
    private final ExportSheetProvider other = new ExportSheetProvider() {
        public String key() { return "other"; }
        public PreparedSheet prepareSheet(Long sectionId) { return workbook -> workbook.createSheet("다른 항목"); }
    };
    private final SectionExportFacade facade = new SectionExportFacade(sections, List.of(provider, other), Clock.systemUTC(), transactions, users, revocations);

    @BeforeEach
    void setUp() {
        var roleResolver = new UserQueryService(mock(UserRepository.class), mock(EnrollmentRepository.class));
        given(users.getUserRole(org.mockito.ArgumentMatchers.any(User.class)))
                .willAnswer(call -> roleResolver.getUserRole(call.getArgument(0)));
        given(users.getUserByStudentNumber("professor")).willReturn(
                User.builder().studentNumber("professor").globalRole(UserGlobalRole.ADMIN).build());
        given(sections.getSectionsByProfessorId("professor", null, 2026, SemesterType.FALL)).willReturn(List.of(
            new SectionDetail(Section.builder().id(7L).code("SEC-07").classTime("월 1-3").build(), null, null)));
        given(query.getBySectionId(7L)).willReturn(List.of(
            new ProposalExportData(7L, 42L, "미작성 팀", null, null, null, List.of(), List.of(), Map.of(), 0)));
    }

    @Test
    void preparedSheetWritesCapturedDataWithoutAnotherQuery() throws Exception {
        var sheet = provider.prepareSheet(7L);
        given(query.getBySectionId(7L)).willThrow(new IllegalStateException("작성 중 조회 금지"));
        try (var workbook = new SXSSFWorkbook(100)) {
            sheet.writeTo(workbook);
            assertThat(workbook.getNumberOfSheets()).isEqualTo(7);
            assertThat(workbook.getSheet("제안서목록").getLastRowNum()).isEqualTo(1);
        }
        verify(query).getBySectionId(7L);
        verifyNoMoreInteractions(query);
    }

    @ParameterizedTest
    @EnumSource(value = UserGlobalRole.class, names = {"ADMIN", "SUPER_ADMIN"})
    void unwrittenTeamExportsSheetsWithoutPdf(UserGlobalRole role) throws Exception {
        given(users.getUserByStudentNumber("professor")).willReturn(User.builder().globalRole(role).build());
        try (ZipInputStream zip = archive(List.of("proposal"))) {
            assertThat(zip.getNextEntry().getName()).endsWith("분반07/분반07_학기결과.xlsx");
            try (Workbook workbook = new XSSFWorkbook(new ByteArrayInputStream(zip.readAllBytes()))) {
                assertThat(workbook.getNumberOfSheets()).isEqualTo(7);
                assertThat(workbook.getSheet("제안서목록").getRow(1).getCell(0).getStringCellValue()).isEqualTo("42");
            }
            assertThat(zip.getNextEntry().getName()).endsWith("제출원본/");
            assertThat(zip.getNextEntry().getName()).endsWith("README.txt");
            assertThat(new String(zip.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)).contains("proposal");
            assertThat(zip.getNextEntry()).isNull();
        }
    }

    @Test
    void omittedIncludeExportsProposalWithOtherProviders() throws Exception {
        try (ZipInputStream zip = archive(null)) {
            zip.getNextEntry();
            try (Workbook workbook = new XSSFWorkbook(new ByteArrayInputStream(zip.readAllBytes()))) {
                assertThat(workbook.getNumberOfSheets()).isEqualTo(8);
                assertThat(workbook.getSheet("제안서목록")).isNotNull();
                assertThat(workbook.getSheet("다른 항목")).isNotNull();
            }
        }
    }

    @Test
    void selectingOtherProviderDoesNotQueryProposals() throws Exception {
        try (ZipInputStream zip = archive(List.of("other"))) {
            zip.getNextEntry();
            try (Workbook workbook = new XSSFWorkbook(new ByteArrayInputStream(zip.readAllBytes()))) {
                assertThat(workbook.getNumberOfSheets()).isEqualTo(1);
            }
        }
        verifyNoInteractions(query);
    }

    @Test
    void rejectsOtherProfessorsSectionsAndOtherTermsBeforeQueryingProposal() {
        assertThatThrownBy(() -> facade.download(2026, SemesterType.FALL, List.of(99L), List.of("proposal"), "professor", TOKEN_ISSUED_AT))
            .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> facade.download(2025, SemesterType.FALL, List.of(7L), List.of("proposal"), "professor", TOKEN_ISSUED_AT))
            .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> facade.download(2026, SemesterType.FALL, List.of(7L), List.of("proposal"), "outsider", TOKEN_ISSUED_AT))
            .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(query);
    }

    @Test
    void queryFailureAbortsArchiveWithoutNormalZipDirectory() {
        given(query.getBySectionId(7L)).willThrow(new IllegalStateException("query failed"));
        var output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> facade.download(2026, SemesterType.FALL, null, List.of("proposal"), "professor", TOKEN_ISSUED_AT).writeTo(output))
            .isInstanceOf(IllegalStateException.class).hasMessage("query failed");
        assertThat(new String(output.toByteArray(), java.nio.charset.StandardCharsets.ISO_8859_1))
            .doesNotContain("PK\u0005\u0006");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void selectedOrDefaultIncludeContainsTeamPdfs(boolean explicit) throws Exception {
        given(query.getBySectionId(7L)).willReturn(List.of(
                ProposalPdfWriterTest.sample(1L, "첫 팀 본문", "[]", Map.of()),
                ProposalPdfWriterTest.sample(2L, "둘째 팀 본문", "[]", Map.of())));
        try (var zip = archive(explicit ? List.of("proposal") : null)) {
            zip.getNextEntry();
            zip.readAllBytes();
            assertThat(zip.getNextEntry().getName()).endsWith("제출원본/");
            assertThat(zip.getNextEntry().getName()).endsWith("분반07/제안서/팀1_제안서_11.pdf");
            assertThat(ProposalPdfWriterTest.textOf(zip.readAllBytes())).contains("첫 팀 본문");
            assertThat(zip.getNextEntry().getName()).endsWith("분반07/제안서/팀2_제안서_11.pdf");
            assertThat(ProposalPdfWriterTest.textOf(zip.readAllBytes())).contains("둘째 팀 본문");
            assertThat(zip.getNextEntry().getName()).endsWith("README.txt");
            zip.readAllBytes();
            assertThat(zip.getNextEntry()).isNull();
        }
    }

    @Test
    void preparedFilesWriteCapturedDataWithoutAnotherQuery() throws Exception {
        given(query.getBySectionId(7L)).willReturn(List.of(ProposalPdfWriterTest.sample(1L, "본문", "[]", Map.of())));
        var files = provider.prepareFiles(7L);
        given(query.getBySectionId(7L)).willThrow(new IllegalStateException("전송 중 조회 금지"));
        try (var zip = new java.util.zip.ZipOutputStream(new ByteArrayOutputStream())) {
            files.writeTo(zip, "분반07/");
        }
        verify(query).getBySectionId(7L);
        verifyNoMoreInteractions(query);
    }

    @Test
    void storageFailureAbortsArchiveWithoutCompletionMarker() throws Exception {
        given(query.getBySectionId(7L)).willReturn(List.of(ProposalPdfWriterTest.sample(1L, "본문", "[{\"imageFileId\":1}]",
                Map.of(1L, new ProposalExportData.Image("screen.png", "확인됨", "key")))));
        given(storage.download("key")).willThrow(new IllegalStateException("storage failed"));
        var output = new ByteArrayOutputStream();
        assertThatThrownBy(() -> facade.download(2026, SemesterType.FALL, null, List.of("proposal"), "professor", TOKEN_ISSUED_AT).writeTo(output))
                .isInstanceOf(IllegalStateException.class).hasMessage("storage failed");
        assertThat(new String(output.toByteArray(), java.nio.charset.StandardCharsets.ISO_8859_1))
                .doesNotContain("PK\u0005\u0006", "README.txt");
    }

    private ZipInputStream archive(List<String> include) throws Exception {
        var output = new ByteArrayOutputStream();
        facade.download(2026, SemesterType.FALL, null, include, "professor", TOKEN_ISSUED_AT).writeTo(output);
        return new ZipInputStream(new ByteArrayInputStream(output.toByteArray()));
    }
}
