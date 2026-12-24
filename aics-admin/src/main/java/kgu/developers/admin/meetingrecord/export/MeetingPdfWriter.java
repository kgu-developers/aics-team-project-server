package kgu.developers.admin.meetingrecord.export;

import java.util.List;

import com.lowagie.text.DocumentException;
import com.lowagie.text.pdf.PdfPTable;
import kgu.developers.admin.export.pdf.PdfTemplate;
import kgu.developers.domain.meetingrecord.application.query.MeetingExportData.ActionRow;
import kgu.developers.domain.meetingrecord.application.query.MeetingExportData.RecordRow;
import kgu.developers.domain.meetingrecord.domain.MeetingActionStatus;

public final class MeetingPdfWriter {
    private MeetingPdfWriter() { }

    public static byte[] render(RecordRow record, List<ActionRow> actions) {
        return PdfTemplate.render(record.title(), "회의록 PDF를 만들지 못했습니다.", pdf -> {
            pdf.title(record.title());
            PdfPTable meta = pdf.table(new float[] {1.2f, 5f});
            meta.setSpacingAfter(14);
            pdf.labeledRow(meta, "회의록 ID", String.valueOf(record.recordId()));
            pdf.labeledRow(meta, "팀", record.teamName());
            pdf.labeledRow(meta, "단계", MeetingExportSheetWriter.phaseLabel(record.phase()));
            pdf.labeledRow(meta, "회의 일시", MeetingExportSheetWriter.format(record.meetingAt()));
            pdf.labeledRow(meta, "장소", record.location());
            pdf.labeledRow(meta, "작성자", MeetingExportSheetWriter.person(record.author()));
            pdf.labeledRow(meta, "참석자", String.join(", ", record.participants().stream()
                    .map(MeetingExportSheetWriter::person).toList()));
            pdf.labeledRow(meta, "연결된 마일스톤", String.join(", ", record.milestoneTitles()));
            pdf.addTable(meta);

            pdf.paragraph(record.content());

            if (!actions.isEmpty()) {
                addActions(pdf, actions);
            }
        });
    }

    // 액션플랜 장문도 PDF에는 전체를 싣는다.
    private static void addActions(PdfTemplate pdf, List<ActionRow> actions) throws DocumentException {
        pdf.heading("액션플랜");
        PdfPTable table = pdf.table(new float[] {2.8f, 4.6f, 1.6f, 2.4f}, "담당자", "내용", "상태", "마감");
        for (ActionRow action : actions) {
            pdf.row(table, MeetingExportSheetWriter.person(action.assignee()), action.content(),
                    statusLabel(action.status()), MeetingExportSheetWriter.format(action.dueAt()));
        }
        pdf.addTable(table);
    }

    private static String statusLabel(MeetingActionStatus status) {
        if (status == null) {
            return "";
        }
        return switch (status) {
            case TODO -> "할 일";
            case IN_PROGRESS -> "진행 중";
            case DONE -> "완료";
        };
    }
}
