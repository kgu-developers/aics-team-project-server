package kgu.developers.admin.topiccandidate.application;

import java.util.List;
import kgu.developers.admin.export.application.ExportRows;
import kgu.developers.domain.topicCandidate.application.query.TopicExportData;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;

public final class TopicExportSheetWriter {
    private TopicExportSheetWriter() { }

    public static void write(Workbook workbook, List<TopicExportData> data) {
        CellStyle textStyle = workbook.createCellStyle();
        textStyle.setQuotePrefixed(true);
        Sheet summary = sheet(workbook, "주제선정현황", "팀 ID", "분할번호", "팀명", "활성 팀원 수", "유효 후보 수", "유효 득표 수",
            "프로젝트 ID", "현재 제목", "연결 후보 ID", "후보 연결 상태", "저장된 승인 상태", "제안서 리비전",
            "동의 인원", "동의 대상 인원", "제안 완료 여부", "제안 완료 시각", "내보내기 유의사항");
        Sheet candidates = sheet(workbook, "주제후보", "팀 ID", "후보 ID", "분할번호", "제목", "설명", "제안자 학번", "제안자 이름",
            "현재 프로젝트 연결 여부", "유효 득표 수", "생성 시각", "수정 시각");
        Sheet votes = sheet(workbook, "주제투표", "팀 ID", "투표 ID", "분할번호", "후보 ID", "후보 제목", "투표자 학번", "투표자 이름",
            "레코드 생성 시각", "최근 변경 시각");
        Sheet approvals = sheet(workbook, "주제승인현황(제안서동의)", "팀 ID", "프로젝트 ID", "학번", "분할번호", "이름", "팀장 여부",
            "제안서 리비전", "동의 레코드 ID", "동의 시각", "동의 상태");
        for (TopicExportData team : data) {
            var project = team.project();
            String teamId = text(team.teamId());
            String projectId = project == null ? "" : text(project.id());
            long agreed = team.approvals().stream().filter(approval -> approval.id() != null).count();
            ExportRows.write(summary, textStyle, new String[]{teamId}, team.teamName(), text(team.approvals().size()),
                text(team.candidates().size()), text(team.votes().size()), projectId, project == null ? "" : project.title(),
                project == null ? "" : text(project.candidateId()), project == null ? "프로젝트 없음" : project.candidateStatus(),
                project == null || project.status() == null ? "" : project.status().getDescription(),
                project == null ? "" : text(project.revision()), text(agreed), project == null ? "0" : text(team.approvals().size()),
                project == null ? "프로젝트 없음" : project.completedAt() == null ? "미완료" : "완료",
                project == null ? "" : text(project.completedAt()), team.activeProjectCount() > 1
                    ? "활성 프로젝트 " + team.activeProjectCount() + "건 중 최소 ID " + projectId
                        + "만 내보냄. 나머지 " + (team.activeProjectCount() - 1) + "건의 주제 선정 및 승인 이력은 제외됨."
                    : "");
            for (var candidate : team.candidates()) {
                ExportRows.write(candidates, textStyle, new String[]{teamId, text(candidate.id())}, candidate.title(), candidate.description(),
                    candidate.proposerId(), candidate.proposerName(), candidate.selected() ? "연결됨" : "연결 안 됨",
                    text(candidate.voteCount()), text(candidate.createdAt()), text(candidate.updatedAt()));
            }
            for (var vote : team.votes()) {
                ExportRows.write(votes, textStyle, new String[]{teamId, text(vote.id())}, text(vote.candidateId()), vote.candidateTitle(),
                    vote.voterId(), vote.voterName(), text(vote.createdAt()), text(vote.updatedAt()));
            }
            for (var approval : team.approvals()) {
                ExportRows.write(approvals, textStyle, new String[]{teamId, projectId, approval.userId()}, approval.name(),
                    approval.leader() ? "팀장" : "팀원", project == null ? "" : text(project.revision()), text(approval.id()),
                    text(approval.approvedAt()), project == null ? "프로젝트 없음" : approval.id() == null ? "미동의" : "동의");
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

    private static String text(Object value) {
        return value == null ? "" : value.toString();
    }
}
