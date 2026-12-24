package export.pdf;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;

import com.lowagie.text.PageSize;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import kgu.developers.admin.export.pdf.PdfTemplate;
import org.junit.jupiter.api.Test;

class PdfTemplateTest {
    @Test
    void rendersSharedStylesAndMetadataOnA4() throws Exception {
        byte[] bytes = PdfTemplate.render("문서 메타 제목", "생성 실패", pdf -> {
            pdf.title("공통 제목");
            pdf.field("소제목", "첫째 줄\n둘째 줄");
            var table = pdf.table(new float[]{1, 2}, "항목", "내용");
            pdf.row(table, "상태", "완료");
            pdf.row(table, "빈 값", null);
            pdf.addTable(table);
        });
        try (PdfReader reader = new PdfReader(bytes)) {
            assertThat(reader.getInfo().get("Title")).isEqualTo("문서 메타 제목");
            assertThat(reader.getPageSize(1).getWidth()).isEqualTo(PageSize.A4.getWidth());
            assertThat(reader.getPageSize(1).getHeight()).isEqualTo(PageSize.A4.getHeight());
            assertThat(new PdfTextExtractor(reader).getTextFromPage(1))
                    .contains("공통 제목", "소제목", "첫째 줄", "둘째 줄", "항목", "내용", "완료", "빈 값");
        }
    }

    @Test
    void preservesFailureBeforeFirstPageWhenDocumentCleanupAlsoFails() {
        IOException failure = new IOException("파일 읽기 실패");
        assertThatThrownBy(() -> PdfTemplate.render("제목", "문서 생성 실패", pdf -> { throw failure; }))
                .isInstanceOf(IllegalStateException.class).hasMessage("문서 생성 실패").hasCause(failure);
        RuntimeException runtime = new IllegalStateException("저장소 실패");
        assertThatThrownBy(() -> PdfTemplate.render("제목", "문서 생성 실패", pdf -> { throw runtime; }))
                .isSameAs(runtime);
    }
}
