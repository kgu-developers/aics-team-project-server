package kgu.developers.domain.meetingrecord.application.query;

import java.time.LocalDateTime;
import java.util.List;

import kgu.developers.domain.meetingrecord.domain.MeetingActionStatus;
import kgu.developers.domain.meetingrecord.domain.MeetingPhase;
import kgu.developers.domain.submission.application.query.SectionArtifactMember;

// 분반 단위 회의록 내보내기에 필요한 값을 한 번에 담는다. 엑셀·ZIP을 만드는 쪽은 이 값만 읽으므로
// DB 트랜잭션과 커넥션을 붙잡지 않는다(SubmissionExportData와 같은 이유).
public record MeetingExportData(
        List<RecordRow> records,
        List<ActionRow> actions,
        List<EditLogRow> editLogs
) {
    public static final MeetingExportData EMPTY = new MeetingExportData(List.of(), List.of(), List.of());

    // 회의록 한 건. 본문(content)은 엑셀 셀 한 칸에 담기지 않을 수 있어 ZIP의 .md 파일로도 따로 내보낸다.
    public record RecordRow(
            Long teamId,
            String teamName,
            String title,
            MeetingPhase phase,
            LocalDateTime meetingAt,
            String location,
            SectionArtifactMember author,
            List<SectionArtifactMember> participants,
            List<String> milestoneTitles,
            long editCount,
            String content,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record ActionRow(
            String teamName,
            String meetingTitle,
            SectionArtifactMember assignee,
            String content,
            MeetingActionStatus status,
            LocalDateTime dueAt,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record EditLogRow(
            String teamName,
            String meetingTitle,
            SectionArtifactMember editor,
            String reason,
            LocalDateTime createdAt
    ) {
    }
}
