package kgu.developers.admin.export.pdf;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Semaphore;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;

import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.Image;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;

public final class PdfTemplate implements AutoCloseable {
    private static final byte[] FONT_BYTES = loadFont();
    private static final int MAX_IMAGE_DIMENSION = 4_096;
    private static final long MAX_IMAGE_PIXELS = 16_000_000L;
    private static final int MAX_PDF_IMAGE_DIMENSION = 1_600;
    // DB 조회와 별도로 디코딩·변환의 임시 버퍼가 동시에 쌓이지 않게 한다.
    private static final Semaphore IMAGE_PROCESSING_PERMIT = new Semaphore(1, true);

    private final Document document;
    private final Font titleFont;
    private final Font headingFont;
    private final Font labelFont;
    private final Font bodyFont;

    private PdfTemplate(Document document) throws DocumentException, IOException {
        this.document = document;
        BaseFont base = BaseFont.createFont("NanumGothic-Regular.ttf", BaseFont.IDENTITY_H,
                BaseFont.EMBEDDED, true, FONT_BYTES, null);
        titleFont = new Font(base, 18, Font.BOLD);
        headingFont = new Font(base, 12, Font.BOLD);
        labelFont = new Font(base, 10, Font.BOLD);
        bodyFont = new Font(base, 10.5f);
    }

    public static byte[] render(String title, String failureMessage, Content content) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document document = new Document(PageSize.A4, 50, 50, 50, 50);
        try {
            PdfWriter.getInstance(document, out);
            try (PdfTemplate pdf = new PdfTemplate(document)) {
                document.addTitle(text(title));
                document.open();
                content.write(pdf);
            }
        } catch (DocumentException | IOException e) {
            throw new IllegalStateException(failureMessage, e);
        }
        return out.toByteArray();
    }

    @Override
    public void close() {
        if (document.isOpen()) document.close();
    }

    @FunctionalInterface
    public interface Content {
        void write(PdfTemplate pdf) throws DocumentException, IOException;
    }

    public void title(String value) throws DocumentException {
        Paragraph title = new Paragraph(text(value), titleFont);
        title.setSpacingAfter(12);
        document.add(title);
    }

    public void heading(String value) throws DocumentException {
        Paragraph heading = new Paragraph(text(value), headingFont);
        heading.setSpacingBefore(10);
        heading.setSpacingAfter(4);
        document.add(heading);
    }

    public void paragraph(Object value) throws DocumentException {
        Paragraph paragraph = new Paragraph(text(value), bodyFont);
        paragraph.setLeading(16);
        document.add(paragraph);
    }

    public void field(String label, Object value) throws DocumentException {
        heading(label);
        paragraph(value);
    }

    public PdfPTable table(float[] widths, String... headers) {
        PdfPTable table = new PdfPTable(widths);
        table.setWidthPercentage(100);
        for (String header : headers) table.addCell(cell(header, labelFont));
        if (headers.length > 0) table.setHeaderRows(1);
        return table;
    }

    public void row(PdfPTable table, Object... values) {
        for (Object value : values) table.addCell(cell(value, bodyFont));
    }

    public void labeledRow(PdfPTable table, String label, Object value) {
        table.addCell(cell(label, labelFont));
        table.addCell(cell(value, bodyFont));
    }

    public void addTable(PdfPTable table) throws DocumentException {
        document.add(table);
    }

    public record ParsedImage(Image image, String status) { }

    public static ParsedImage parseImage(byte[] bytes) {
        try {
            IMAGE_PROCESSING_PERMIT.acquire();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CancellationException("이미지 처리 대기가 중단되었습니다.");
        }
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) return new ParsedImage(null, "이미지 해석 실패");
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, false, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0) return new ParsedImage(null, "이미지 해석 실패");
                // 제출물로 업로드한 파일도 참조할 수 있으므로 디코딩 전에 화면 이미지 업로드와 같은 제한을 적용한다.
                if (width > MAX_IMAGE_DIMENSION || height > MAX_IMAGE_DIMENSION
                        || (long) width * height > MAX_IMAGE_PIXELS) {
                    return new ParsedImage(null, "이미지 크기 초과");
                }
                if (Math.max(width, height) > MAX_PDF_IMAGE_DIMENSION) {
                    // 전체 해상도를 디코딩한 뒤 줄이면 동시 PDF 생성 시 힙을 소진할 수 있다.
                    int sample = (Math.max(width, height) + MAX_PDF_IMAGE_DIMENSION - 1) / MAX_PDF_IMAGE_DIMENSION;
                    var param = reader.getDefaultReadParam();
                    param.setSourceSubsampling(sample, sample, 0, 0);
                    return new ParsedImage(Image.getInstance(reader.read(0, param), null), "확인됨");
                }
            } finally {
                reader.dispose();
            }
            return new ParsedImage(Image.getInstance(bytes), "확인됨");
        } catch (IOException | RuntimeException e) {
            return new ParsedImage(null, "이미지 해석 실패");
        } finally {
            IMAGE_PROCESSING_PERMIT.release();
        }
    }

    public void image(Image image) throws DocumentException {
        image.scaleToFit(document.right() - document.left(), document.top() - document.bottom());
        document.add(image);
    }

    private static PdfPCell cell(Object value, Font font) {
        PdfPCell cell = new PdfPCell(new Phrase(text(value), font));
        cell.setPadding(5);
        cell.setLeading(0, 1.3f);
        cell.setBorderWidth(0.5f);
        cell.setHorizontalAlignment(Element.ALIGN_LEFT);
        return cell;
    }

    private static String text(Object value) {
        return value == null ? "" : value.toString();
    }

    private static byte[] loadFont() {
        try (InputStream input = PdfTemplate.class.getResourceAsStream("/fonts/NanumGothic-Regular.ttf")) {
            if (input == null) throw new IllegalStateException("PDF용 한글 폰트를 찾을 수 없습니다.");
            return input.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
