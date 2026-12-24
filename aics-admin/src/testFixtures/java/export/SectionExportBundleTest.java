package export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verifyNoInteractions;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.zip.ZipInputStream;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.data.domain.Page;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.PlatformTransactionManager;

import kgu.developers.admin.export.application.AuditLogExportSheetProvider;
import kgu.developers.admin.export.application.ExportSheetProvider;
import kgu.developers.admin.export.application.GradeExportProvider;
import kgu.developers.admin.export.application.MidReportExportProvider;
import kgu.developers.admin.export.application.MilestoneExportSheetProvider;
import kgu.developers.admin.export.application.PeerEvaluationExportSheetProvider;
import kgu.developers.admin.export.application.PresentationEvaluationExportProvider;
import kgu.developers.admin.export.application.RequiredArtifactExportSheetProvider;
import kgu.developers.admin.export.application.SectionExportFacade;
import kgu.developers.admin.proposal.application.ProposalExportSheetProvider;
import kgu.developers.domain.auditLog.application.query.AuditLogQueryService;
import kgu.developers.domain.auth.domain.LoginRole;
import kgu.developers.domain.course.domain.Course;
import kgu.developers.domain.course.domain.SemesterType;
import kgu.developers.domain.evaluation.application.query.PeerEvaluationExportData;
import kgu.developers.domain.evaluation.application.query.PeerEvaluationExportQueryService;
import kgu.developers.domain.feedback.application.query.RequiredArtifactQueryService;
import kgu.developers.domain.feedback.domain.RequiredArtifact;
import kgu.developers.domain.feedback.domain.RequiredArtifactType;
import kgu.developers.domain.fileobject.domain.FileStorage;
import kgu.developers.domain.milestone.application.query.MilestoneQueryService;
import kgu.developers.domain.milestone.domain.Milestone;
import kgu.developers.domain.milestone.domain.MilestoneSchedule;
import kgu.developers.domain.milestone.domain.MilestoneStatus;
import kgu.developers.domain.milestone.domain.MilestoneType;
import kgu.developers.domain.project.application.query.ProposalExportQueryService;
import kgu.developers.domain.section.application.query.SectionQueryService;
import kgu.developers.domain.section.domain.Section;
import kgu.developers.domain.section.domain.SectionDetail;
import kgu.developers.domain.user.application.query.UserQueryService;
import kgu.developers.domain.user.domain.User;
import kgu.developers.globalutils.jwt.TokenRevocationStore;
import mock.repository.FakeRequiredArtifactRepository;

class SectionExportBundleTest {
    private static final LocalDateTime DUE = LocalDateTime.of(2026, 12, 10, 13, 0);
    private final TokenRevocationStore revocations = mock();
    private final SectionQueryService sections = mock();
    private final AuditLogQueryService audit = mock();
    private final PeerEvaluationExportQueryService peer = mock();
    private final FileStorage storage = mock();
    private final MilestoneQueryService milestones = mock();
    private final FakeRequiredArtifactRepository artifacts = new FakeRequiredArtifactRepository();
    private final List<ExportSheetProvider> providers = List.of(
            new MilestoneExportSheetProvider(milestones),
            new RequiredArtifactExportSheetProvider(milestones, new RequiredArtifactQueryService(artifacts)),
            new AuditLogExportSheetProvider(audit),
            new MidReportExportProvider(mock(), mock(), mock(), mock(), mock(), storage),
            new GradeExportProvider(mock(), mock()),
            new PeerEvaluationExportSheetProvider(peer),
            new PresentationEvaluationExportProvider(mock(), mock(), mock(), mock(), mock(), mock(), mock()));

    @BeforeEach
    void setup() {
        Section section = mock();
        given(section.getId()).willReturn(7L);
        given(section.getName()).willReturn("테스트");
        var course = Course.builder().year(2026).semester(SemesterType.FALL).build();
        given(sections.getSectionsByProfessorId("professor", null, 2026, SemesterType.FALL))
                .willReturn(List.of(new SectionDetail(section, course, null)));
    }

    @Test
    void omittedIncludeCombinesAllSevenProvidersInOneWorkbook() throws Exception {
        given(audit.getSectionActivities(eq(7L), any())).willReturn(Page.empty());
        given(peer.getBySectionId(7L)).willReturn(new PeerEvaluationExportData(
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of()));
        try (var workbook = download(null)) {
            assertThat(workbook).extracting(sheet -> sheet.getSheetName()).containsExactlyInAnyOrder(
                    "감사 로그", "마일스톤", "필수 산출물", "중간보고서", "성적", "팀 발표평가 항목", "교수 발표평가", "학생 발표평가",
                    "상호평가양식", "상호평가질문", "상호평가응답", "상호평가답변", "상호평가제출", "상호평가팀원답변");
        }
    }

    @Test
    void emptySelectionIncludesProposalAndAllSevenAssessmentProviders() throws Exception {
        ProposalExportQueryService proposals = mock();
        given(proposals.getBySectionId(7L)).willReturn(List.of());
        given(audit.getSectionActivities(eq(7L), any())).willReturn(Page.empty());
        given(peer.getBySectionId(7L)).willReturn(new PeerEvaluationExportData(
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of()));
        try (var workbook = download(List.of(), new ProposalExportSheetProvider(proposals, storage))) {
            assertThat(workbook).extracting(sheet -> sheet.getSheetName()).containsExactlyInAnyOrder(
                    "제안서목록", "제안서본문", "제안서데이터", "제안서화면", "제안서링크", "제안서작성현황", "제안서팀원동의",
                    "감사 로그", "마일스톤", "필수 산출물", "중간보고서", "성적", "팀 발표평가 항목", "교수 발표평가", "학생 발표평가",
                    "상호평가양식", "상호평가질문", "상호평가응답", "상호평가답변", "상호평가제출", "상호평가팀원답변");
        }
        verify(proposals, times(2)).getBySectionId(7L);
    }

    @Test
    void revokedTokenStopsExportBeforeAnySelectedDataIsRead() {
        given(revocations.isRevoked("professor", 1000L)).willReturn(true);
        assertThatThrownBy(() -> download(null)).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(audit, peer, milestones, storage);
    }

    @Test
    void explicitSelectionSkipsUnrelatedProvidersAndFiles() throws Exception {
        try (var workbook = download(List.of("grade", "milestone"))) {
            assertThat(workbook).extracting(sheet -> sheet.getSheetName()).containsExactly("성적", "마일스톤");
        }
        verifyNoInteractions(audit, peer, storage);
    }

    @Test
    void exportsIndependentEvaluationScheduleAndOnlyActiveArtifactsInSection() throws Exception {
        var schedule = new MilestoneSchedule(DUE.minusDays(1), DUE, null, null,
                DUE.minusHours(1), DUE.plusHours(1), true);
        given(milestones.getMilestones(7L, null)).willReturn(List.of(Milestone.restore(
                15L, 7L, "기말 발표", "설명", 15, MilestoneStatus.PUBLISHED, schedule,
                MilestoneType.PRESENTATION, true)));
        artifacts.save(artifact(1L, 15L, "발표자료", null));
        artifacts.save(artifact(2L, 15L, "삭제됨", DUE));
        artifacts.save(artifact(3L, 16L, "다른 분반", null));
        try (var workbook = download(List.of("milestone", "requiredArtifact"))) {
            assertThat(workbook.getNumberOfSheets()).isEqualTo(2);
            var milestone = workbook.getSheet("마일스톤").getRow(1);
            assertThat(milestone.getCell(9).getStringCellValue()).isEqualTo("2026-12-10 12:00");
            assertThat(milestone.getCell(11).getStringCellValue()).isEqualTo("예");
            assertThat(milestone.getCell(12).getStringCellValue()).isEqualTo("예");
            var sheet = workbook.getSheet("필수 산출물");
            assertThat(sheet.getLastRowNum()).isEqualTo(1);
            assertThat(sheet.getRow(1).getCell(4).getStringCellValue()).isEqualTo("발표자료");
            assertThat(sheet.getRow(1).getCell(8).getNumericCellValue()).isEqualTo(20);
        }
    }

    @Test
    void selectedSheetHasHeadersEvenWithoutMilestones() throws Exception {
        try (var workbook = download(List.of("requiredArtifact"))) {
            assertThat(workbook.getNumberOfSheets()).isEqualTo(1);
            assertThat(workbook.getSheet("필수 산출물").getLastRowNum()).isZero();
        }
    }

    private RequiredArtifact artifact(Long id, Long milestoneId, String label, LocalDateTime deletedAt) {
        return RequiredArtifact.restore(id, milestoneId, RequiredArtifactType.FILE, label, true,
                "pdf", 20, null, null, deletedAt);
    }

    private XSSFWorkbook download(List<String> include, ExportSheetProvider... extraProviders) throws Exception {
        var output = new ByteArrayOutputStream();
        try (var context = new AnnotationConfigApplicationContext()) {
            UserQueryService users = mock();
            User professor = mock();
            given(users.getUserByStudentNumber("professor")).willReturn(professor);
            given(users.getUserRole(professor)).willReturn(LoginRole.ADMIN);
            context.registerBean(UserQueryService.class, () -> users);
            context.registerBean(TokenRevocationStore.class, () -> revocations);
            context.registerBean(SectionQueryService.class, () -> sections);
            context.registerBean(Clock.class, Clock::systemUTC);
            context.registerBean(PlatformTransactionManager.class, () -> mock(PlatformTransactionManager.class));
            providers.forEach(provider -> context.registerBean(provider.key(), ExportSheetProvider.class, () -> provider));
            for (var provider : extraProviders) {
                context.registerBean(provider.key(), ExportSheetProvider.class, () -> provider);
            }
            context.register(SectionExportFacade.class);
            context.refresh();
            context.getBean(SectionExportFacade.class)
                    .download(2026, SemesterType.FALL, List.of(7L), include, "professor", 1000L).writeTo(output);
        }
        try (var zip = new ZipInputStream(new ByteArrayInputStream(output.toByteArray()))) {
            var entries = new LinkedHashSet<String>();
            byte[] workbook = null;
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                assertThat(entries.add(entry.getName())).isTrue();
                if (entry.getName().endsWith("/분반07/분반07_학기결과.xlsx")) {
                    workbook = zip.readAllBytes();
                }
            }
            String root = SectionExportFacade.archiveName(2026, SemesterType.FALL) + "/";
            assertThat(entries).containsExactly(root + "분반07/분반07_학기결과.xlsx",
                    root + "분반07/제출원본/", root + "README.txt");
            assertThat(workbook).isNotNull();
            return new XSSFWorkbook(new ByteArrayInputStream(workbook));
        }
    }
}
