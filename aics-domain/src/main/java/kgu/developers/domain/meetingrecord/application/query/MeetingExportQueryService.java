package kgu.developers.domain.meetingrecord.application.query;

import static java.util.function.Function.identity;
import static java.util.stream.Collectors.counting;
import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.toMap;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kgu.developers.domain.meetingrecord.application.query.MeetingExportData.ActionRow;
import kgu.developers.domain.meetingrecord.application.query.MeetingExportData.EditLogRow;
import kgu.developers.domain.meetingrecord.application.query.MeetingExportData.RecordRow;
import kgu.developers.domain.meetingrecord.domain.MeetingAction;
import kgu.developers.domain.meetingrecord.domain.MeetingActionRepository;
import kgu.developers.domain.meetingrecord.domain.MeetingParticipant;
import kgu.developers.domain.meetingrecord.domain.MeetingRecord;
import kgu.developers.domain.meetingrecord.domain.MeetingRecordEditLog;
import kgu.developers.domain.meetingrecord.domain.MeetingRecordEditLogRepository;
import kgu.developers.domain.meetingrecord.domain.MeetingRecordRepository;
import kgu.developers.domain.milestone.domain.Milestone;
import kgu.developers.domain.milestone.domain.MilestoneRepository;
import kgu.developers.domain.submission.application.query.SectionArtifactMember;
import kgu.developers.domain.submission.application.query.TeamNameOrder;
import kgu.developers.domain.team.domain.Team;
import kgu.developers.domain.team.domain.TeamRepository;
import kgu.developers.domain.user.domain.User;
import kgu.developers.domain.user.domain.UserRepository;
import lombok.RequiredArgsConstructor;

// 분반의 회의록·액션플랜·수정 로그를 팀별로 모아 내보낼 값으로 만든다.
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MeetingExportQueryService {
    // 한 번에 읽는 개수. 분반 전체를 한꺼번에 올리지 않고 페이지 단위로 끝까지 읽는다.
    private static final int PAGE_SIZE = 500;
    private static final Sort BY_ID = Sort.by("id");

    private final TeamRepository teamRepository;
    private final MeetingRecordRepository meetingRecordRepository;
    private final MeetingActionRepository meetingActionRepository;
    private final MeetingRecordEditLogRepository editLogRepository;
    private final MilestoneRepository milestoneRepository;
    private final UserRepository userRepository;

    public MeetingExportData getMeetingExport(Long sectionId) {
        List<Team> teams = teamRepository.findAllBySectionId(sectionId).stream()
                .sorted(TeamNameOrder.BY_NAME)
                .toList();
        if (teams.isEmpty()) {
            return MeetingExportData.EMPTY;
        }
        List<Long> teamIds = teams.stream().map(Team::getId).toList();
        Map<Long, String> teamNames = teams.stream()
                .collect(toMap(Team::getId, team -> String.valueOf(team.getName())));
        Map<Long, Integer> teamOrder = new HashMap<>();
        for (int i = 0; i < teams.size(); i++) {
            teamOrder.put(teams.get(i).getId(), i);
        }

        List<MeetingRecord> records = readAll(pageable ->
                meetingRecordRepository.findAllByTeamIdIn(teamIds, pageable));
        if (records.isEmpty()) {
            return MeetingExportData.EMPTY;
        }
        List<MeetingAction> actions = readAll(pageable ->
                meetingActionRepository.findAllByTeamIdIn(teamIds, null, null, pageable));
        List<MeetingRecordEditLog> editLogs = readAll(pageable ->
                editLogRepository.findAllByTeamIdIn(teamIds, null, pageable));

        Map<Long, MeetingRecord> recordsById = records.stream()
                .collect(toMap(MeetingRecord::getId, identity(), (first, ignored) -> first));
        Map<String, String> names = namesOf(records, actions, editLogs);
        Map<Long, String> milestoneTitles = milestoneRepository.findAllBySectionIdOrderByWeekNumber(sectionId)
                .stream()
                .collect(toMap(Milestone::getId, Milestone::getTitle, (first, ignored) -> first));
        Map<Long, Long> editCounts = editLogs.stream()
                .collect(groupingBy(MeetingRecordEditLog::getMeetingRecordId, counting()));

        Comparator<MeetingRecord> byTeamThenTime = Comparator
                .comparingInt((MeetingRecord record) -> teamOrder.getOrDefault(record.getTeamId(), Integer.MAX_VALUE))
                .thenComparing(MeetingRecord::getMeetingAt, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(MeetingRecord::getId);

        List<RecordRow> recordRows = records.stream()
                .sorted(byTeamThenTime)
                .map(record -> new RecordRow(
                        record.getId(),
                        record.getTeamId(),
                        teamNames.get(record.getTeamId()),
                        record.getTitle(),
                        record.getPhase(),
                        record.getMeetingAt(),
                        record.getLocation(),
                        person(names, record.getAuthorId()),
                        participants(names, record),
                        record.getMilestoneIds().stream()
                                .map(id -> milestoneTitles.getOrDefault(id, "(삭제된 단계)"))
                                .toList(),
                        editCounts.getOrDefault(record.getId(), 0L),
                        record.getContent(),
                        record.getCreatedAt(),
                        record.getUpdatedAt()))
                .toList();

        List<ActionRow> actionRows = actions.stream()
                .filter(action -> recordsById.containsKey(action.getMeetingRecordId()))
                .sorted(Comparator
                        .comparing((MeetingAction action) -> recordsById.get(action.getMeetingRecordId()),
                                byTeamThenTime)
                        .thenComparing(MeetingAction::getId))
                .map(action -> {
                    MeetingRecord record = recordsById.get(action.getMeetingRecordId());
                    return new ActionRow(
                            record.getId(),
                            teamNames.get(record.getTeamId()),
                            record.getTitle(),
                            person(names, action.getAssigneeId()),
                            action.getContent(),
                            action.getStatus(),
                            action.getDueAt(),
                            action.getCreatedAt(),
                            action.getUpdatedAt());
                })
                .toList();

        List<EditLogRow> editLogRows = editLogs.stream()
                .filter(log -> recordsById.containsKey(log.getMeetingRecordId()))
                .sorted(Comparator
                        .comparing((MeetingRecordEditLog log) -> recordsById.get(log.getMeetingRecordId()),
                                byTeamThenTime)
                        .thenComparing(MeetingRecordEditLog::getCreatedAt,
                                Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(MeetingRecordEditLog::getId))
                .map(log -> {
                    MeetingRecord record = recordsById.get(log.getMeetingRecordId());
                    return new EditLogRow(
                            record.getId(),
                            teamNames.get(record.getTeamId()),
                            record.getTitle(),
                            person(names, log.getEditorId()),
                            log.getReason(),
                            log.getCreatedAt());
                })
                .toList();

        return new MeetingExportData(recordRows, actionRows, editLogRows);
    }

    // 페이지를 끝까지 읽어 한 목록으로 모은다. 분반 하나가 수천 건을 넘어도 한 번에 올리는 양은 PAGE_SIZE다.
    private <T> List<T> readAll(Function<Pageable, Page<T>> reader) {
        List<T> all = new ArrayList<>();
        int pageNumber = 0;
        Page<T> page;
        do {
            page = reader.apply(PageRequest.of(pageNumber++, PAGE_SIZE, BY_ID));
            all.addAll(page.getContent());
        } while (page.hasNext());
        return all;
    }

    private List<SectionArtifactMember> participants(Map<String, String> names, MeetingRecord record) {
        if (record.getParticipants() == null) {
            return List.of();
        }
        return record.getParticipants().stream()
                .map(MeetingParticipant::getUserId)
                .distinct()
                .sorted()
                .map(userId -> person(names, userId))
                .toList();
    }

    private SectionArtifactMember person(Map<String, String> names, String studentNumber) {
        return studentNumber == null ? null : new SectionArtifactMember(studentNumber, names.get(studentNumber));
    }

    // 작성자·참석자·담당자가 그 뒤 탈퇴했더라도 이름이 보이도록 삭제된 사용자까지 한 번에 조회한다.
    private Map<String, String> namesOf(
            List<MeetingRecord> records,
            List<MeetingAction> actions,
            List<MeetingRecordEditLog> editLogs
    ) {
        Set<String> studentNumbers = new HashSet<>();
        for (MeetingRecord record : records) {
            studentNumbers.add(record.getAuthorId());
            if (record.getParticipants() != null) {
                record.getParticipants().forEach(participant -> studentNumbers.add(participant.getUserId()));
            }
        }
        actions.forEach(action -> studentNumbers.add(action.getAssigneeId()));
        editLogs.forEach(log -> studentNumbers.add(log.getEditorId()));
        studentNumbers.remove(null);
        if (studentNumbers.isEmpty()) {
            return Map.of();
        }
        return userRepository.findAllIncludingDeletedByStudentNumberIn(List.copyOf(studentNumbers)).stream()
                .collect(toMap(User::getStudentNumber, User::getName, (first, ignored) -> first));
    }
}
