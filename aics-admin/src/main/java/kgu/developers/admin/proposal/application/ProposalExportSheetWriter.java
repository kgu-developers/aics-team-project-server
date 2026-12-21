package kgu.developers.admin.proposal.application;

import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import kgu.developers.domain.project.application.query.ProposalExportData;
import org.apache.poi.ss.SpreadsheetVersion;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;

public final class ProposalExportSheetWriter {
    private static final int MAX_TEXT = SpreadsheetVersion.EXCEL2007.getMaxTextLength();

    private ProposalExportSheetWriter() { }

    public static void write(Workbook workbook, List<ProposalExportData> data) {
        CellStyle textStyle = workbook.createCellStyle();
        textStyle.setQuotePrefixed(true);
        Sheet summary = sheet(workbook, "제안서목록", "팀 ID", "프로젝트 ID", "분할번호", "팀명", "확정 주제 후보 ID",
            "제목", "작성 여부", "승인 상태", "제안 완료 여부", "제안 완료 시각", "제안 리비전", "생성 시각", "수정 시각", "내보내기 유의사항");
        Sheet body = sheet(workbook, "제안서본문", "팀 ID", "프로젝트 ID", "필드", "분할번호", "본문");
        Sheet datasets = sheet(workbook, "제안서데이터", "팀 ID", "프로젝트 ID", "순번", "분할번호", "데이터명", "설명", "예상 개수", "JSON 원문");
        Sheet screens = sheet(workbook, "제안서화면", "팀 ID", "프로젝트 ID", "순번", "분할번호", "화면명", "설명", "이미지 파일 ID", "파일명", "이미지 상태", "JSON 원문");
        Sheet links = sheet(workbook, "제안서링크", "팀 ID", "프로젝트 ID", "순번", "분할번호", "JSON 원문");
        Sheet sections = sheet(workbook, "제안서작성현황", "팀 ID", "프로젝트 ID", "섹션", "분할번호", "담당 학번", "담당 이름", "내용 버전", "작성 완료 여부", "작성 완료 시각");
        Sheet consent = sheet(workbook, "제안서팀원동의", "팀 ID", "프로젝트 ID", "학번", "분할번호", "이름", "팀장 여부", "역할", "제안 리비전", "현재 리비전 동의 여부", "동의 시각");
        for (ProposalExportData team : data) {
            var proposal = team.proposal();
            String teamId = text(team.teamId());
            String projectId = proposal == null ? "" : text(proposal.id());
            String[] identity = {teamId, projectId};
            if (proposal == null) {
                row(summary, textStyle, identity, team.teamName(), "", "", "미작성", "", "", "", "", "", "", "");
            } else {
                row(summary, textStyle, identity, team.teamName(), text(proposal.topicCandidateId()), proposal.title(), "작성됨",
                    proposal.approvalStatus() == null ? "" : proposal.approvalStatus().getDescription(),
                    proposal.completedAt() == null ? "미완료" : "완료", text(proposal.completedAt()), text(proposal.revision()),
                    text(proposal.createdAt()), text(proposal.updatedAt()), team.activeProjectCount() > 1
                        ? "활성 프로젝트 " + team.activeProjectCount() + "건 중 최소 ID " + projectId
                            + "만 내보냄. 나머지 " + (team.activeProjectCount() - 1) + "건의 제안서 및 승인 이력은 제외됨."
                        : "");
                body(body, textStyle, teamId, projectId, "설명", proposal.description());
                body(body, textStyle, teamId, projectId, "목표", proposal.goal());
                body(body, textStyle, teamId, projectId, "저장소 URL", proposal.repositoryUrl());
            }
            body(body, textStyle, teamId, projectId, "팀 규칙", team.kickoffRule());
            body(body, textStyle, teamId, projectId, "회의 일정", team.meetingSchedule());
            for (var member : team.members()) {
                row(consent, textStyle, new String[]{teamId, projectId, member.userId()}, member.name(),
                    member.leader() ? "팀장" : "팀원", member.role(), proposal == null ? "" : text(proposal.revision()),
                    proposal == null ? "" : member.approvedAt() == null ? "미동의" : "동의",
                    proposal == null ? "" : text(member.approvedAt()));
            }
            if (proposal == null) continue;
            body(body, textStyle, teamId, projectId, "진행 일정", proposal.projectSchedule());
            int index = 0;
            for (JsonNode item : items(proposal.dataConfiguration())) {
                row(datasets, textStyle, new String[]{teamId, projectId, text(++index)},
                    field(item, "name"), field(item, "description"), field(item, "expectedCount"), item.toString());
            }
            index = 0;
            for (JsonNode item : items(proposal.screenConfiguration())) {
                JsonNode rawId = item.get("imageFileId");
                Long imageId = ProposalExportData.imageId(item);
                ProposalExportData.Image image = imageId == null ? null : team.images().get(imageId);
                String status = rawId == null || rawId.isNull() ? "미등록"
                    : imageId == null ? "잘못된 파일 ID"
                    : image == null ? "파일 없음 또는 삭제됨" : image.status();
                row(screens, textStyle, new String[]{teamId, projectId, text(++index)},
                    field(item, "title"), field(item, "description"), field(item, "imageFileId"),
                    image == null ? "" : image.fileName(), status, item.toString());
            }
            index = 0;
            for (JsonNode item : items(proposal.externalLinks())) {
                row(links, textStyle, new String[]{teamId, projectId, text(++index)}, item.toString());
            }
            for (var section : team.sections()) {
                row(sections, textStyle, new String[]{teamId, projectId, section.type().name()}, section.assigneeId(),
                    section.assigneeName(), text(section.contentVersion()), section.completedAt() == null ? "미완료" : "완료",
                    text(section.completedAt()));
            }
        }
    }

    private static Sheet sheet(Workbook workbook, String name, String... headers) {
        Sheet sheet = workbook.createSheet(name);
        Row header = sheet.createRow(0);
        for (int i = 0; i < headers.length; i++) header.createCell(i).setCellValue(headers[i]);
        sheet.createFreezePane(0, 1);
        return sheet;
    }

    private static void body(Sheet sheet, CellStyle style, String teamId, String projectId, String field, String value) {
        row(sheet, style, new String[]{teamId, projectId, field}, value);
    }

    // 식별자는 반복하고 각 값은 이어 쓰므로 분할번호 순서대로 합치면 원문을 복원할 수 있다.
    private static void row(Sheet sheet, CellStyle style, String[] identity, String... values) {
        int[] offsets = new int[values.length];
        boolean remaining;
        int part = 1;
        do {
            Row row = sheet.createRow(sheet.getLastRowNum() + 1);
            for (int i = 0; i < identity.length; i++) cell(row, i, identity[i], style);
            cell(row, identity.length, text(part++), style);
            remaining = false;
            for (int i = 0; i < values.length; i++) {
                String value = values[i] == null ? "" : values[i];
                int end = Math.min(offsets[i] + MAX_TEXT, value.length());
                if (end < value.length() && Character.isHighSurrogate(value.charAt(end - 1))
                        && Character.isLowSurrogate(value.charAt(end))) end--;
                cell(row, identity.length + 1 + i, value.substring(offsets[i], end), style);
                offsets[i] = end;
                remaining |= end < value.length();
            }
        } while (remaining);
    }

    private static void cell(Row row, int column, String value, CellStyle style) {
        Cell cell = row.createCell(column);
        cell.setCellValue(value == null ? "" : value);
        if (value != null && !value.isEmpty() && "=+-@".indexOf(value.charAt(0)) >= 0) {
            cell.setCellStyle(style);
        }
    }

    private static Iterable<JsonNode> items(JsonNode node) {
        if (node == null || node.isNull()) return List.of();
        return node.isArray() ? node : List.of(node);
    }

    private static String field(JsonNode node, String name) {
        JsonNode value = node.get(name);
        return value == null || value.isNull() ? "" : value.isValueNode() ? value.asText() : value.toString();
    }

    private static String text(Object value) {
        return value == null ? "" : value.toString();
    }
}
