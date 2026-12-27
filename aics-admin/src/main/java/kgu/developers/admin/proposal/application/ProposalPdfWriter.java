package kgu.developers.admin.proposal.application;

import java.io.InputStream;
import java.util.List;
import java.util.function.Function;

import com.fasterxml.jackson.databind.JsonNode;
import com.lowagie.text.Image;
import com.lowagie.text.pdf.PdfPTable;
import kgu.developers.admin.export.pdf.PdfTemplate;
import kgu.developers.domain.fileobject.domain.FileStorage;
import kgu.developers.domain.project.application.query.ProposalExportData;

public final class ProposalPdfWriter {
    private static final int MAX_IMAGE_BYTES = 10 * 1024 * 1024;

    private ProposalPdfWriter() { }

    public static byte[] render(ProposalExportData team, FileStorage storage,
            Function<Long, ProposalExportData.Image> currentImage) {
        var proposal = team.proposal();
        return PdfTemplate.render(proposal.title(), "제안서 PDF를 만들지 못했습니다.", pdf -> {
            pdf.title("프로젝트 제안서");
            pdf.field("제목", proposal.title());
            pdf.field("분반 ID / 팀 ID / 팀명", team.sectionId() + " / " + team.teamId() + " / " + text(team.teamName()));
            pdf.field("프로젝트 ID / 확정 주제 후보 ID", proposal.id() + " / " + text(proposal.topicCandidateId()));
            pdf.field("승인 상태", proposal.approvalStatus() == null ? "" : proposal.approvalStatus().getDescription());
            pdf.field("제안 완료 시각", proposal.completedAt() == null ? "미완료" : proposal.completedAt());
            pdf.field("리비전 / 생성 시각 / 수정 시각", proposal.revision() + " / " + text(proposal.createdAt()) + " / " + text(proposal.updatedAt()));
            if (team.activeProjectCount() > 1) {
                pdf.field("내보내기 유의사항", "활성 프로젝트 " + team.activeProjectCount()
                        + "건 중 최소 ID " + proposal.id() + "만 내보냄. 나머지 제안서 및 승인 이력은 제외됨.");
            }
            pdf.field("설명", proposal.description());
            pdf.field("목표", proposal.goal());
            pdf.field("팀 규칙", team.kickoffRule());
            pdf.field("회의 일정", team.meetingSchedule());
            pdf.field("진행 일정", proposal.projectSchedule());
            pdf.field("저장소 URL", proposal.repositoryUrl());
            Iterable<JsonNode> data = items(proposal.dataConfiguration());
            if (data.iterator().hasNext()) {
                pdf.heading("데이터 구성");
                PdfPTable table = pdf.table(new float[] {2.4f, 5f, 1.8f}, "데이터명", "데이터 설명", "예상 개수");
                for (JsonNode item : data) {
                    pdf.row(table, value(item, "name"), value(item, "description"), value(item, "expectedCount"));
                }
                pdf.addTable(table);
            }
            for (JsonNode screen : items(proposal.screenConfiguration())) {
                pdf.field("화면명", value(screen, "title"));
                pdf.field("화면 설명", value(screen, "description"));
                Long id = ProposalExportData.imageId(screen);
                var image = id == null ? null : team.images().get(id);
                if (image != null && image.storageKey() != null) image = currentImage.apply(id);
                String status = !screen.hasNonNull("imageFileId") ? "미등록"
                        : id == null ? "잘못된 파일 ID" : image == null ? "파일 없음 또는 삭제됨" : image.status();
                Image parsed = null;
                if (image != null && image.storageKey() != null) {
                    // 저장소 실패는 다운로드를 중단하고, 크기 초과·해석 실패는 사유로 남긴다.
                    try (InputStream input = storage.download(image.storageKey())) {
                        byte[] bytes = input.readNBytes(MAX_IMAGE_BYTES + 1);
                        if (bytes.length > MAX_IMAGE_BYTES) {
                            storage.abortDownload(input);
                            status = "이미지 파일 크기 초과";
                        } else {
                            var result = PdfTemplate.parseImage(bytes);
                            parsed = result.image();
                            status = result.status();
                        }
                    }
                }
                pdf.field("이미지", image == null ? status : text(image.fileName()) + " / " + status);
                if (parsed != null) pdf.image(parsed);
            }
            for (JsonNode link : items(proposal.externalLinks())) {
                pdf.field("외부 링크", link.isValueNode() ? link.asText() : link.toString());
            }
            for (var section : team.sections()) {
                pdf.field("작성 현황 / " + section.type(), text(section.assigneeId()) + " "
                        + text(section.assigneeName()) + " / 내용 버전 " + text(section.contentVersion()) + " / "
                        + (section.completedAt() == null ? "미완료" : section.completedAt()));
            }
            for (var member : team.members()) {
                pdf.field("팀원 / " + member.userId(), text(member.name()) + " / "
                        + (member.leader() ? "팀장" : "팀원") + " / " + text(member.role()) + " / "
                        + (member.approvedAt() == null ? "현재 리비전 미동의" : "현재 리비전 동의 " + member.approvedAt()));
            }
        });
    }

    private static Iterable<JsonNode> items(JsonNode node) {
        if (node == null || node.isNull()) return List.of();
        return node.isArray() ? node : List.of(node);
    }

    private static String value(JsonNode node, String name) {
        JsonNode value = node.get(name);
        return value == null || value.isNull() ? "" : value.isValueNode() ? value.asText() : value.toString();
    }

    private static String text(Object value) {
        return value == null ? "" : value.toString();
    }
}
