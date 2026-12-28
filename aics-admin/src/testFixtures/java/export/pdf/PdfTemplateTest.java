package export.pdf;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.awt.image.IndexColorModel;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import javax.imageio.ImageIO;

import com.lowagie.text.PageSize;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import kgu.developers.admin.export.pdf.PdfTemplate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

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

    @ParameterizedTest
    @CsvSource({"1600,1,1600,1", "1601,1,801,1", "1,1601,1,801", "4096,1,1366,1",
            "2000,1000,1000,500", "1000,2000,500,1000"})
    void largeImagesAreSubsampledAndSmallImagesKeepTheirDimensions(
            int width, int height, int expectedWidth, int expectedHeight) throws Exception {
        var result = PdfTemplate.parseImage(imageBytes(width, height, "png"));

        assertThat(result.status()).isEqualTo("확인됨");
        assertThat(result.image()).isNotNull();
        assertThat(result.image().getWidth()).isEqualTo((float) expectedWidth);
        assertThat(result.image().getHeight()).isEqualTo((float) expectedHeight);
    }

    @ParameterizedTest
    @ValueSource(strings = {"png", "jpeg", "gif", "bmp"})
    void subsamplingSupportsEveryAllowedImageFormat(String format) throws Exception {
        var result = PdfTemplate.parseImage(imageBytes(2000, 1000, format));

        assertThat(result.status()).isEqualTo("확인됨");
        assertThat(result.image().getWidth()).isEqualTo(1000f);
        assertThat(result.image().getHeight()).isEqualTo(500f);
    }

    @Test
    void subsampledPngKeepsPartialTransparency() throws Exception {
        var result = PdfTemplate.parseImage(imageBytes(2000, 1000, "png"));

        assertThat(result.status()).isEqualTo("확인됨");
        assertThat(result.image().getImageMask()).isNotNull();
        assertThat(result.image().getImageMask().getWidth()).isEqualTo(1000f);
        assertThat(result.image().getImageMask().getHeight()).isEqualTo(500f);
    }

    @Test
    void ignoringOptionalMetadataKeepsPalettePngTransparency() throws Exception {
        var palette = new IndexColorModel(8, 3,
                new byte[]{0, 40, 90}, new byte[]{0, 90, (byte) 170}, new byte[]{0, (byte) 170, 40},
                new byte[]{0, (byte) 128, (byte) 255});
        var image = new BufferedImage(2000, 2, BufferedImage.TYPE_BYTE_INDEXED, palette);
        image.getRaster().setSample(0, 0, 0, 1);
        image.getRaster().setSample(2, 0, 0, 2);
        var bytes = new ByteArrayOutputStream();
        assertThat(ImageIO.write(image, "png", bytes)).isTrue();

        var result = PdfTemplate.parseImage(bytes.toByteArray());

        assertThat(result.status()).isEqualTo("확인됨");
        assertThat(result.image().getWidth()).isEqualTo(1000f);
        assertThat(result.image().getHeight()).isEqualTo(1f);
        assertThat(result.image().getImageMask()).isNotNull();
        assertThat(result.image().getImageMask().getRawData()).startsWith((byte) 128, (byte) 255, (byte) 0);
    }

    @Test
    void interruptedImageProcessingPreservesCancellationAndAllowsFollowingImages() throws Exception {
        byte[] bytes = imageBytes(10, 10, "png");
        var executor = Executors.newSingleThreadExecutor();
        try {
            executor.submit(() -> {
                Thread.currentThread().interrupt();
                try {
                    assertThatThrownBy(() -> PdfTemplate.parseImage(bytes)).isInstanceOf(CancellationException.class);
                    assertThat(Thread.currentThread().isInterrupted()).isTrue();
                } finally {
                    Thread.interrupted();
                }
            }).get(5, TimeUnit.SECONDS);
            assertThat(executor.submit(() -> PdfTemplate.parseImage(bytes)).get(5, TimeUnit.SECONDS).status())
                    .isEqualTo("확인됨");
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    private byte[] imageBytes(int width, int height, String format) throws IOException {
        var image = new BufferedImage(width, height,
                "png".equals(format) ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        try {
            graphics.setColor(new Color(40, 90, 170, 128));
            graphics.fillRect(0, 0, width, height);
        } finally {
            graphics.dispose();
        }
        var bytes = new ByteArrayOutputStream();
        assertThat(ImageIO.write(image, format, bytes)).isTrue();
        return bytes.toByteArray();
    }
}
