package proposal.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.verifyNoInteractions;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Clock;
import java.nio.charset.StandardCharsets;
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
    void preparedFilesWithoutImagesWriteCapturedDataWithoutAnotherQuery() throws Exception {
        given(query.getBySectionId(7L)).willReturn(List.of(ProposalPdfWriterTest.sample(1L, "본문", "[]", Map.of())));
        var files = provider.prepareFiles(7L);
        given(query.getBySectionId(7L)).willThrow(new IllegalStateException("전송 중 조회 금지"));
        try (var zip = new java.util.zip.ZipOutputStream(new ByteArrayOutputStream())) {
            files.writeTo(zip, "분반07/");
        }
        verify(query).getBySectionId(7L);
        verifyNoMoreInteractions(query);
    }

    @ParameterizedTest
    @ValueSource(strings = {"팀 소유권 없음", "파일 없음 또는 삭제됨", "지원하지 않는 이미지 형식"})
    void imageInvalidatedAfterPreparationIsNotDownloaded(String status) throws Exception {
        given(query.getBySectionId(7L)).willReturn(List.of(ProposalPdfWriterTest.sample(1L, "본문", "[{\"imageFileId\":1}]",
                Map.of(1L, new ProposalExportData.Image("screen.png", "확인됨", "key")))));
        var files = provider.prepareFiles(7L);
        given(query.getCurrentImage(1L, 1L)).willReturn(new ProposalExportData.Image(null, status, null));

        var output = new ByteArrayOutputStream();
        try (var zip = new java.util.zip.ZipOutputStream(output)) {
            files.writeTo(zip, "분반07/");
        }
        try (var zip = new ZipInputStream(new ByteArrayInputStream(output.toByteArray()))) {
            zip.getNextEntry();
            assertThat(ProposalPdfWriterTest.textOf(zip.readAllBytes())).contains(status);
        }
        verify(query).getCurrentImage(1L, 1L);
        verifyNoInteractions(storage);
    }

    @Test
    void withdrawalBetweenImagesPreventsNextDownload() throws Exception {
        var first = new ProposalExportData.Image("first.png", "확인됨", "first-key");
        var second = new ProposalExportData.Image("second.png", "확인됨", "second-key");
        given(query.getBySectionId(7L)).willReturn(List.of(ProposalPdfWriterTest.sample(1L, "본문",
                "[{\"imageFileId\":1},{\"imageFileId\":2}]", Map.of(1L, first, 2L, second))));
        given(query.getCurrentImage(1L, 1L)).willReturn(first);
        given(query.getCurrentImage(1L, 2L)).willReturn(second);
        given(storage.download("first-key")).willAnswer(call -> {
            given(query.getCurrentImage(1L, 2L)).willReturn(new ProposalExportData.Image(null, "팀 소유권 없음", null));
            return new ByteArrayInputStream(new byte[]{1, 2, 3});
        });

        try (var zip = archive(List.of("proposal"))) {
            zip.getNextEntry();
            zip.readAllBytes();
            zip.getNextEntry();
            zip.getNextEntry();
            assertThat(ProposalPdfWriterTest.textOf(zip.readAllBytes())).contains("팀 소유권 없음");
        }

        var order = inOrder(query, storage);
        order.verify(query).getBySectionId(7L);
        order.verify(query).getCurrentImage(1L, 1L);
        order.verify(storage).download("first-key");
        order.verify(query).getCurrentImage(1L, 2L);
        verifyNoMoreInteractions(storage);
    }

    @Test
    void revalidationFailureAbortsArchiveBeforeDownload() throws Exception {
        given(query.getBySectionId(7L)).willReturn(List.of(ProposalPdfWriterTest.sample(1L, "본문", "[{\"imageFileId\":1}]",
                Map.of(1L, new ProposalExportData.Image("screen.png", "확인됨", "key")))));
        given(query.getCurrentImage(1L, 1L)).willThrow(new IllegalStateException("revalidation failed"));
        var output = new ByteArrayOutputStream();

        assertThatThrownBy(() -> facade.download(2026, SemesterType.FALL, null, List.of("proposal"), "professor", TOKEN_ISSUED_AT).writeTo(output))
                .isInstanceOf(IllegalStateException.class).hasMessage("revalidation failed");
        assertThat(new String(output.toByteArray(), java.nio.charset.StandardCharsets.ISO_8859_1))
                .doesNotContain("PK\u0005\u0006", "README.txt");
        verifyNoInteractions(storage);
    }

    @ParameterizedTest
    @EnumSource(RecipientChange.class)
    void recipientRevokedBetweenImageReadsPreventsNextDownload(RecipientChange change) throws Exception {
        var first = new ProposalExportData.Image("first.png", "확인됨", "first-key");
        var second = new ProposalExportData.Image("second.png", "확인됨", "second-key");
        given(query.getBySectionId(7L)).willReturn(List.of(ProposalPdfWriterTest.sample(1L, "본문",
                "[{\"imageFileId\":1},{\"imageFileId\":2}]", Map.of(1L, first, 2L, second))));
        given(query.getCurrentImage(1L, 1L)).willReturn(first);
        given(query.getCurrentImage(1L, 2L)).willReturn(second);
        given(storage.download("first-key")).willAnswer(call -> {
            revokeRecipient(change);
            return new ByteArrayInputStream(new byte[]{1, 2, 3});
        });
        given(storage.download("second-key")).willReturn(new ByteArrayInputStream(new byte[]{1, 2, 3}));
        var output = new ByteArrayOutputStream();

        assertThatThrownBy(() -> facade.download(2026, SemesterType.FALL, null, List.of("proposal"), "professor", TOKEN_ISSUED_AT).writeTo(output))
                .isInstanceOf(change == RecipientChange.STORE_FAILURE ? IllegalStateException.class : AccessDeniedException.class);
        verify(query, never()).getCurrentImage(1L, 2L);
        verify(storage, never()).download("second-key");
        assertAborted(output);
    }

    @ParameterizedTest
    @EnumSource(RecipientChange.class)
    void recipientRevokedAfterLastImageReadPreventsPdfEntry(RecipientChange change) throws Exception {
        var image = new ProposalExportData.Image("screen.png", "확인됨", "key");
        given(query.getBySectionId(7L)).willReturn(List.of(ProposalPdfWriterTest.sample(1L, "본문",
                "[{\"imageFileId\":1}]", Map.of(1L, image))));
        given(query.getCurrentImage(1L, 1L)).willReturn(image);
        given(storage.download("key")).willReturn(new ByteArrayInputStream(new byte[]{1, 2, 3}) {
            @Override
            public void close() { revokeRecipient(change); }
        });
        var output = new ByteArrayOutputStream();

        assertThatThrownBy(() -> facade.download(2026, SemesterType.FALL, null, List.of("proposal"), "professor", TOKEN_ISSUED_AT).writeTo(output))
                .isInstanceOf(change == RecipientChange.STORE_FAILURE ? IllegalStateException.class : AccessDeniedException.class);
        assertThat(output.toString(StandardCharsets.UTF_8)).doesNotContain("제안서/팀1_");
        verify(storage).download("key");
        assertAborted(output);
    }

    @ParameterizedTest
    @EnumSource(RecipientChange.class)
    void recipientRevokedBetweenTeamPdfsPreventsNextTeamImageRead(RecipientChange change) throws Exception {
        var image = new ProposalExportData.Image("second.png", "확인됨", "second-key");
        given(query.getBySectionId(7L)).willReturn(List.of(
                ProposalPdfWriterTest.sample(1L, "첫 팀", "[]", Map.of()),
                ProposalPdfWriterTest.sample(2L, "다음 팀", "[{\"imageFileId\":2}]", Map.of(2L, image))));
        given(query.getCurrentImage(2L, 2L)).willReturn(image);
        given(storage.download("second-key")).willReturn(new ByteArrayInputStream(new byte[]{1, 2, 3}));
        var output = new ByteArrayOutputStream() {
            boolean revoked;

            @Override
            public synchronized void write(byte[] bytes, int offset, int length) {
                super.write(bytes, offset, length);
                if (!revoked && new String(bytes, offset, length, StandardCharsets.UTF_8).contains("제안서/팀1_")) {
                    revoked = true;
                    revokeRecipient(change);
                }
            }
        };

        assertThatThrownBy(() -> facade.download(2026, SemesterType.FALL, null, List.of("proposal"), "professor", TOKEN_ISSUED_AT).writeTo(output))
                .isInstanceOf(change == RecipientChange.STORE_FAILURE ? IllegalStateException.class : AccessDeniedException.class);
        assertThat(output.revoked).isTrue();
        assertThat(output.toString(StandardCharsets.UTF_8)).contains("제안서/팀1_").doesNotContain("제안서/팀2_");
        verify(query, never()).getCurrentImage(2L, 2L);
        verifyNoInteractions(storage);
        assertAborted(output);
    }

    private enum RecipientChange { TOKEN, ROLE, SECTION, STORE_FAILURE }

    private void revokeRecipient(RecipientChange change) {
        switch (change) {
            case TOKEN -> given(revocations.isRevoked("professor", TOKEN_ISSUED_AT)).willReturn(true);
            case ROLE -> given(users.getUserByStudentNumber("professor"))
                    .willReturn(User.builder().studentNumber("professor").globalRole(UserGlobalRole.USER).build());
            case SECTION -> given(sections.getSectionsByProfessorId("professor", null, 2026, SemesterType.FALL))
                    .willReturn(List.of());
            case STORE_FAILURE -> given(revocations.isRevoked("professor", TOKEN_ISSUED_AT))
                    .willThrow(new IllegalStateException("revocation store failed"));
        }
    }

    private void assertAborted(ByteArrayOutputStream output) {
        assertThat(output.toString(StandardCharsets.ISO_8859_1)).doesNotContain("PK\u0005\u0006", "README.txt");
    }

    @Test
    void storageFailureAbortsArchiveWithoutCompletionMarker() throws Exception {
        given(query.getBySectionId(7L)).willReturn(List.of(ProposalPdfWriterTest.sample(1L, "본문", "[{\"imageFileId\":1}]",
                Map.of(1L, new ProposalExportData.Image("screen.png", "확인됨", "key")))));
        given(query.getCurrentImage(1L, 1L)).willReturn(new ProposalExportData.Image("screen.png", "확인됨", "key"));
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
