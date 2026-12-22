package export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipInputStream;

import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import kgu.developers.admin.export.application.ExportSheetProvider;
import kgu.developers.admin.export.application.SectionExportFacade;
import kgu.developers.admin.meetingrecord.export.MeetingExportSheetProvider;
import kgu.developers.admin.meetingrecord.export.MeetingExportSource;
import kgu.developers.admin.sectionannouncement.export.AnnouncementExportSheetProvider;
import kgu.developers.admin.sectionannouncement.export.AnnouncementExportSource;
import kgu.developers.admin.submission.export.SubmissionExportSheetProvider;
import kgu.developers.admin.submission.export.SubmissionExportSource;
import kgu.developers.admin.teammessage.export.MessageExportSheetProvider;
import kgu.developers.admin.teammessage.export.MessageExportSource;
import kgu.developers.domain.course.domain.SemesterType;
import kgu.developers.domain.enrollment.domain.EnrollmentRepository;
import kgu.developers.domain.fileobject.domain.FileStorage;
import kgu.developers.domain.meetingrecord.application.query.MeetingExportData;
import kgu.developers.domain.meetingrecord.application.query.MeetingExportQueryService;
import kgu.developers.domain.meetingrecord.domain.MeetingPhase;
import kgu.developers.domain.section.application.query.SectionQueryService;
import kgu.developers.domain.section.domain.Section;
import kgu.developers.domain.section.domain.SectionDetail;
import kgu.developers.domain.sectionannouncement.application.query.AnnouncementExportData;
import kgu.developers.domain.sectionannouncement.application.query.AnnouncementExportQueryService;
import kgu.developers.domain.submission.application.query.SectionArtifactMember;
import kgu.developers.domain.submission.application.query.SubmissionExportData;
import kgu.developers.domain.submission.application.query.SubmissionExportQueryService;
import kgu.developers.domain.teammessage.application.query.MessageExportData;
import kgu.developers.domain.teammessage.application.query.MessageExportQueryService;
import kgu.developers.domain.user.application.query.UserQueryService;
import kgu.developers.domain.user.domain.User;
import kgu.developers.domain.user.domain.UserGlobalRole;
import kgu.developers.domain.user.domain.UserRepository;
import kgu.developers.globalutils.jwt.TokenRevocationStore;

// 제출물·회의록·쪽지·공지 Provider 4개를 실제 분반 내보내기 틀(SectionExportFacade)에 끼워 ZIP을 만들어 본다.
class SectionExportProvidersTest {
    private static final Long TOKEN_ISSUED_AT = 1234L;
    private static final LocalDateTime AT = LocalDateTime.of(2026, 11, 10, 14, 5);
    private static final SectionArtifactMember KIM = new SectionArtifactMember("20261234", "김철수");
    // 서비스 시계: 2026-12-18 12:00(KST)
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-18T03:00:00Z"), ZoneOffset.ofHours(9));

    private final SubmissionExportQueryService submissionQuery = mock(SubmissionExportQueryService.class);
    private final MeetingExportQueryService meetingQuery = mock(MeetingExportQueryService.class);
    private final MessageExportQueryService messageQuery = mock(MessageExportQueryService.class);
    private final AnnouncementExportQueryService announcementQuery = mock(AnnouncementExportQueryService.class);
    private final FileStorage fileStorage = mock(FileStorage.class);
    private final UserQueryService users = mock(UserQueryService.class);
    private final SectionQueryService sections = mock(SectionQueryService.class);
    private final TokenRevocationStore revocations = mock(TokenRevocationStore.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);

    private SubmissionExportSheetProvider submission;
    private MeetingExportSheetProvider meeting;
    private MessageExportSheetProvider message;
    private AnnouncementExportSheetProvider announcement;
    private SectionExportFacade facade;

    @BeforeEach
    void setUp() {
        submission = new SubmissionExportSheetProvider(submissionQuery, new SubmissionExportSource(), fileStorage);
        meeting = new MeetingExportSheetProvider(meetingQuery, new MeetingExportSource());
        message = new MessageExportSheetProvider(messageQuery, new MessageExportSource());
        announcement = new AnnouncementExportSheetProvider(
                announcementQuery, new AnnouncementExportSource(), fileStorage, CLOCK);
        facade = new SectionExportFacade(sections, List.of(submission, meeting, message, announcement),
                Clock.systemUTC(), transactions, users, revocations);

        var roleResolver = new UserQueryService(mock(UserRepository.class), mock(EnrollmentRepository.class));
        given(users.getUserRole(any(User.class))).willAnswer(call -> roleResolver.getUserRole(call.getArgument(0)));
        given(users.getUserByStudentNumber("professor")).willReturn(
                User.builder().studentNumber("professor").globalRole(UserGlobalRole.ADMIN).build());
        given(sections.getSectionsByProfessorId("professor", null, 2026, SemesterType.FALL)).willReturn(List.of(
                new SectionDetail(Section.builder().id(7L).code("SEC-07").classTime("월 1-3").build(), null, null)));

        given(submissionQuery.getSubmissionExport(7L)).willReturn(new SubmissionExportData(
                List.of(), List.of(), List.of(), List.of(),
                List.of(new SubmissionExportData.FileRow(1L, "1팀", 10L, "최종 보고서", "report.txt", "key-report", 10L))));
        given(meetingQuery.getMeetingExport(7L)).willReturn(new MeetingExportData(
                List.of(new MeetingExportData.RecordRow(100L, 1L, "1팀", "1차 회의", MeetingPhase.PROPOSAL, AT, "스터디룸",
                        KIM, List.of(KIM), List.of(), 0, "회의 본문", AT, AT)),
                List.of(), List.of()));
        given(messageQuery.getMessageExport(7L)).willReturn(MessageExportData.EMPTY);
        given(announcementQuery.getAnnouncementExport(7L, LocalDateTime.of(2026, 12, 18, 12, 0)))
                .willReturn(new AnnouncementExportData(List.of(new AnnouncementExportData.AnnouncementRow(
                        "기말 안내", "내용", LocalDateTime.of(2026, 12, 20, 9, 0), true, AT, AT,
                        List.of(new AnnouncementExportData.AttachmentRow("guide.txt", "key-guide", 5L))))));
        given(fileStorage.download("key-report"))
                .willAnswer(call -> new ByteArrayInputStream("제출 원본".getBytes(StandardCharsets.UTF_8)));
        given(fileStorage.download("key-guide"))
                .willAnswer(call -> new ByteArrayInputStream("안내문".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("키는 submission·meeting·message·announcement이다")
    void keys() {
        assertThat(List.of(submission.key(), meeting.key(), message.key(), announcement.key()))
                .containsExactly("submission", "meeting", "message", "announcement");
    }

    @Test
    @DisplayName("전부 선택하면 시트 10개와 제출 파일·회의록 PDF·공지 첨부가 ZIP에 들어간다")
    void allProvidersProduceSheetsAndFiles() throws Exception {
        Map<String, byte[]> entries = unzip(download(null));

        String root = entries.keySet().stream().filter(name -> name.endsWith("분반07_학기결과.xlsx")).findFirst().orElseThrow();
        String folder = root.substring(0, root.length() - "분반07_학기결과.xlsx".length());
        try (Workbook workbook = new XSSFWorkbook(new ByteArrayInputStream(entries.get(root)))) {
            List<String> names = new ArrayList<>();
            workbook.forEach(sheet -> names.add(sheet.getSheetName()));
            assertThat(names).containsExactlyInAnyOrder("제출 현황", "제출 버전 이력", "팀원 확인", "제출 산출물",
                    "회의록", "액션플랜", "회의록 수정 로그", "쪽지", "일괄 발송", "공지");
        }
        assertThat(new String(entries.get(folder + "제출원본/1팀/최종 보고서/report.txt"), StandardCharsets.UTF_8))
                .isEqualTo("제출 원본");
        assertThat(new String(entries.get(folder + "공지/2026-12-20_기말 안내/guide.txt"), StandardCharsets.UTF_8))
                .isEqualTo("안내문");
        String pdfName = folder + "회의록/1팀/2026-11-10_1405_1차 회의.pdf";
        assertThat(new String(entries.get(pdfName), 0, 4, StandardCharsets.ISO_8859_1)).isEqualTo("%PDF");
    }

    @Test
    @DisplayName("쪽지만 고르면 시트만 있고 다른 항목은 조회하지 않는다")
    void messageOnlyHasNoFilesAndSkipsOthers() throws Exception {
        Map<String, byte[]> entries = unzip(download(List.of("message")));

        assertThat(entries.keySet()).noneMatch(name -> name.contains("공지/") || name.contains("회의록/")
                || name.contains("제출원본/") && !name.endsWith("제출원본/"));
        verifyNoInteractions(submissionQuery, meetingQuery, announcementQuery, fileStorage);
    }

    @Test
    @DisplayName("공지 시트는 서비스 시계 기준으로 조회하고, 파일은 다시 조회해 같은 기준으로 만든다")
    void announcementUsesServiceClock() throws Exception {
        unzip(download(List.of("announcement")));

        verify(announcementQuery, times(2)).getAnnouncementExport(7L, LocalDateTime.of(2026, 12, 18, 12, 0));
    }

    @Test
    @DisplayName("시트와 파일은 준비 때 확정한 데이터로만 쓰고, 쓰는 중에는 DB 조회를 하지 않는다")
    void writingUsesCapturedDataWithoutAnotherQuery() throws Exception {
        var sheet = meeting.prepareSheet(7L);
        var files = meeting.prepareFiles(7L);
        var submissionFiles = submission.prepareFiles(7L);
        given(meetingQuery.getMeetingExport(7L)).willThrow(new IllegalStateException("작성 중 조회 금지"));
        given(submissionQuery.getSubmissionExport(7L)).willThrow(new IllegalStateException("작성 중 조회 금지"));

        try (var workbook = new SXSSFWorkbook(100)) {
            sheet.writeTo(workbook);
            assertThat(workbook.getSheet("회의록").getLastRowNum()).isEqualTo(1);
        }
        var out = new ByteArrayOutputStream();
        try (var zip = new java.util.zip.ZipOutputStream(out)) {
            files.writeTo(zip, "분반07/");
            submissionFiles.writeTo(zip, "분반07/");
        }
        assertThat(unzip(new ZipInputStream(new ByteArrayInputStream(out.toByteArray()))).keySet())
                .contains("분반07/회의록/1팀/2026-11-10_1405_1차 회의.pdf", "분반07/제출원본/1팀/최종 보고서/report.txt");
    }

    @Test
    @DisplayName("S3에서 파일을 못 읽으면 ZIP 목차를 쓰지 않고 실패한다")
    void storageFailureAbortsArchive() {
        given(fileStorage.download("key-report")).willThrow(new IllegalStateException("S3 실패"));
        var output = new ByteArrayOutputStream();

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> facade
                .download(2026, SemesterType.FALL, null, List.of("submission"), "professor", TOKEN_ISSUED_AT)
                .writeTo(output)).isInstanceOf(IllegalStateException.class).hasMessage("S3 실패");
        assertThat(new String(output.toByteArray(), StandardCharsets.ISO_8859_1)).doesNotContain("PK\u0005\u0006");
    }

    private ZipInputStream download(List<String> include) throws Exception {
        var output = new ByteArrayOutputStream();
        facade.download(2026, SemesterType.FALL, null, include, "professor", TOKEN_ISSUED_AT).writeTo(output);
        return new ZipInputStream(new ByteArrayInputStream(output.toByteArray()));
    }

    private static Map<String, byte[]> unzip(ZipInputStream zip) throws Exception {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
            entries.put(entry.getName(), zip.readAllBytes());
        }
        return entries;
    }
}
