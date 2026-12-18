package kgu.developers.domain.team.application.query;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.toMap;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import kgu.developers.domain.enrollment.domain.Enrollment;
import kgu.developers.domain.enrollment.domain.EnrollmentRepository;
import kgu.developers.domain.team.domain.Team;
import kgu.developers.domain.team.domain.TeamRepository;
import kgu.developers.domain.teamMember.domain.TeamMember;
import kgu.developers.domain.teamMember.domain.TeamMemberRepository;
import kgu.developers.domain.user.application.query.UserQueryService;
import kgu.developers.domain.user.domain.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TeamExportQueryService {
    private static final int BATCH_SIZE = 100;
    private final TeamRepository teamRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final UserQueryService userQueryService;
    private final EnrollmentRepository enrollmentRepository;

    public List<TeamExportData> getBySectionId(Long sectionId) {
        List<Team> teams = teamRepository.findAllBySectionId(sectionId).stream()
            .sorted(Comparator.comparing(Team::getId)).toList();
        if (teams.isEmpty()) return List.of();
        List<Long> teamIds = teams.stream().map(Team::getId).toList();
        List<TeamMember> members = new ArrayList<>();
        for (int start = 0; start < teamIds.size(); start += BATCH_SIZE) {
            members.addAll(teamMemberRepository.findAllByTeamIdIn(
                teamIds.subList(start, Math.min(start + BATCH_SIZE, teamIds.size()))));
        }
        List<String> userIds = members.stream().map(TeamMember::getUserId).distinct().sorted().toList();
        Map<String, User> users = new HashMap<>();
        for (int start = 0; start < userIds.size(); start += BATCH_SIZE) {
            userQueryService.getUsersByStudentNumbersIncludingDeleted(
                userIds.subList(start, Math.min(start + BATCH_SIZE, userIds.size())))
                .forEach(user -> users.put(user.getStudentNumber(), user));
        }
        Map<String, Enrollment> enrollments = members.isEmpty() ? Map.of()
            : enrollmentRepository.findAllBySectionId(sectionId).stream().collect(toMap(Enrollment::getUserId, e -> e));
        Map<Long, List<TeamMember>> byTeam = members.stream().collect(groupingBy(TeamMember::getTeamId));
        return teams.stream().map(team -> new TeamExportData(sectionId, team.getId(), team.getName(), team.getStatus(),
            team.getKickoffRule(), team.getMeetingSchedule(), team.getCreatedAt(), team.getUpdatedAt(),
            byTeam.getOrDefault(team.getId(), List.of()).stream()
                .sorted(Comparator.comparing(TeamMember::isLeader).reversed()
                    .thenComparing(TeamMember::getUserId).thenComparing(TeamMember::getId))
                .map(member -> memberData(member, users.get(member.getUserId()), enrollments.get(member.getUserId())))
                .toList())).toList();
    }

    private TeamExportData.Member memberData(TeamMember member, User user, Enrollment enrollment) {
        return new TeamExportData.Member(member.getId(), member.getUserId(), user == null ? "" : user.getName(),
            user == null ? "" : user.getMajor(), enrollment == null ? "" : enrollment.getGrade(),
            user == null ? "" : user.getEmail(), user == null ? "" : user.getPhone(), member.isLeader(), member.getProjectRole(),
            enrollment == null ? "수강 정보 없음" : enrollment.getRole().name(),
            enrollment == null ? "수강 정보 없음" : enrollment.getStatus().name(),
            user == null ? "회원 정보 없음" : user.getDeletedAt() == null ? "활성" : "탈퇴",
            member.getCreatedAt(), member.getUpdatedAt());
    }
}
