package meetingrecord.application.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import kgu.developers.domain.meetingrecord.application.query.MeetingExportData;
import kgu.developers.domain.meetingrecord.application.query.MeetingExportQueryService;
import kgu.developers.domain.meetingrecord.domain.MeetingAction;
import kgu.developers.domain.meetingrecord.domain.MeetingActionStatus;
import kgu.developers.domain.meetingrecord.domain.MeetingParticipant;
import kgu.developers.domain.meetingrecord.domain.MeetingPhase;
import kgu.developers.domain.meetingrecord.domain.MeetingRecord;
import kgu.developers.domain.meetingrecord.domain.MeetingRecordEditLog;
import kgu.developers.domain.milestone.domain.Milestone;
import kgu.developers.domain.milestone.domain.MilestoneRepository;
import kgu.developers.domain.milestone.domain.MilestoneSchedule;
import kgu.developers.domain.milestone.domain.MilestoneStatus;
import kgu.developers.domain.milestone.domain.MilestoneType;
import kgu.developers.domain.team.domain.Status;
import kgu.developers.domain.team.domain.Team;
import kgu.developers.domain.user.domain.User;
import kgu.developers.domain.user.domain.UserGlobalRole;
import mock.repository.FakeMeetingActionRepository;
import mock.repository.FakeMeetingRecordEditLogRepository;
import mock.repository.FakeMeetingRecordRepository;
import mock.repository.FakeTeamRepository;
import mock.repository.FakeUserRepository;

class MeetingExportQueryServiceTest {

    private static final Long SECTION_ID = 1L;
    private static final Long OTHER_SECTION_ID = 2L;
    private static final LocalDateTime MEETING_AT = LocalDateTime.of(2026, 11, 10, 14, 0);

    private FakeTeamRepository teamRepository;
    private FakeMeetingRecordRepository recordRepository;
    private FakeMeetingActionRepository actionRepository;
    private FakeMeetingRecordEditLogRepository editLogRepository;
    private MeetingExportQueryService queryService;
    private Long teamId;

    @BeforeEach
    void setUp() {
        teamRepository = new FakeTeamRepository();
        recordRepository = new FakeMeetingRecordRepository();
        actionRepository = new FakeMeetingActionRepository(recordRepository);
        editLogRepository = new FakeMeetingRecordEditLogRepository();
        MilestoneRepository milestoneRepository = mock(MilestoneRepository.class);
        FakeUserRepository userRepository = new FakeUserRepository();
        userRepository.save(User.create(
                "20261234", "a@kyonggi.ac.kr", "김철수", "pw", UserGlobalRole.USER, "010-0000-0001"));
        userRepository.save(User.create(
                "20261235", "b@kyonggi.ac.kr", "이영희", "pw", UserGlobalRole.USER, "010-0000-0002"));

        queryService = new MeetingExportQueryService(
                teamRepository, recordRepository, actionRepository, editLogRepository,
                milestoneRepository, userRepository);

        teamId = team(SECTION_ID, "1팀");
        given(milestoneRepository.findAllBySectionIdOrderByWeekNumber(SECTION_ID)).willReturn(List.of(
                Milestone.restore(10L, SECTION_ID, "제안서 제출", null, 1, MilestoneStatus.PUBLISHED,
                        new MilestoneSchedule(null, MEETING_AT, null, null, null, null), MilestoneType.PROPOSAL)));
    }

    @Test
    @DisplayName("회의록은 팀명·제목·작성자·참석자·연결 단계·본문과 함께 나온다")
    void getMeetingExport_ListsRecordWithDetails() {
        MeetingRecord record = record(teamId, "1차 회의", MEETING_AT, "본문 내용", List.of(10L, 99L));

        MeetingExportData data = queryService.getMeetingExport(SECTION_ID);

        assertThat(data.records()).hasSize(1);
        MeetingExportData.RecordRow row = data.records().get(0);
        assertThat(row.teamName()).isEqualTo("1팀");
        assertThat(row.title()).isEqualTo("1차 회의");
        assertThat(row.phase()).isEqualTo(MeetingPhase.PROPOSAL);
        assertThat(row.location()).isEqualTo("스터디룸");
        assertThat(row.content()).isEqualTo("본문 내용");
        assertThat(row.author().studentNumber()).isEqualTo("20261234");
        assertThat(row.author().displayName()).isEqualTo("김철수");
        assertThat(row.participants()).extracting(member -> member.studentNumber() + " " + member.displayName())
                .containsExactly("20261234 김철수", "20261235 이영희");
        assertThat(row.milestoneTitles()).containsExactly("제안서 제출", "(삭제된 단계)");
        assertThat(record.getId()).isNotNull();
    }

    @Test
    @DisplayName("액션플랜은 어느 회의록의 것인지와 담당자·상태·마감을 함께 적고, 담당자가 없으면 비운다")
    void getMeetingExport_ListsActionsWithMeetingTitle() {
        MeetingRecord record = record(teamId, "1차 회의", MEETING_AT, "본문", List.of());
        actionRepository.save(MeetingAction.builder()
                .meetingRecordId(record.getId()).assigneeId("20261235").content("API 정리")
                .status(MeetingActionStatus.IN_PROGRESS).dueAt(MEETING_AT.plusDays(3)).build());
        actionRepository.save(MeetingAction.builder()
                .meetingRecordId(record.getId()).assigneeId(null).content("담당 미정")
                .status(MeetingActionStatus.TODO).build());

        MeetingExportData data = queryService.getMeetingExport(SECTION_ID);

        assertThat(data.actions()).hasSize(2);
        assertThat(data.actions()).extracting(MeetingExportData.ActionRow::recordId).containsOnly(record.getId());
        assertThat(data.records()).extracting(MeetingExportData.RecordRow::recordId).containsExactly(record.getId());
        MeetingExportData.ActionRow first = data.actions().get(0);
        assertThat(first.teamName()).isEqualTo("1팀");
        assertThat(first.meetingTitle()).isEqualTo("1차 회의");
        assertThat(first.assignee().displayName()).isEqualTo("이영희");
        assertThat(first.status()).isEqualTo(MeetingActionStatus.IN_PROGRESS);
        assertThat(first.dueAt()).isEqualTo(MEETING_AT.plusDays(3));
        assertThat(data.actions().get(1).assignee()).isNull();
    }

    @Test
    @DisplayName("수정 로그는 수정자와 사유를 적고, 회의록마다 수정 횟수를 센다")
    void getMeetingExport_ListsEditLogsAndCountsEdits() {
        MeetingRecord edited = record(teamId, "수정된 회의", MEETING_AT, "본문", List.of());
        MeetingRecord untouched = record(teamId, "그대로 회의", MEETING_AT.plusDays(1), "본문", List.of());
        editLog(edited, "20261234", "참석자 표기 수정", MEETING_AT.plusHours(5));
        editLog(edited, "20269999", "오타 수정", MEETING_AT.plusHours(6));

        MeetingExportData data = queryService.getMeetingExport(SECTION_ID);

        assertThat(data.editLogs()).extracting(MeetingExportData.EditLogRow::reason)
                .containsExactly("참석자 표기 수정", "오타 수정");
        assertThat(data.editLogs()).extracting(MeetingExportData.EditLogRow::recordId).containsOnly(edited.getId());
        assertThat(data.editLogs().get(1).editor().displayName()).isEqualTo("(탈퇴한 사용자)");
        assertThat(data.records()).extracting(MeetingExportData.RecordRow::title, MeetingExportData.RecordRow::editCount)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("수정된 회의", 2L),
                        org.assertj.core.groups.Tuple.tuple("그대로 회의", 0L));
        assertThat(untouched.getId()).isNotNull();
    }

    @Test
    @DisplayName("팀은 앞자리 숫자 순, 같은 팀 안에서는 회의 일시 순으로 나온다")
    void getMeetingExport_SortsByTeamThenMeetingTime() {
        Long team10 = team(SECTION_ID, "10팀");
        Long team2 = team(SECTION_ID, "2팀");
        record(team10, "10팀 회의", MEETING_AT, "본문", List.of());
        record(team2, "2팀 늦은 회의", MEETING_AT.plusDays(2), "본문", List.of());
        record(team2, "2팀 이른 회의", MEETING_AT, "본문", List.of());
        record(teamId, "1팀 회의", MEETING_AT, "본문", List.of());

        MeetingExportData data = queryService.getMeetingExport(SECTION_ID);

        assertThat(data.records()).extracting(MeetingExportData.RecordRow::title)
                .containsExactly("1팀 회의", "2팀 이른 회의", "2팀 늦은 회의", "10팀 회의");
    }

    @Test
    @DisplayName("다른 분반 팀의 회의록·액션플랜·수정 로그는 섞이지 않는다")
    void getMeetingExport_ExcludesOtherSectionTeams() {
        Long otherTeam = team(OTHER_SECTION_ID, "외부팀");
        MeetingRecord other = record(otherTeam, "외부 회의", MEETING_AT, "비밀", List.of());
        actionRepository.save(MeetingAction.builder()
                .meetingRecordId(other.getId()).content("외부 액션").status(MeetingActionStatus.TODO).build());
        editLog(other, "20261234", "외부 수정", MEETING_AT);
        record(teamId, "내 회의", MEETING_AT, "본문", List.of());

        MeetingExportData data = queryService.getMeetingExport(SECTION_ID);

        assertThat(data.records()).extracting(MeetingExportData.RecordRow::title).containsExactly("내 회의");
        assertThat(data.actions()).isEmpty();
        assertThat(data.editLogs()).isEmpty();
    }

    @Test
    @DisplayName("한 페이지(500건)를 넘는 회의록도 빠짐없이 모은다")
    void getMeetingExport_ReadsAllPages() {
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 1_203; i++) {
            ids.add(record(teamId, "회의 " + i, MEETING_AT.plusMinutes(i), "본문", List.of()).getId());
        }

        MeetingExportData data = queryService.getMeetingExport(SECTION_ID);

        assertThat(data.records()).hasSize(1_203);
        assertThat(data.records().get(0).title()).isEqualTo("회의 0");
        assertThat(data.records().get(1_202).title()).isEqualTo("회의 1202");
        assertThat(ids).doesNotHaveDuplicates();
    }

    @Test
    @DisplayName("팀이 없거나 회의록이 없으면 빈 결과를 돌려준다")
    void getMeetingExport_EmptyWhenNothingToExport() {
        assertThat(queryService.getMeetingExport(99L)).isEqualTo(MeetingExportData.EMPTY);
        assertThat(queryService.getMeetingExport(SECTION_ID)).isEqualTo(MeetingExportData.EMPTY);
    }

    private Long team(Long sectionId, String name) {
        return teamRepository.save(Team.builder()
                .sectionId(sectionId).name(name).status(Status.CONFIRMED).build()).getId();
    }

    private MeetingRecord record(Long team, String title, LocalDateTime meetingAt, String content,
                                 List<Long> milestoneIds) {
        return recordRepository.save(MeetingRecord.builder()
                .teamId(team).title(title).phase(MeetingPhase.PROPOSAL).authorId("20261234")
                .meetingAt(meetingAt).location("스터디룸").content(content)
                .participants(List.of(
                        MeetingParticipant.builder().userId("20261235").build(),
                        MeetingParticipant.builder().userId("20261234").build()))
                .milestoneIds(milestoneIds)
                .createdAt(meetingAt).updatedAt(meetingAt)
                .build());
    }

    private void editLog(MeetingRecord record, String editorId, String reason, LocalDateTime at) {
        editLogRepository.save(MeetingRecordEditLog.builder()
                .meetingRecordId(record.getId()).teamId(record.getTeamId())
                .editorId(editorId).reason(reason).createdAt(at).build());
    }
}
