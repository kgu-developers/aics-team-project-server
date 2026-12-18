package kgu.developers.admin.team.application;

import static java.util.stream.Collectors.joining;

import java.util.List;
import kgu.developers.admin.export.application.ExportRows;
import kgu.developers.domain.team.application.query.TeamExportData;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;

public final class TeamExportSheetWriter {
    private TeamExportSheetWriter() { }

    public static void write(Workbook workbook, List<TeamExportData> data) {
        CellStyle quoteStyle = workbook.createCellStyle();
        quoteStyle.setQuotePrefixed(true);
        Sheet teams = sheet(workbook, "팀현황", "분반 ID", "팀 ID", "분할번호", "팀명", "팀 상태", "현재 팀원 수",
            "팀장 수", "팀장 명단", "팀 운영규칙", "정기 회의일정", "팀 레코드 생성 시각", "팀 레코드 수정 시각");
        Sheet members = sheet(workbook, "팀원명단", "분반 ID", "팀 ID", "팀원 ID", "분할번호", "팀명", "학번", "이름",
            "전공", "학년", "이메일", "전화번호", "팀장 여부", "프로젝트 역할", "수강 역할", "수강 상태", "회원 상태",
            "소속 레코드 생성 시각", "소속 레코드 수정 시각");
        for (TeamExportData team : data) {
            var leaders = team.members().stream().filter(TeamExportData.Member::leader).toList();
            ExportRows.write(teams, quoteStyle, new String[]{text(team.sectionId()), text(team.teamId())},
                team.teamName(), text(team.status()), text(team.members().size()), text(leaders.size()),
                leaders.stream().map(member -> member.studentNumber() + (member.name() == null || member.name().isEmpty()
                    ? "" : " " + member.name())).collect(joining("\n")),
                team.kickoffRule(), team.meetingSchedule(), text(team.createdAt()), text(team.updatedAt()));
            for (var member : team.members()) {
                ExportRows.write(members, quoteStyle,
                    new String[]{text(team.sectionId()), text(team.teamId()), text(member.id())},
                    team.teamName(), member.studentNumber(), member.name(), member.major(), member.grade(), member.email(), member.phone(),
                    member.leader() ? "팀장" : "팀원", member.projectRole(), member.enrollmentRole(), member.enrollmentStatus(),
                    member.userStatus(), text(member.createdAt()), text(member.updatedAt()));
            }
        }
    }

    private static Sheet sheet(Workbook workbook, String name, String... headers) {
        Sheet sheet = workbook.createSheet(name);
        Row row = sheet.createRow(0);
        for (int i = 0; i < headers.length; i++) row.createCell(i).setCellValue(headers[i]);
        sheet.createFreezePane(0, 1);
        return sheet;
    }

    private static String text(Object value) {
        return value == null ? "" : value.toString();
    }
}
