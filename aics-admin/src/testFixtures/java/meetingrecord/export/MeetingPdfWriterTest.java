package meetingrecord.export;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;

import kgu.developers.admin.meetingrecord.export.MeetingPdfWriter;
import kgu.developers.domain.meetingrecord.application.query.MeetingExportData.ActionRow;
import kgu.developers.domain.meetingrecord.application.query.MeetingExportData.RecordRow;
import kgu.developers.domain.meetingrecord.domain.MeetingActionStatus;
import kgu.developers.domain.meetingrecord.domain.MeetingPhase;
import kgu.developers.domain.submission.application.query.SectionArtifactMember;

class MeetingPdfWriterTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 11, 10, 14, 5);
    private static final SectionArtifactMember KIM = new SectionArtifactMember("20261234", "김철수");

    @Test
    @DisplayName("한글 제목·메타 정보·본문이 PDF 안에 글자로 들어간다")
    void render_ContainsKoreanText() throws Exception {
        RecordRow record = record("1차 회의", "스프린트 계획을 논의했습니다.");

        String text = textOf(MeetingPdfWriter.render(record, List.of()));

        assertThat(text).contains("1차 회의", "1팀", "중간점검", "2026-11-10 14:05", "스터디룸",
                "20261234 김철수", "제안서 제출", "스프린트 계획을 논의했습니다.");
    }

    @Test
    @DisplayName("엑셀 한 칸 상한(32,767자)을 넘는 긴 본문도 PDF에는 끝까지 들어간다")
    void render_KeepsVeryLongContent() throws Exception {
        String content = "가나다라마바사 ".repeat(6_000) + "끝문장";

        byte[] pdf = MeetingPdfWriter.render(record("긴 회의", content), List.of());
        PdfReader reader = new PdfReader(pdf);

        assertThat(reader.getNumberOfPages()).isGreaterThan(1);
        assertThat(textOf(pdf).replace("\n", "").replace(" ", "")).endsWith("끝문장");
    }

    @Test
    @DisplayName("제목·본문·장소가 비어 있어도 PDF가 만들어진다")
    void render_HandlesNullValues() throws Exception {
        RecordRow record = new RecordRow(7L, 1L, "1팀", null, null, null, null, null, List.of(), List.of(), 0, null, null, null);

        assertThat(new PdfReader(MeetingPdfWriter.render(record, List.of())).getNumberOfPages()).isEqualTo(1);
    }

    @Test
    @DisplayName("작성자와 참석자가 다르면 둘 다 PDF에 적힌다")
    void render_WritesAuthorAndParticipantsSeparately() throws Exception {
        SectionArtifactMember park = new SectionArtifactMember("20269999", "박민수");
        RecordRow record = new RecordRow(7L, 1L, "1팀", "회의", MeetingPhase.FINAL, AT, "스터디룸", park, List.of(KIM),
                List.of(), 0, "본문", AT, AT);

        String text = textOf(MeetingPdfWriter.render(record, List.of()));

        assertThat(text).contains("작성자 20269999 박민수").contains("참석자 20261234 김철수");
    }

    @Test
    @DisplayName("본문 줄바꿈이 유지된다")
    void render_KeepsLineBreaks() throws Exception {
        String text = textOf(MeetingPdfWriter.render(record("회의", "첫째 줄\n둘째 줄"), List.of()));

        assertThat(text).containsPattern("첫째 줄\\s*\\n\\s*둘째 줄");
    }

    @Test
    @DisplayName("폰트는 쓴 글자만 포함되어 회의록 한 건 PDF가 수백 KB를 넘지 않는다(폰트 파일 약 2MB 통째 포함 방지)")
    void render_EmbedsOnlyUsedGlyphs() {
        assertThat(MeetingPdfWriter.render(record("회의", "본문"), List.of())).hasSizeLessThan(300_000);
    }

    @Test
    @DisplayName("회의록 ID와 액션플랜의 담당자·내용·상태·마감이 PDF에 들어간다")
    void render_WritesRecordIdAndActions() throws Exception {
        ActionRow action = new ActionRow(7L, "1팀", "회의", KIM, "API 문서 정리", MeetingActionStatus.TODO,
                AT.plusDays(3), AT, AT);

        String text = textOf(MeetingPdfWriter.render(record("회의", "본문"), List.of(action)));

        assertThat(text.replaceAll("\\s", "")).contains("회의록ID7", "액션플랜", "API문서정리", "할일", "2026-11-1314:05");
    }

    @Test
    @DisplayName("엑셀 한 칸 상한을 넘는 긴 액션플랜도 PDF에는 끝까지 들어간다")
    void render_KeepsVeryLongActionContent() throws Exception {
        ActionRow action = new ActionRow(7L, "1팀", "회의", KIM, "가나다라 ".repeat(8_000) + "액션끝문장",
                MeetingActionStatus.TODO, null, AT, AT);

        byte[] pdf = MeetingPdfWriter.render(record("회의", "본문"), List.of(action));

        assertThat(textOf(pdf).replaceAll("\\s", "")).contains("액션끝문장");
    }

    private static String textOf(byte[] pdf) throws Exception {
        PdfReader reader = new PdfReader(pdf);
        PdfTextExtractor extractor = new PdfTextExtractor(reader);
        StringBuilder text = new StringBuilder();
        for (int page = 1; page <= reader.getNumberOfPages(); page++) {
            text.append(extractor.getTextFromPage(page)).append('\n');
        }
        return text.toString();
    }

    private static RecordRow record(String title, String content) {
        return new RecordRow(7L, 1L, "1팀", title, MeetingPhase.MID_CHECK, AT, "스터디룸", KIM, List.of(KIM),
                List.of("제안서 제출"), 0, content, AT, AT);
    }
}
