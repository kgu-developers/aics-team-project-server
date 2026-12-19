package kgu.developers.domain.teammessage.application.query;

import java.time.LocalDateTime;
import java.util.List;

import kgu.developers.domain.submission.application.query.SectionArtifactMember;
import kgu.developers.domain.teammessage.domain.TeamMessageRelatedType;

// 분반 단위 쪽지 내보내기에 필요한 값을 한 번에 담는다. 시트를 쓰는 쪽은 이 값만 읽으므로
// DB 트랜잭션과 커넥션을 붙잡지 않는다.
public record MessageExportData(
        List<MessageRow> messages,
        List<BroadcastRow> broadcasts
) {
    public static final MessageExportData EMPTY = new MessageExportData(List.of(), List.of());

    public record MessageRow(
            String teamName,
            LocalDateTime sentAt,
            SectionArtifactMember sender,
            boolean fromProfessor,
            TeamMessageRelatedType relatedType,
            // 제안서·중간 보고서 쪽지는 어느 문서에 대한 것인지 담는다. 문서가 삭제됐으면 둘 다 null이다.
            Long documentId,
            String documentTitle,
            String message,
            boolean important,
            boolean broadcast
    ) {
    }

    // 여러 팀에 한 번에 보낸 쪽지 한 건. teamNames는 이 분반에서 받은 팀만 담는다.
    public record BroadcastRow(
            LocalDateTime sentAt,
            SectionArtifactMember sender,
            String message,
            List<String> teamNames
    ) {
    }
}
