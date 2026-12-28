package proposal.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.never;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;

import javax.imageio.ImageIO;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lowagie.text.pdf.PdfName;
import com.lowagie.text.pdf.PdfDictionary;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import kgu.developers.admin.proposal.application.ProposalPdfWriter;
import kgu.developers.domain.fileobject.domain.FileStorage;
import kgu.developers.domain.project.application.query.ProposalExportData;
import kgu.developers.domain.project.domain.ApprovalStatus;
import kgu.developers.domain.project.domain.ProposalSectionType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ProposalPdfWriterTest {
    private final FileStorage storage = mock(FileStorage.class);

    @Test
    void rendersKoreanProposalAndCurrentConsentWithoutTruncatingLongBody() throws Exception {
        var team = sample(1L, "가나다라마바사 ".repeat(6_000) + "설명끝문장", "[]", Map.of());
        byte[] pdf = render(team);
        try (PdfReader reader = new PdfReader(pdf)) {
            assertThat(reader.getNumberOfPages()).isGreaterThan(1);
        }
        assertThat(textOf(pdf).replaceAll("\\s", "")).contains("프로젝트제안서", "설명끝문장", "제안제목", "목표",
                "팀규칙", "회의일정", "진행일정", "데이터구성", "데이터명", "예상개수", "학습로그", "로그설명", "약1만건", "김학생", "현재리비전미동의", "작성현황", "https://example.com");
        verifyNoMoreInteractions(storage);
    }

    @Test
    void embedsOnlyValidatedImagesAndDescribesMissingAndRejectedImages() throws Exception {
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB), "png", png);
        given(storage.download("screen-key")).willReturn(new ByteArrayInputStream(png.toByteArray()));
        var team = sample(1L, "본문", """
                [{"title":"메인 화면","description":"화면 설명","imageFileId":1},
                 {"imageFileId":2},{"imageFileId":3},{"imageFileId":"4"},{}]
                """, Map.of(1L, new ProposalExportData.Image("screen.png", "확인됨", "screen-key"),
                2L, new ProposalExportData.Image(null, "팀 소유권 없음", null)));
        byte[] pdf = render(team);
        assertThat(textOf(pdf)).contains("메인 화면", "화면 설명", "screen.png", "팀 소유권 없음", "파일 없음 또는 삭제됨", "잘못된 파일 ID", "미등록");
        try (PdfReader reader = new PdfReader(pdf)) {
            boolean foundImage = false;
            for (int page = 1; page <= reader.getNumberOfPages(); page++) {
                var resources = reader.getPageN(page).getAsDict(PdfName.RESOURCES);
                var objects = resources.getAsDict(PdfName.XOBJECT);
                if (objects != null) {
                    for (var key : objects.getKeys()) {
                        foundImage |= PdfName.IMAGE.equals(((PdfDictionary) PdfReader.getPdfObject(objects.get(key))).getAsName(PdfName.SUBTYPE));
                    }
                }
            }
            assertThat(foundImage).isTrue();
        }
        verify(storage).download("screen-key");
        verifyNoMoreInteractions(storage);
    }

    @Test
    void corruptImageIsDescribedInsteadOfAbortingPdf() throws Exception {
        given(storage.download("bad-key")).willReturn(new ByteArrayInputStream(new byte[]{1, 2, 3}));
        var team = sample(1L, "본문", "[{\"imageFileId\":1}]",
                Map.of(1L, new ProposalExportData.Image("bad.png", "확인됨", "bad-key")));
        assertThat(textOf(render(team))).contains("bad.png / 이미지 해석 실패")
                .doesNotContain("bad.png / 확인됨");
    }

    @ParameterizedTest
    @CsvSource({"4097, 1", "1, 4097", "4001, 4000", "12000, 12000", "20000, 20000"})
    void oversizedImageIsRejectedBeforeDecodingAndPdfContinues(int width, int height) throws Exception {
        // 픽셀 데이터 없이 헤더만 제공해 디코딩에 진입하면 해석 실패가 되도록 한다.
        ByteBuffer png = ByteBuffer.allocate(33);
        png.putLong(0x89504E470D0A1A0AL).putInt(13).putInt(0x49484452);
        png.putInt(width).putInt(height).put(new byte[]{8, 2, 0, 0, 0});
        CRC32 crc = new CRC32();
        crc.update(png.array(), 12, 17);
        png.putInt((int) crc.getValue());
        given(storage.download("large-key")).willReturn(new ByteArrayInputStream(png.array()));
        var team = sample(1L, "본문", "[{\"imageFileId\":1},{\"title\":\"다음 화면\"}]",
                Map.of(1L, new ProposalExportData.Image("large.png", "확인됨", "large-key")));

        byte[] pdf = render(team);

        assertThat(textOf(pdf)).contains("large.png / 이미지 크기 초과", "다음 화면")
                .doesNotContain("이미지 해석 실패");
        try (PdfReader reader = new PdfReader(pdf)) {
            for (int page = 1; page <= reader.getNumberOfPages(); page++) {
                assertThat(reader.getPageN(page).getAsDict(PdfName.RESOURCES).getAsDict(PdfName.XOBJECT))
                        .isNull();
            }
        }
    }

    @Test
    void storageFailureStillAbortsPdf() {
        given(storage.download("key")).willThrow(new IllegalStateException("storage failed"));
        assertThatThrownBy(() -> render(sample(1L, "본문", "[{\"imageFileId\":1}]",
                Map.of(1L, new ProposalExportData.Image("screen.png", "확인됨", "key")))))
                .isInstanceOf(IllegalStateException.class).hasMessage("storage failed");
    }

    @Test
    void nullOptionalValuesStillProducePdf() throws Exception {
        var proposal = new ProposalExportData.Proposal(11L, null, null, null, null, null, null, null,
                null, null, null, null, 0, null, null);
        var team = new ProposalExportData(7L, 1L, null, null, null, proposal, List.of(), List.of(), Map.of(), 2);
        assertThat(textOf(render(team))).contains("미완료", "최소 ID 11", "나머지 제안서 및 승인 이력은 제외됨");
    }

    @Test
    void oversizedStreamStopsAtByteBudgetAndIsClosedWithoutDecoding() throws Exception {
        var input = new InputStream() {
            int bytesRead;
            boolean closed;
            boolean aborted;

            @Override
            public int read() {
                if (bytesRead == 50 * 1024 * 1024) return -1;
                bytesRead++;
                return 0;
            }

            @Override
            public int read(byte[] bytes, int offset, int length) {
                if (length == 0) return 0;
                int count = Math.min(length, 50 * 1024 * 1024 - bytesRead);
                if (count == 0) return -1;
                Arrays.fill(bytes, offset, offset + count, (byte) 0);
                bytesRead += count;
                return count;
            }

            @Override
            public void close() {
                if (!aborted) {
                    byte[] buffer = new byte[8192];
                    while (read(buffer, 0, buffer.length) != -1) { }
                }
                closed = true;
            }
        };
        given(storage.download("large-key")).willReturn(input);
        doAnswer(call -> { input.aborted = true; return null; }).when(storage).abortDownload(input);
        var team = sample(1L, "본문", "[{\"imageFileId\":1},{\"title\":\"다음 화면\"}]",
                Map.of(1L, new ProposalExportData.Image("large.png", "확인됨", "large-key")));

        assertThat(textOf(render(team))).contains("large.png / 이미지 파일 크기 초과", "다음 화면")
                .doesNotContain("이미지 해석 실패");
        assertThat(input.bytesRead).isEqualTo(10 * 1024 * 1024 + 1);
        assertThat(input.aborted).isTrue();
        assertThat(input.closed).isTrue();
        verify(storage).abortDownload(input);
    }

    @Test
    void imageExactlyAtByteBudgetIsStillParsed() throws Exception {
        var png = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB), "png", png);
        byte[] bytes = Arrays.copyOf(png.toByteArray(), 10 * 1024 * 1024);
        given(storage.download("boundary-key")).willReturn(new ByteArrayInputStream(bytes));
        var team = sample(1L, "본문", "[{\"imageFileId\":1}]",
                Map.of(1L, new ProposalExportData.Image("boundary.png", "확인됨", "boundary-key")));

        assertThat(textOf(render(team))).contains("boundary.png / 확인됨")
                .doesNotContain("이미지 파일 크기 초과", "이미지 해석 실패");
        verify(storage, never()).abortDownload(org.mockito.ArgumentMatchers.any(InputStream.class));
    }

    @Test
    void abortFailureStillAbortsPdfAndClosesStream() throws Exception {
        var failure = new IOException("abort failed");
        var input = new ByteArrayInputStream(new byte[10 * 1024 * 1024 + 1]) {
            boolean closed;

            @Override
            public void close() { closed = true; }
        };
        given(storage.download("large-key")).willReturn(input);
        doThrow(failure).when(storage).abortDownload(input);
        var team = sample(1L, "본문", "[{\"imageFileId\":1}]",
                Map.of(1L, new ProposalExportData.Image("large.png", "확인됨", "large-key")));

        assertThatThrownBy(() -> render(team)).isInstanceOf(IllegalStateException.class).hasCause(failure);
        assertThat(input.closed).isTrue();
    }

    @Test
    void streamReadFailureStillAbortsPdfAndClosesStream() throws Exception {
        var failure = new IOException("read failed");
        var input = new InputStream() {
            boolean closed;

            @Override
            public int read() throws IOException { throw failure; }

            @Override
            public void close() { closed = true; }
        };
        given(storage.download("key")).willReturn(input);
        var team = sample(1L, "본문", "[{\"imageFileId\":1}]",
                Map.of(1L, new ProposalExportData.Image("screen.png", "확인됨", "key")));

        assertThatThrownBy(() -> render(team)).isInstanceOf(IllegalStateException.class).hasCause(failure);
        assertThat(input.closed).isTrue();
    }

    private byte[] render(ProposalExportData team) {
        return ProposalPdfWriter.render(team, storage, team.images()::get);
    }

    static ProposalExportData sample(long teamId, String description, String screens,
            Map<Long, ProposalExportData.Image> images) throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        var proposal = new ProposalExportData.Proposal(11L, 12L, "제안 제목", description, "목표",
                mapper.readTree("[{\"name\":\"학습 로그\",\"description\":\"로그 설명\",\"expectedCount\":\"약 1만 건\"}]"),
                mapper.readTree(screens), "https://github.com/example", mapper.readTree("[\"https://example.com\"]"),
                "진행 일정", ApprovalStatus.REVISION_REQUESTED, null, 3L, null, null);
        return new ProposalExportData(7L, teamId, "동일한 팀명/../", "팀 규칙", "회의 일정", proposal,
                List.of(new ProposalExportData.Member("00123", "김학생", true, "개발", null)),
                List.of(new ProposalExportData.Section(ProposalSectionType.TOPIC, null, null, null, null)), images, 1);
    }

    static String textOf(byte[] pdf) throws Exception {
        try (PdfReader reader = new PdfReader(pdf)) {
            PdfTextExtractor extractor = new PdfTextExtractor(reader);
            StringBuilder text = new StringBuilder();
            for (int page = 1; page <= reader.getNumberOfPages(); page++) {
                text.append(extractor.getTextFromPage(page)).append('\n');
            }
            return text.toString();
        }
    }
}
