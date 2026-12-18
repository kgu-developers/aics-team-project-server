package kgu.developers.domain.teammessage.application.query;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.toMap;
import static java.util.stream.Collectors.toCollection;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kgu.developers.domain.submission.application.query.SectionArtifactMember;
import kgu.developers.domain.submission.application.query.TeamNameOrder;
import kgu.developers.domain.team.domain.Team;
import kgu.developers.domain.team.domain.TeamRepository;
import kgu.developers.domain.teammessage.application.query.MessageExportData.BroadcastRow;
import kgu.developers.domain.teammessage.application.query.MessageExportData.MessageRow;
import kgu.developers.domain.teammessage.domain.TeamMessage;
import kgu.developers.domain.teammessage.domain.TeamMessageRepository;
import kgu.developers.domain.teamthread.domain.TeamThread;
import kgu.developers.domain.teamthread.domain.TeamThreadRepository;
import kgu.developers.domain.user.domain.User;
import kgu.developers.domain.user.domain.UserGlobalRole;
import kgu.developers.domain.user.domain.UserRepository;
import lombok.RequiredArgsConstructor;

// 분반 팀들의 쪽지(학생 대화, 제안서·중간보고서 피드백, 일괄 발송)를 모아 내보낼 값으로 만든다.
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MessageExportQueryService {
    // 한 번에 읽는 개수. 분반 전체 대화를 한꺼번에 올리지 않고 페이지 단위로 끝까지 읽는다.
    private static final int PAGE_SIZE = 500;

    private final TeamRepository teamRepository;
    private final TeamThreadRepository teamThreadRepository;
    private final TeamMessageRepository teamMessageRepository;
    private final UserRepository userRepository;

    public MessageExportData getMessageExport(Long sectionId) {
        List<Team> teams = teamRepository.findAllBySectionId(sectionId).stream()
                .sorted(TeamNameOrder.BY_NAME)
                .toList();
        if (teams.isEmpty()) {
            return MessageExportData.EMPTY;
        }
        Map<Long, String> teamNames = new HashMap<>();
        Map<Long, Integer> teamOrder = new HashMap<>();
        for (int i = 0; i < teams.size(); i++) {
            teamNames.put(teams.get(i).getId(), String.valueOf(teams.get(i).getName()));
            teamOrder.put(teams.get(i).getId(), i);
        }
        Map<Long, Long> teamIdByThreadId = teamThreadRepository
                .findAllByTeamIdIn(teams.stream().map(Team::getId).toList())
                .stream()
                .collect(toMap(TeamThread::getId, TeamThread::getTeamId));
        if (teamIdByThreadId.isEmpty()) {
            return MessageExportData.EMPTY;
        }

        List<TeamMessage> messages = readAll(List.copyOf(teamIdByThreadId.keySet()));
        if (messages.isEmpty()) {
            return MessageExportData.EMPTY;
        }
        Map<String, User> senders = sendersOf(messages);

        Comparator<TeamMessage> byTime = Comparator
                .comparing(TeamMessage::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(TeamMessage::getId);
        Comparator<TeamMessage> byTeamThenTime = Comparator
                .comparingInt((TeamMessage message) -> teamOrder.get(teamIdByThreadId.get(message.getThreadId())))
                .thenComparing(byTime);

        List<MessageRow> messageRows = messages.stream()
                .sorted(byTeamThenTime)
                .map(message -> new MessageRow(
                        teamNames.get(teamIdByThreadId.get(message.getThreadId())),
                        message.getCreatedAt(),
                        person(senders, message.getSenderId()),
                        isProfessor(senders.get(message.getSenderId())),
                        message.getRelatedType(),
                        message.getMessage(),
                        message.isImportant(),
                        message.getBroadcastId() != null))
                .toList();

        // 일괄 발송은 팀마다 한 줄씩 저장되므로 broadcastId로 묶어 한 건으로 보여 준다.
        Map<String, List<TeamMessage>> byBroadcast = messages.stream()
                .filter(message -> message.getBroadcastId() != null)
                .sorted(byTime)
                .collect(groupingBy(TeamMessage::getBroadcastId, LinkedHashMap::new, toCollection(ArrayList::new)));
        List<BroadcastRow> broadcastRows = byBroadcast.values().stream()
                .map(group -> {
                    TeamMessage first = group.get(0);
                    List<String> names = group.stream()
                            .map(message -> teamIdByThreadId.get(message.getThreadId()))
                            .distinct()
                            .sorted(Comparator.comparing(teamOrder::get))
                            .map(teamNames::get)
                            .toList();
                    return new BroadcastRow(
                            first.getCreatedAt(),
                            person(senders, first.getSenderId()),
                            first.getMessage(),
                            names);
                })
                .toList();

        return new MessageExportData(messageRows, broadcastRows);
    }

    private List<TeamMessage> readAll(List<Long> threadIds) {
        List<TeamMessage> all = new ArrayList<>();
        int pageNumber = 0;
        Page<TeamMessage> page;
        do {
            page = teamMessageRepository.findByThreadIdIn(
                    threadIds, null, null, PageRequest.of(pageNumber++, PAGE_SIZE, Sort.by("id")));
            all.addAll(page.getContent());
        } while (page.hasNext());
        return all;
    }

    // 보낸 사람이 그 뒤 탈퇴했더라도 이름이 보이도록 삭제된 사용자까지 한 번에 조회한다.
    private Map<String, User> sendersOf(List<TeamMessage> messages) {
        List<String> studentNumbers = messages.stream()
                .map(TeamMessage::getSenderId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (studentNumbers.isEmpty()) {
            return Map.of();
        }
        return userRepository.findAllIncludingDeletedByStudentNumberIn(studentNumbers).stream()
                .collect(toMap(User::getStudentNumber, user -> user, (first, ignored) -> first));
    }

    private static SectionArtifactMember person(Map<String, User> senders, String studentNumber) {
        if (studentNumber == null) {
            return null;
        }
        User user = senders.get(studentNumber);
        return new SectionArtifactMember(studentNumber, user == null ? null : user.getName());
    }

    private static boolean isProfessor(User user) {
        return user != null && user.getGlobalRole() == UserGlobalRole.ADMIN;
    }
}
