package teammessage.application.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import kgu.developers.domain.team.domain.Status;
import kgu.developers.domain.team.domain.Team;
import kgu.developers.domain.teammessage.application.query.MessageExportData;
import kgu.developers.domain.teammessage.application.query.MessageExportData.MessageRow;
import kgu.developers.domain.teammessage.application.query.MessageExportQueryService;
import kgu.developers.domain.teammessage.domain.TeamMessage;
import kgu.developers.domain.teammessage.domain.TeamMessageRelatedType;
import kgu.developers.domain.teamthread.domain.TeamThread;
import kgu.developers.domain.user.domain.User;
import kgu.developers.domain.user.domain.UserGlobalRole;
import mock.repository.FakeTeamMessageRepository;
import mock.repository.FakeTeamRepository;
import mock.repository.FakeTeamThreadRepository;
import mock.repository.FakeUserRepository;

class MessageExportQueryServiceTest {

    private static final Long SECTION_ID = 1L;
    private static final LocalDateTime AT = LocalDateTime.of(2026, 11, 10, 14, 0);

    private FakeTeamRepository teamRepository;
    private FakeTeamThreadRepository threadRepository;
    private FakeTeamMessageRepository messageRepository;
    private MessageExportQueryService queryService;

    @BeforeEach
    void setUp() {
        teamRepository = new FakeTeamRepository();
        threadRepository = new FakeTeamThreadRepository();
        messageRepository = new FakeTeamMessageRepository();
        FakeUserRepository userRepository = new FakeUserRepository();
        userRepository.save(User.create(
                "20261234", "a@kyonggi.ac.kr", "김철수", "pw", UserGlobalRole.USER, "010-0000-0001"));
        userRepository.save(User.create(
                "prof", "p@kyonggi.ac.kr", "이교수", "pw", UserGlobalRole.ADMIN, "010-0000-0002"));
        queryService = new MessageExportQueryService(
                teamRepository, threadRepository, messageRepository, userRepository);
    }

    @Test
    @DisplayName("팀 순, 보낸 시각 순으로 나오고 교수·학생을 구분한다")
    void getMessageExport_SortsAndLabelsSender() {
        Long team10 = thread(SECTION_ID, "10팀");
        Long team2 = thread(SECTION_ID, "2팀");
        send(team10, "20261234", "10팀 질문", AT, null);
        send(team2, "prof", "2팀 늦은 답", AT.plusHours(2), null);
        send(team2, "20261234", "2팀 먼저 질문", AT.plusHours(1), null);
        send(team2, "20260000", "탈퇴자 글", AT.plusHours(3), null);

        List<MessageRow> rows = queryService.getMessageExport(SECTION_ID).messages();

        assertThat(rows).extracting(MessageRow::teamName, MessageRow::message, MessageRow::fromProfessor)
                .containsExactly(
                        tuple("2팀", "2팀 먼저 질문", false),
                        tuple("2팀", "2팀 늦은 답", true),
                        tuple("2팀", "탈퇴자 글", false),
                        tuple("10팀", "10팀 질문", false));
        assertThat(rows.get(1).sender().displayName()).isEqualTo("이교수");
        assertThat(rows.get(2).sender().displayName()).isEqualTo("(탈퇴한 사용자)");
    }

    @Test
    @DisplayName("일괄 발송은 팀마다 한 줄씩 나오고, 일괄 발송 목록에는 한 건으로 묶여 받은 팀이 적힌다")
    void getMessageExport_GroupsBroadcasts() {
        Long team2 = thread(SECTION_ID, "2팀");
        Long team1 = thread(SECTION_ID, "1팀");
        send(team2, "prof", "공지 A", AT.plusHours(1), "broadcast-a");
        send(team1, "prof", "공지 A", AT.plusHours(1), "broadcast-a");
        send(team1, "prof", "공지 B", AT, "broadcast-b");
        send(team1, "20261234", "일반 글", AT, null);

        MessageExportData data = queryService.getMessageExport(SECTION_ID);

        assertThat(data.messages()).hasSize(4);
        assertThat(data.messages()).filteredOn(MessageRow::broadcast).hasSize(3);
        assertThat(data.broadcasts())
                .extracting(MessageExportData.BroadcastRow::message, MessageExportData.BroadcastRow::teamNames)
                .containsExactly(
                        tuple("공지 B", List.of("1팀")),
                        tuple("공지 A", List.of("1팀", "2팀")));
    }

    @Test
    @DisplayName("다른 분반의 쪽지는 섞이지 않고, 일괄 발송의 받은 팀에도 들어가지 않는다")
    void getMessageExport_ExcludesOtherSections() {
        Long mine = thread(SECTION_ID, "1팀");
        Long other = thread(2L, "외부팀");
        send(mine, "prof", "공지", AT, "broadcast-a");
        send(other, "prof", "공지", AT, "broadcast-a");
        send(other, "20261234", "비밀", AT, null);

        MessageExportData data = queryService.getMessageExport(SECTION_ID);

        assertThat(data.messages()).extracting(MessageRow::teamName).containsExactly("1팀");
        assertThat(data.broadcasts().get(0).teamNames()).containsExactly("1팀");
    }

    @Test
    @DisplayName("한 페이지(500건)를 넘는 쪽지도 빠짐없이 모은다")
    void getMessageExport_ReadsAllPages() {
        Long team = thread(SECTION_ID, "1팀");
        for (int i = 0; i < 1_203; i++) {
            send(team, "20261234", "글 " + i, AT.plusMinutes(i), null);
        }

        List<MessageRow> rows = queryService.getMessageExport(SECTION_ID).messages();

        assertThat(rows).hasSize(1_203);
        assertThat(rows.get(0).message()).isEqualTo("글 0");
        assertThat(rows.get(1_202).message()).isEqualTo("글 1202");
    }

    @Test
    @DisplayName("팀·대화방·쪽지가 없으면 빈 결과를 돌려준다")
    void getMessageExport_EmptyWhenNothingToExport() {
        assertThat(queryService.getMessageExport(SECTION_ID)).isEqualTo(MessageExportData.EMPTY);

        teamRepository.save(Team.builder().sectionId(SECTION_ID).name("1팀").status(Status.CONFIRMED).build());
        assertThat(queryService.getMessageExport(SECTION_ID)).isEqualTo(MessageExportData.EMPTY);

        thread(SECTION_ID, "2팀");
        assertThat(queryService.getMessageExport(SECTION_ID)).isEqualTo(MessageExportData.EMPTY);
    }

    private Long thread(Long sectionId, String teamName) {
        Long teamId = teamRepository.save(Team.builder()
                .sectionId(sectionId).name(teamName).status(Status.CONFIRMED).build()).getId();
        return threadRepository.save(TeamThread.builder().teamId(teamId).createdAt(AT).build()).getId();
    }

    private void send(Long threadId, String senderId, String text, LocalDateTime at, String broadcastId) {
        messageRepository.save(TeamMessage.builder()
                .threadId(threadId).senderId(senderId).message(text)
                .relatedType(TeamMessageRelatedType.GENERAL).broadcastId(broadcastId).createdAt(at).build());
    }
}
