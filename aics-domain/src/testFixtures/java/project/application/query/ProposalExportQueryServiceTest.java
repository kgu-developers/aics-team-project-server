package project.application.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.stream.LongStream;

import com.fasterxml.jackson.databind.ObjectMapper;
import kgu.developers.domain.fileobject.domain.FileObject;
import kgu.developers.domain.fileobject.domain.FileObjectRepository;
import kgu.developers.domain.project.application.query.ProposalExportQueryService;
import kgu.developers.domain.project.domain.ApprovalStatus;
import kgu.developers.domain.project.domain.Project;
import kgu.developers.domain.project.domain.ProjectRepository;
import kgu.developers.domain.project.domain.ProposalSection;
import kgu.developers.domain.project.domain.ProposalSectionRepository;
import kgu.developers.domain.project.domain.ProposalSectionType;
import kgu.developers.domain.projectApproval.domain.ProjectApproval;
import kgu.developers.domain.projectApproval.domain.ProjectApprovalRepository;
import kgu.developers.domain.team.domain.Team;
import kgu.developers.domain.team.domain.TeamRepository;
import kgu.developers.domain.teamMember.domain.TeamMember;
import kgu.developers.domain.teamMember.domain.TeamMemberRepository;
import kgu.developers.domain.user.application.query.UserQueryService;
import kgu.developers.domain.user.domain.User;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class ProposalExportQueryServiceTest {
    private final TeamRepository teams = mock(TeamRepository.class);
    private final ProjectRepository projects = mock(ProjectRepository.class);
    private final ProposalSectionRepository sections = mock(ProposalSectionRepository.class);
    private final TeamMemberRepository members = mock(TeamMemberRepository.class);
    private final ProjectApprovalRepository approvals = mock(ProjectApprovalRepository.class);
    private final UserQueryService users = mock(UserQueryService.class);
    private final FileObjectRepository files = mock(FileObjectRepository.class);
    private final ProposalExportQueryService service = new ProposalExportQueryService(
        teams, projects, sections, members, approvals, users, files);
    private final ObjectMapper mapper = new ObjectMapper();
    private final LocalDateTime now = LocalDateTime.of(2026, 12, 18, 15, 0);

    @Test
    void keepsUnwrittenTeamsAndBuildsCurrentRevisionSnapshot() throws Exception {
        given(teams.findAllBySectionId(7L)).willReturn(List.of(team(2L), team(1L)));
        Project project = project(11L, 1L);
        given(projects.findAllByTeamIdIn(List.of(1L, 2L))).willReturn(List.of(project));
        given(members.findAllByTeamIdIn(List.of(1L, 2L))).willReturn(List.of(
            member(1L, "001"), member(1L, "002")));
        given(sections.findAllByProjectIdIn(List.of(11L))).willReturn(List.of(
            ProposalSection.builder().projectId(11L).type(ProposalSectionType.DATA)
                .assigneeUserId("001").contentVersion(5).completedAt(now).build()));
        given(approvals.findAllByProjectIdIn(List.of(11L))).willReturn(List.of(
            approval("001", 3), approval("002", 2), approval("departed", 3)));
        given(users.getUsersByStudentNumbersIncludingDeleted(anyList())).willReturn(List.of(
            User.builder().studentNumber("001").name("김학생").build()));

        var result = service.getBySectionId(7L);

        assertThat(result).extracting(row -> row.teamId()).containsExactly(1L, 2L);
        assertThat(result.get(1).proposal()).isNull();
        assertThat(result).extracting(row -> row.activeProjectCount()).containsExactly(1L, 0L);
        var row = result.get(0);
        assertThat(row.kickoffRule()).isEqualTo("팀 규칙");
        assertThat(row.proposal().revision()).isEqualTo(3);
        assertThat(row.members()).hasSize(2);
        assertThat(row.members().get(0).name()).isEqualTo("김학생");
        assertThat(row.members().get(0).approvedAt()).isEqualTo(now);
        assertThat(row.members().get(1).approvedAt()).isNull();
        assertThat(row.sections()).extracting(value -> value.type()).containsExactly(ProposalSectionType.values());
        assertThat(row.sections().get(0).contentVersion()).isNull();
        assertThat(row.sections().get(1).contentVersion()).isEqualTo(5L);
        assertThat(row.sections().get(1).completedAt()).isEqualTo(now);
        ((com.fasterxml.jackson.databind.node.ObjectNode) project.getDataConfiguration().get(0)).put("name", "수정");
        assertThat(row.proposal().dataConfiguration().get(0).get("name").asText()).isEqualTo("데이터");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void duplicateActiveProjectsUseOldestInsteadOfFailing(boolean newestFirst) throws Exception {
        given(teams.findAllBySectionId(7L)).willReturn(List.of(team(1L), team(2L)));
        Project oldest = project(11L, 1L);
        Project newest = project(30L, 1L);
        Project other = project(21L, 2L);
        given(projects.findAllByTeamIdIn(List.of(1L, 2L))).willReturn(newestFirst
            ? List.of(newest, oldest, other) : List.of(oldest, newest, other));

        var result = service.getBySectionId(7L);

        assertThat(result).extracting(row -> row.proposal().id()).containsExactly(11L, 21L);
        assertThat(result).extracting(row -> row.activeProjectCount()).containsExactly(2L, 1L);
        verify(sections).findAllByProjectIdIn(List.of(11L, 21L));
        verify(approvals).findAllByProjectIdIn(List.of(11L, 21L));
    }

    @Test
    void resolvesOnlyActiveTeamOwnedImageMetadataAndStripsTemporaryUrls() throws Exception {
        given(teams.findAllBySectionId(7L)).willReturn(List.of(team(1L)));
        Project project = project(11L, 1L);
        project.updateScreenConfiguration(mapper.readTree("""
            [{"title":"화면","imageFileId":1,"imageUrl":"https://untrusted"},
             {"imageFileId":2},{"imageFileId":3},{"imageFileId":4},{"imageFileId":5}]
            """));
        given(projects.findAllByTeamIdIn(List.of(1L))).willReturn(List.of(project));
        given(members.findAllByTeamIdIn(List.of(1L))).willReturn(List.of(member(1L, "001")));
        given(files.findAllByIdAndDeletedAtIsNull(List.of(1L, 2L, 3L, 4L, 5L))).willReturn(List.of(
            image(1L, "001", "image/png"), image(2L, "another-team", "image/png"),
            image(3L, "departed", "image/png"), image(4L, "001", "text/plain")));

        var row = service.getBySectionId(7L).get(0);

        assertThat(row.images().get(1L).fileName()).isEqualTo("image1.png");
        assertThat(row.images().get(1L).status()).isEqualTo("확인됨");
        assertThat(row.images().get(1L).storageKey()).isEqualTo("private/1");
        for (long id : List.of(2L, 3L, 4L, 5L)) {
            assertThat(row.images().get(id).storageKey()).isNull();
        }
        assertThat(row.images().get(2L).fileName()).isNull();
        assertThat(row.images().get(2L).status()).isEqualTo("팀 소유권 없음");
        assertThat(row.images().get(3L).fileName()).isNull();
        assertThat(row.images().get(4L).status()).isEqualTo("지원하지 않는 이미지 형식");
        assertThat(row.images().get(5L).status()).isEqualTo("파일 없음 또는 삭제됨");
        assertThat(row.proposal().screenConfiguration().get(0).has("imageUrl")).isFalse();
        assertThat(project.getScreenConfiguration().get(0).has("imageUrl")).isTrue();
    }

    @Test
    void currentImageStopsReturningStorageKeyAfterMemberWithdrawal() {
        given(members.findAllByTeamId(1L)).willReturn(List.of(member(1L, "001")), List.of());
        given(files.findById(1L)).willReturn(Optional.of(image(1L, "001", "image/png")));

        assertThat(service.getCurrentImage(1L, 1L).storageKey()).isEqualTo("private/1");
        var withdrawn = service.getCurrentImage(1L, 1L);
        assertThat(withdrawn.storageKey()).isNull();
        assertThat(withdrawn.status()).isEqualTo("팀 소유권 없음");
    }

    @Test
    void currentImageStopsReturningStorageKeyAfterFileDeletion() {
        given(members.findAllByTeamId(1L)).willReturn(List.of(member(1L, "001")));
        given(files.findById(1L)).willReturn(Optional.of(image(1L, "001", "image/png")), Optional.empty());

        assertThat(service.getCurrentImage(1L, 1L).storageKey()).isEqualTo("private/1");
        var deleted = service.getCurrentImage(1L, 1L);
        assertThat(deleted.storageKey()).isNull();
        assertThat(deleted.status()).isEqualTo("파일 없음 또는 삭제됨");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"text/plain", "image/svg+xml"})
    void currentImageRejectsChangedOrMissingContentType(String type) {
        given(members.findAllByTeamId(1L)).willReturn(List.of(member(1L, "001")));
        given(files.findById(1L)).willReturn(Optional.of(image(1L, "001", "image/png")),
                Optional.of(image(1L, "001", type)));

        assertThat(service.getCurrentImage(1L, 1L).storageKey()).isEqualTo("private/1");
        var unsupported = service.getCurrentImage(1L, 1L);
        assertThat(unsupported.storageKey()).isNull();
        assertThat(unsupported.status()).isEqualTo("지원하지 않는 이미지 형식");
    }

    @Test
    void missingImageMimeTypeIsReportedAsUnsupportedInsteadOfFailingExport() throws Exception {
        given(teams.findAllBySectionId(7L)).willReturn(List.of(team(1L)));
        Project project = project(11L, 1L);
        project.updateScreenConfiguration(mapper.readTree("[{\"imageFileId\":1}]"));
        given(projects.findAllByTeamIdIn(List.of(1L))).willReturn(List.of(project));
        given(members.findAllByTeamIdIn(List.of(1L))).willReturn(List.of(member(1L, "001")));
        given(files.findAllByIdAndDeletedAtIsNull(List.of(1L))).willReturn(List.of(image(1L, "001", null)));

        assertThat(service.getBySectionId(7L).get(0).images().get(1L).status())
            .isEqualTo("지원하지 않는 이미지 형식");
    }

    @Test
    void exportsUnassignedSectionWhenNoUserMetadataExists() {
        given(teams.findAllBySectionId(7L)).willReturn(List.of(team(1L)));
        given(projects.findAllByTeamIdIn(List.of(1L))).willReturn(List.of(Project.builder().id(11L).teamId(1L).build()));
        given(sections.findAllByProjectIdIn(List.of(11L))).willReturn(List.of(
            ProposalSection.builder().projectId(11L).type(ProposalSectionType.TOPIC).build()));
        assertThat(service.getBySectionId(7L).get(0).sections().get(0).assigneeName()).isNull();
    }

    @Test
    void preservesKickoffAndMembersWhenNoProjectExists() {
        given(teams.findAllBySectionId(7L)).willReturn(List.of(team(1L)));
        given(projects.findAllByTeamIdIn(List.of(1L))).willReturn(List.of());
        given(members.findAllByTeamIdIn(List.of(1L))).willReturn(List.of(member(1L, "001")));
        given(users.getUsersByStudentNumbersIncludingDeleted(List.of("001"))).willReturn(List.of(
            User.builder().studentNumber("001").name("김학생").build()));

        var row = service.getBySectionId(7L).get(0);

        assertThat(row.proposal()).isNull();
        assertThat(row.kickoffRule()).isEqualTo("팀 규칙");
        assertThat(row.meetingSchedule()).isEqualTo("월요일");
        assertThat(row.members()).hasSize(1);
        assertThat(row.members().get(0).userId()).isEqualTo("001");
        assertThat(row.members().get(0).name()).isEqualTo("김학생");
        assertThat(row.members().get(0).role()).isEqualTo("개발");
        assertThat(row.members().get(0).approvedAt()).isNull();
        assertThat(row.sections()).isEmpty();
        verifyNoInteractions(sections, approvals, files);
    }

    @Test
    void emptySectionDoesNotQueryRelatedData() {
        given(teams.findAllBySectionId(7L)).willReturn(List.of());
        assertThat(service.getBySectionId(7L)).isEmpty();
        verifyNoInteractions(projects, sections, members, approvals, users, files);
    }

    @Test
    void batchesMoreThanOneHundredTeamsWithoutLosingOrDuplicatingRows() {
        given(teams.findAllBySectionId(7L)).willReturn(LongStream.rangeClosed(1, 205).mapToObj(this::team).toList());
        given(projects.findAllByTeamIdIn(anyList())).willAnswer(invocation -> {
            List<Long> ids = invocation.getArgument(0);
            assertThat(ids).hasSizeLessThanOrEqualTo(100);
            return ids.stream().map(id -> Project.builder().id(id + 1000).teamId(id).build()).toList();
        });
        var result = service.getBySectionId(7L);
        assertThat(result).hasSize(205);
        assertThat(result).extracting(row -> row.proposal().id())
            .containsExactlyElementsOf(LongStream.rangeClosed(1001, 1205).boxed().toList());
    }

    private Team team(Long id) {
        return Team.builder().id(id).sectionId(7L).name("팀" + id)
            .kickoffRule("팀 규칙").meetingSchedule("월요일").build();
    }

    private Project project(Long id, Long teamId) throws Exception {
        return Project.builder().id(id).teamId(teamId).title("제목").description("설명").goal("목표")
            .dataConfiguration(mapper.readTree("[{\"name\":\"데이터\"}]"))
            .screenConfiguration(mapper.createArrayNode()).approvalStatus(ApprovalStatus.REVISION_REQUESTED)
            .proposalRevision(3).build();
    }

    private TeamMember member(Long teamId, String userId) {
        return TeamMember.builder().teamId(teamId).userId(userId).projectRole("개발").build();
    }

    private ProjectApproval approval(String userId, long revision) {
        return ProjectApproval.builder().projectId(11L).userId(userId).proposalRevision(revision).approvedAt(now).build();
    }

    private FileObject image(Long id, String userId, String type) {
        return FileObject.builder().id(id).uploadedBy(userId).fileName("image" + id + ".png")
            .contentType(type).storageKey("private/" + id).build();
    }
}
