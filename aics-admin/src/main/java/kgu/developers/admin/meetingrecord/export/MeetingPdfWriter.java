package kgu.developers.admin.meetingrecord.export;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;

import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;

import kgu.developers.domain.meetingrecord.application.query.MeetingExportData.ActionRow;
import kgu.developers.domain.meetingrecord.application.query.MeetingExportData.RecordRow;
import kgu.developers.domain.meetingrecord.domain.MeetingActionStatus;

// 회의록 한 건과 그 회의의 액션플랜을 교수님이 바로 읽을 수 있는 PDF 한 파일로 만든다.
// 엑셀 셀 한 칸(32,767자)에 다 담기지 않는 본문도 여기서는 잘리지 않는다.
public final class MeetingPdfWriter {
    private static final String FONT_RESOURCE = "/fonts/NanumGothic-Regular.ttf";
    // 폰트 파일(약 2MB)은 한 번만 읽어 두고 문서마다 쓴다. PDF에는 실제로 쓴 글자만 포함된다.
    private static final byte[] FONT_BYTES = loadFont();

    private MeetingPdfWriter() {
    }

    public static byte[] render(RecordRow record, List<ActionRow> actions) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document document = new Document(PageSize.A4, 50, 50, 50, 50);
        try {
            PdfWriter.getInstance(document, out);
            BaseFont base = BaseFont.createFont(
                    "NanumGothic-Regular.ttf", BaseFont.IDENTITY_H, BaseFont.EMBEDDED, true, FONT_BYTES, null);
            Font titleFont = new Font(base, 18, Font.BOLD);
            Font labelFont = new Font(base, 10, Font.BOLD);
            Font bodyFont = new Font(base, 10.5f);

            document.addTitle(valueOrEmpty(record.title()));
            document.open();

            Paragraph title = new Paragraph(valueOrEmpty(record.title()), titleFont);
            title.setSpacingAfter(12);
            document.add(title);

            PdfPTable meta = new PdfPTable(new float[] {1.2f, 5f});
            meta.setWidthPercentage(100);
            meta.setSpacingAfter(14);
            addRow(meta, "회의록 ID", String.valueOf(record.recordId()), labelFont, bodyFont);
            addRow(meta, "팀", record.teamName(), labelFont, bodyFont);
            addRow(meta, "단계", MeetingExportSheetWriter.phaseLabel(record.phase()), labelFont, bodyFont);
            addRow(meta, "회의 일시", MeetingExportSheetWriter.format(record.meetingAt()), labelFont, bodyFont);
            addRow(meta, "장소", record.location(), labelFont, bodyFont);
            addRow(meta, "작성자", MeetingExportSheetWriter.person(record.author()), labelFont, bodyFont);
            addRow(meta, "참석자", String.join(", ", record.participants().stream()
                    .map(MeetingExportSheetWriter::person).toList()), labelFont, bodyFont);
            addRow(meta, "연결된 마일스톤", String.join(", ", record.milestoneTitles()), labelFont, bodyFont);
            document.add(meta);

            Paragraph body = new Paragraph(valueOrEmpty(record.content()), bodyFont);
            body.setLeading(16);
            document.add(body);

            if (!actions.isEmpty()) {
                addActions(document, actions, labelFont, bodyFont);
            }
        } catch (DocumentException | IOException e) {
            throw new IllegalStateException("회의록 PDF를 만들지 못했습니다.", e);
        } finally {
            if (document.isOpen()) {
                document.close();
            }
        }
        return out.toByteArray();
    }

    // 액션플랜 내용은 길이 제한이 없어 엑셀 한 칸에서는 잘릴 수 있으므로, 여기에 전체를 싣는다.
    private static void addActions(Document document, List<ActionRow> actions, Font labelFont, Font bodyFont)
            throws DocumentException {
        Paragraph heading = new Paragraph("액션플랜", labelFont);
        heading.setSpacingBefore(16);
        heading.setSpacingAfter(6);
        document.add(heading);

        PdfPTable table = new PdfPTable(new float[] {2.8f, 4.6f, 1.6f, 2.4f});
        table.setWidthPercentage(100);
        for (String header : List.of("담당자", "내용", "상태", "마감")) {
            table.addCell(cell(header, labelFont));
        }
        table.setHeaderRows(1);
        for (ActionRow action : actions) {
            table.addCell(cell(MeetingExportSheetWriter.person(action.assignee()), bodyFont));
            table.addCell(cell(valueOrEmpty(action.content()), bodyFont));
            table.addCell(cell(statusLabel(action.status()), bodyFont));
            table.addCell(cell(MeetingExportSheetWriter.format(action.dueAt()), bodyFont));
        }
        document.add(table);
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

    private static void addRow(PdfPTable table, String label, String value, Font labelFont, Font bodyFont) {
        table.addCell(cell(label, labelFont));
        table.addCell(cell(valueOrEmpty(value), bodyFont));
    }

    private static PdfPCell cell(String text, Font font) {
        PdfPCell cell = new PdfPCell(new Phrase(text, font));
        cell.setPadding(5);
        cell.setLeading(0, 1.3f);
        cell.setBorderWidth(0.5f);
        cell.setHorizontalAlignment(Element.ALIGN_LEFT);
        return cell;
    }

    private static String valueOrEmpty(String value) {
        return value == null ? "" : value;
    }

    private static byte[] loadFont() {
        try (InputStream in = MeetingPdfWriter.class.getResourceAsStream(FONT_RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("PDF용 한글 폰트를 찾을 수 없습니다: " + FONT_RESOURCE);
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
