package submission.application.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import kgu.developers.domain.feedback.domain.RequiredArtifact;
import kgu.developers.domain.feedback.domain.RequiredArtifactType;
import kgu.developers.domain.fileobject.domain.FileObject;
import kgu.developers.domain.milestone.domain.Milestone;
import kgu.developers.domain.milestone.domain.MilestoneRepository;
import kgu.developers.domain.milestone.domain.MilestoneSchedule;
import kgu.developers.domain.milestone.domain.MilestoneStatus;
import kgu.developers.domain.milestone.domain.MilestoneType;
import kgu.developers.domain.submission.application.query.SubmissionExportData;
import kgu.developers.domain.submission.application.query.SubmissionExportQueryService;
import kgu.developers.domain.submission.domain.ArtifactType;
import kgu.developers.domain.submission.domain.Submission;
import kgu.developers.domain.submission.domain.SubmissionArtifact;
import kgu.developers.domain.submission.domain.SubmissionMemberConfirmation;
import kgu.developers.domain.submission.domain.SubmissionStatus;
import kgu.developers.domain.submission.domain.SubmissionVersion;
import kgu.developers.domain.team.domain.Status;
import kgu.developers.domain.team.domain.Team;
import kgu.developers.domain.teamMember.domain.TeamMember;
import kgu.developers.domain.user.domain.User;
import kgu.developers.domain.user.domain.UserGlobalRole;
import mock.repository.FakeFileObjectRepository;
import mock.repository.FakeRequiredArtifactRepository;
import mock.repository.FakeSubmissionArtifactRepository;
import mock.repository.FakeSubmissionMemberConfirmationRepository;
import mock.repository.FakeSubmissionRepository;
import mock.repository.FakeSubmissionVersionRepository;
import mock.repository.FakeTeamMemberRepository;
import mock.repository.FakeTeamRepository;
import mock.repository.FakeUserRepository;

class SubmissionExportQueryServiceTest {

    private static final Long SECTION_ID = 1L;
    private static final Long OTHER_SECTION_ID = 2L;
    private static final Long FINAL_REPORT_ID = 12L;
    private static final Long PRESENTATION_ID = 13L;
    private static final LocalDateTime FINAL_DUE = LocalDateTime.of(2026, 11, 19, 23, 59);

    private MilestoneRepository milestoneRepository;
    private FakeTeamRepository teamRepository;
    private FakeTeamMemberRepository teamMemberRepository;
    private FakeSubmissionRepository submissionRepository;
    private FakeSubmissionVersionRepository submissionVersionRepository;
    private FakeSubmissionArtifactRepository submissionArtifactRepository;
    private FakeSubmissionMemberConfirmationRepository confirmationRepository;
    private FakeRequiredArtifactRepository requiredArtifactRepository;
    private FakeFileObjectRepository fileObjectRepository;
    private SubmissionExportQueryService queryService;
    private Long teamId;

    @BeforeEach
    void setUp() {
        milestoneRepository = mock(MilestoneRepository.class);
        teamRepository = new FakeTeamRepository();
        teamMemberRepository = new FakeTeamMemberRepository();
        submissionRepository = new FakeSubmissionRepository();
        submissionVersionRepository = new FakeSubmissionVersionRepository();
        submissionArtifactRepository = new FakeSubmissionArtifactRepository();
        confirmationRepository = new FakeSubmissionMemberConfirmationRepository();
        requiredArtifactRepository = new FakeRequiredArtifactRepository();
        fileObjectRepository = new FakeFileObjectRepository();

        FakeUserRepository userRepository = new FakeUserRepository();
        userRepository.save(User.create(
                "20261234", "a@kyonggi.ac.kr", "김철수", "pw", UserGlobalRole.USER, "010-0000-0001"));
        userRepository.save(User.create(
                "20261235", "b@kyonggi.ac.kr", "이영희", "pw", UserGlobalRole.USER, "010-0000-0002"));

        queryService = new SubmissionExportQueryService(
                milestoneRepository, teamRepository, teamMemberRepository, submissionRepository,
                submissionVersionRepository, submissionArtifactRepository, confirmationRepository,
                requiredArtifactRepository, fileObjectRepository, userRepository);

        teamId = teamRepository.save(Team.builder()
                .sectionId(SECTION_ID).name("1팀").status(Status.CONFIRMED).build()).getId();
        teamMemberRepository.save(TeamMember.create(teamId, "20261235", false, "개발"));
        teamMemberRepository.save(TeamMember.create(teamId, "20261234", true, "팀장"));

        given(milestoneRepository.findAllBySectionIdOrderByWeekNumber(SECTION_ID)).willReturn(List.of(
                milestone(10L, MilestoneType.PROPOSAL, "제안서", FINAL_DUE, MilestoneStatus.PUBLISHED),
                milestone(11L, MilestoneType.MID_REPORT, "중간점검", FINAL_DUE, MilestoneStatus.PUBLISHED),
                milestone(FINAL_REPORT_ID, MilestoneType.FINAL_REPORT, "최종 보고서", FINAL_DUE,
                        MilestoneStatus.PUBLISHED),
                milestone(PRESENTATION_ID, MilestoneType.PRESENTATION, "발표 자료",
                        LocalDateTime.of(2026, 12, 1, 23, 59), MilestoneStatus.PUBLISHED),
                milestone(14L, MilestoneType.PRESENTATION, "임시 발표", FINAL_DUE, MilestoneStatus.DRAFT)));
    }

    @Test
    @DisplayName("파일 제출 단계(최종 보고서·발표 자료)만 내보내고 제안서·중간점검·임시 저장 단계는 뺀다")
    void getSubmissionExport_OnlyFileSubmissionMilestones() {
        SubmissionExportData data = queryService.getSubmissionExport(SECTION_ID);

        assertThat(data.submissions()).extracting(SubmissionExportData.SubmissionRow::milestoneTitle)
                .containsExactly("최종 보고서", "발표 자료");
    }

    @Test
    @DisplayName("아직 제출하지 않은 팀도 미제출 줄로 나와 누락을 볼 수 있다")
    void getSubmissionExport_ListsTeamWithoutSubmission() {
        SubmissionExportData.SubmissionRow row = queryService.getSubmissionExport(SECTION_ID).submissions().get(0);

        assertThat(row.teamName()).isEqualTo("1팀");
        assertThat(row.status()).isEqualTo(SubmissionStatus.NOT_SUBMITTED);
        assertThat(row.currentVersion()).isNull();
        assertThat(row.firstSubmittedAt()).isNull();
        assertThat(row.late()).isNull();
        assertThat(row.fileCount()).isZero();
        assertThat(row.members()).extracting(member -> member.studentNumber() + " " + member.displayName())
                .containsExactly("20261234 김철수", "20261235 이영희");
    }

    @Test
    @DisplayName("파일은 최신 버전만 내보내고 삭제된 파일은 뺀다. 이력은 모든 버전이 남는다")
    void getSubmissionExport_ExportsLatestVersionFilesOnly() {
        Submission submission = submission(teamId, FINAL_REPORT_ID, SubmissionStatus.SUBMITTED, 2);
        SubmissionVersion first = version(submission.getId(), 1, LocalDateTime.of(2026, 11, 18, 9, 0));
        SubmissionVersion latest = version(submission.getId(), 2, LocalDateTime.of(2026, 11, 20, 9, 0));
        submissionArtifactRepository.saveAll(List.of(
                SubmissionArtifact.file(first.getId(), null, file("draft.pdf", 500L, false)),
                SubmissionArtifact.file(latest.getId(), null, file("report.pdf", 1_000L, false)),
                SubmissionArtifact.file(latest.getId(), null, file("deleted.pdf", 7_000L, true))));

        SubmissionExportData data = queryService.getSubmissionExport(SECTION_ID);

        assertThat(data.files()).extracting(SubmissionExportData.FileRow::fileName).containsExactly("report.pdf");
        assertThat(data.files().get(0).teamName()).isEqualTo("1팀");
        assertThat(data.files().get(0).milestoneTitle()).isEqualTo("최종 보고서");
        assertThat(data.versions()).extracting(SubmissionExportData.VersionRow::version).containsExactly(1, 2);
        SubmissionExportData.SubmissionRow row = data.submissions().get(0);
        assertThat(row.fileCount()).isEqualTo(1);
        assertThat(row.totalFileSize()).isEqualTo(1_000L);
        assertThat(row.currentVersion()).isEqualTo(2);
    }

    @Test
    @DisplayName("현재 버전의 제출 이력이 없으면 이전 버전 파일을 최신으로 내보내지 않고 유의사항에 적는다")
    void getSubmissionExport_ExcludesFilesWhenCurrentVersionHistoryMissing() {
        Submission submission = submission(teamId, FINAL_REPORT_ID, SubmissionStatus.SUBMITTED, 3);
        SubmissionVersion second = version(submission.getId(), 2, LocalDateTime.of(2026, 11, 20, 9, 0));
        submissionArtifactRepository.saveAll(List.of(
                SubmissionArtifact.file(second.getId(), null, file("old.pdf", 500L, false))));

        SubmissionExportData data = queryService.getSubmissionExport(SECTION_ID);

        assertThat(data.files()).isEmpty();
        assertThat(data.artifacts()).isEmpty();
        assertThat(data.versions()).extracting(SubmissionExportData.VersionRow::version).containsExactly(2);
        SubmissionExportData.SubmissionRow row = data.submissions().get(0);
        assertThat(row.currentVersion()).isEqualTo(3);
        assertThat(row.fileCount()).isZero();
        assertThat(row.note()).isEqualTo("현재 버전 3의 제출 이력이 없어 파일을 제외함");
    }

    @Test
    @DisplayName("같은 팀·단계에 제출 건이 여럿이면 ID가 가장 작은 건만 내보내고 중복을 유의사항에 적는다")
    void getSubmissionExport_KeepsLowestIdAndNotesDuplicates() {
        Submission first = submission(teamId, FINAL_REPORT_ID, SubmissionStatus.SUBMITTED, 1);
        Submission duplicate = submission(teamId, FINAL_REPORT_ID, SubmissionStatus.SUBMITTED, 1);
        SubmissionVersion firstVersion = version(first.getId(), 1, LocalDateTime.of(2026, 11, 18, 9, 0));
        SubmissionVersion duplicateVersion = version(duplicate.getId(), 1, LocalDateTime.of(2026, 11, 19, 9, 0));
        submissionArtifactRepository.saveAll(List.of(
                SubmissionArtifact.file(firstVersion.getId(), null, file("first.pdf", 100L, false)),
                SubmissionArtifact.file(duplicateVersion.getId(), null, file("duplicate.pdf", 200L, false))));

        SubmissionExportData data = queryService.getSubmissionExport(SECTION_ID);

        assertThat(data.files()).extracting(SubmissionExportData.FileRow::fileName).containsExactly("first.pdf");
        assertThat(data.submissions().get(0).note()).isEqualTo(
                "같은 팀·단계에 제출 건이 2건이라 ID " + first.getId() + "만 내보냄(나머지 1건 제외)");
    }

    @Test
    @DisplayName("문제가 없는 제출 건에는 유의사항이 없다")
    void getSubmissionExport_NoNoteWhenConsistent() {
        Submission submission = submission(teamId, FINAL_REPORT_ID, SubmissionStatus.SUBMITTED, 1);
        version(submission.getId(), 1, LocalDateTime.of(2026, 11, 18, 9, 0));

        assertThat(queryService.getSubmissionExport(SECTION_ID).submissions())
                .allSatisfy(row -> assertThat(row.note()).isNull());
    }

    @Test
    @DisplayName("아직 제출한 적 없는 제출 건(버전 0)은 이력이 없어도 정상이라 유의사항이 없다")
    void getSubmissionExport_NoNoteForNeverSubmitted() {
        submission(teamId, FINAL_REPORT_ID, SubmissionStatus.NOT_SUBMITTED, 0);

        SubmissionExportData.SubmissionRow row = queryService.getSubmissionExport(SECTION_ID).submissions().get(0);

        assertThat(row.note()).isNull();
        assertThat(row.currentVersion()).isNull();
    }

    @Test
    @DisplayName("지각 여부는 현재 마감이 아니라 제출할 때 저장한 값을 쓴다(제출 현황은 첫 제출 기준)")
    void getSubmissionExport_UsesStoredLateFlag() {
        Submission submission = submission(teamId, FINAL_REPORT_ID, SubmissionStatus.SUBMITTED, 2);
        // 마감이 나중에 바뀐 상황: 저장된 값이 지금 마감과 비교한 결과와 반대다.
        version(submission.getId(), 1, FINAL_DUE.minusHours(2), true);
        version(submission.getId(), 2, FINAL_DUE.plusDays(1), false);

        SubmissionExportData data = queryService.getSubmissionExport(SECTION_ID);

        assertThat(data.submissions().get(0).late()).isTrue();
        assertThat(data.versions()).extracting(SubmissionExportData.VersionRow::late).containsExactly(true, false);
    }

    @Test
    @DisplayName("제출자·팀원 확인은 학번과 이름으로, 탈퇴해 이름이 없는 사용자는 대체 문구로 나온다")
    void getSubmissionExport_ResolvesNamesIncludingMissingUsers() {
        Submission submission = submission(teamId, FINAL_REPORT_ID, SubmissionStatus.SUBMITTED, 1);
        version(submission.getId(), 1, FINAL_DUE.minusHours(1));
        confirmationRepository.save(SubmissionMemberConfirmation.builder()
                .submissionId(submission.getId()).userId("20261235").version(1)
                .confirmedAt(FINAL_DUE.minusMinutes(30)).build());
        confirmationRepository.save(SubmissionMemberConfirmation.builder()
                .submissionId(submission.getId()).userId("20269999").version(1)
                .confirmedAt(FINAL_DUE.minusMinutes(20)).build());

        SubmissionExportData data = queryService.getSubmissionExport(SECTION_ID);

        assertThat(data.versions().get(0).submitter().displayName()).isEqualTo("김철수");
        assertThat(data.confirmations())
                .extracting(row -> row.member().studentNumber() + " " + row.member().displayName())
                .containsExactly("20261235 이영희", "20269999 (탈퇴한 사용자)");
    }

    @Test
    @DisplayName("링크·텍스트 산출물은 값 그대로, 파일은 이름과 용량으로 적고 요구 산출물 이름을 붙인다")
    void getSubmissionExport_DescribesArtifactsWithRequirementLabel() {
        Long requiredId = requiredArtifactRepository.save(RequiredArtifact.create(
                FINAL_REPORT_ID, RequiredArtifactType.LINK, "발표 영상", true, null, null)).getId();
        Submission submission = submission(teamId, FINAL_REPORT_ID, SubmissionStatus.SUBMITTED, 1);
        SubmissionVersion version = version(submission.getId(), 1, FINAL_DUE.minusHours(1));
        submissionArtifactRepository.saveAll(List.of(
                SubmissionArtifact.link(version.getId(), requiredId, "https://youtu.be/abc"),
                SubmissionArtifact.text(version.getId(), null, "추가 설명"),
                SubmissionArtifact.file(version.getId(), null, file("report.pdf", 1_000L, false))));

        SubmissionExportData data = queryService.getSubmissionExport(SECTION_ID);

        assertThat(data.artifacts()).extracting(
                SubmissionExportData.ArtifactRow::type,
                SubmissionExportData.ArtifactRow::requirementLabel,
                SubmissionExportData.ArtifactRow::value,
                SubmissionExportData.ArtifactRow::fileName)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(ArtifactType.LINK, "발표 영상", "https://youtu.be/abc", null),
                        org.assertj.core.groups.Tuple.tuple(ArtifactType.TEXT, null, "추가 설명", null),
                        org.assertj.core.groups.Tuple.tuple(ArtifactType.FILE, null, null, "report.pdf"));
        assertThat(data.files()).hasSize(1);
    }

    @Test
    @DisplayName("팀은 앞자리 숫자 순으로 정렬한다(10팀이 2팀보다 뒤)")
    void getSubmissionExport_SortsTeamsByLeadingNumber() {
        teamRepository.save(Team.builder().sectionId(SECTION_ID).name("10팀").status(Status.CONFIRMED).build());
        teamRepository.save(Team.builder().sectionId(SECTION_ID).name("2팀").status(Status.CONFIRMED).build());

        SubmissionExportData data = queryService.getSubmissionExport(SECTION_ID);

        assertThat(data.submissions()).extracting(SubmissionExportData.SubmissionRow::teamName)
                .containsExactly("1팀", "1팀", "2팀", "2팀", "10팀", "10팀");
    }

    @Test
    @DisplayName("다른 분반 팀의 제출은 섞이지 않는다")
    void getSubmissionExport_ExcludesOtherSectionTeams() {
        Long otherTeamId = teamRepository.save(Team.builder()
                .sectionId(OTHER_SECTION_ID).name("외부팀").status(Status.CONFIRMED).build()).getId();
        Submission other = submission(otherTeamId, FINAL_REPORT_ID, SubmissionStatus.SUBMITTED, 1);
        SubmissionVersion otherVersion = version(other.getId(), 1, FINAL_DUE.minusHours(1));
        submissionArtifactRepository.saveAll(List.of(
                SubmissionArtifact.file(otherVersion.getId(), null, file("secret.pdf", 10L, false))));

        SubmissionExportData data = queryService.getSubmissionExport(SECTION_ID);

        assertThat(data.submissions()).extracting(SubmissionExportData.SubmissionRow::teamName)
                .doesNotContain("외부팀");
        assertThat(data.files()).isEmpty();
        assertThat(data.versions()).isEmpty();
    }

    @Test
    @DisplayName("팀이 없거나 내보낼 단계가 없으면 빈 결과를 돌려준다")
    void getSubmissionExport_EmptyWhenNoTeamsOrMilestones() {
        assertThat(queryService.getSubmissionExport(99L)).isEqualTo(SubmissionExportData.EMPTY);
    }

    private Milestone milestone(
            Long id, MilestoneType type, String title, LocalDateTime dueAt, MilestoneStatus status) {
        return Milestone.restore(id, SECTION_ID, title, null, 2, status,
                new MilestoneSchedule(null, dueAt, null, null, null, null), type);
    }

    private Submission submission(Long team, Long milestoneId, SubmissionStatus status, int currentVersion) {
        return submissionRepository.save(Submission.builder()
                .teamId(team).milestoneId(milestoneId).status(status).currentVersion(currentVersion).build());
    }

    private SubmissionVersion version(Long submissionId, int version, LocalDateTime submittedAt) {
        return version(submissionId, version, submittedAt, false);
    }

    private SubmissionVersion version(Long submissionId, int version, LocalDateTime submittedAt, boolean late) {
        return submissionVersionRepository.save(SubmissionVersion.builder()
                .submissionId(submissionId).version(version).submittedBy("20261234").submittedAt(submittedAt)
                .late(late).build());
    }

    private Long file(String fileName, long size, boolean deleted) {
        FileObject saved = fileObjectRepository.save(FileObject.builder()
                .uploadedBy("20261234").storageKey("key/" + fileName).fileName(fileName)
                .contentType("application/pdf").size(size)
                .deletedAt(deleted ? LocalDateTime.of(2026, 11, 19, 21, 0) : null)
                .build());
        return saved.getId();
    }
}
