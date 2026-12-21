package kgu.developers.admin.meetingrecord.export;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.poi.ss.usermodel.Workbook;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import kgu.developers.admin.submission.application.ZipEntryNames;
import kgu.developers.domain.meetingrecord.application.query.MeetingExportData;
import kgu.developers.domain.meetingrecord.application.query.MeetingExportQueryService;
import kgu.developers.domain.section.application.query.SectionQueryService;
import lombok.RequiredArgsConstructor;

// 분반 내보내기에서 "회의록" 항목이 하는 일을 한곳에 모은다: 조회, 시트 쓰기, ZIP에 넣을 본문 파일 만들기.
// 조회는 각 질의 서비스가 자기 트랜잭션에서 끝내므로 이 클래스에는 트랜잭션을 두지 않는다.
@Component
@RequiredArgsConstructor
public class MeetingExportSource {
    // 파일 이름이 너무 길어지지 않게 제목은 이만큼만 쓴다(ZIP을 푸는 운영체제의 경로 길이 제한 대비).
    private static final int MAX_TITLE_LENGTH_IN_FILE_NAME = 60;
    private static final String FOLDER = "회의록";

    private final SectionQueryService sectionQueryService;
    private final MeetingExportQueryService meetingExportQueryService;

    public MeetingExportData collect(Long sectionId, String professorId) {
        if (!sectionQueryService.isActiveSectionOwnedByProfessor(sectionId, professorId)) {
            throw new AccessDeniedException("담당 분반의 회의록만 내보낼 수 있습니다.");
        }
        return meetingExportQueryService.getMeetingExport(sectionId);
    }

    public void writeSheets(Workbook workbook, MeetingExportData data) {
        MeetingExportSheetWriter.write(workbook, data);
    }

    // "팀명/회의록/회의일시_제목.pdf" 형태의 ZIP 안 경로와 PDF를 만들 회의록을 짝지어 돌려준다(앞에 붙는 최상위 폴더는
    // 호출하는 쪽이 정한다). PDF 본문은 ZIP에 쓸 때 하나씩 만들 수 있도록 여기서는 만들지 않는다(전체를 메모리에 쌓지 않기 위해).
    // 폴더는 팀 ID마다 따로 만들어, 정리한 이름이 같아지는 팀(예: "A/B"와 "A_B")의 회의록이 섞이지 않는다.
    // 같은 팀에서 날짜와 제목이 같은 회의록이 있어도 서로 덮어쓰지 않도록 폴더마다 중복을 피한다.
    public List<ExportDocument> documents(MeetingExportData data) {
        Set<String> usedTeamFolders = new HashSet<>();
        Map<Long, String> teamFolders = new HashMap<>();
        Map<String, Set<String>> usedNamesByFolder = new HashMap<>();
        List<ExportDocument> documents = new ArrayList<>();
        Map<Long, List<MeetingExportData.ActionRow>> actionsByRecordId = data.actions().stream()
                .collect(Collectors.groupingBy(MeetingExportData.ActionRow::recordId));
        for (MeetingExportData.RecordRow record : data.records()) {
            String folder = teamFolders.computeIfAbsent(record.teamId(),
                    id -> ZipEntryNames.uniqueFolderName(usedTeamFolders, record.teamName())) + "/" + FOLDER;
            String name = ZipEntryNames.uniqueName(
                    usedNamesByFolder.computeIfAbsent(folder, key -> new HashSet<>()),
                    ZipEntryNames.sanitizeFileName(fileStem(record) + ".pdf"));
            documents.add(new ExportDocument(folder + "/" + name, record,
                    actionsByRecordId.getOrDefault(record.recordId(), List.of())));
        }
        return documents;
    }

    public byte[] renderPdf(ExportDocument document) {
        return MeetingPdfWriter.render(document.record(), document.actions());
    }

    private static String fileStem(MeetingExportData.RecordRow record) {
        String when = record.meetingAt() == null
                ? "일시미정"
                : record.meetingAt().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmm"));
        String title = record.title() == null ? "" : record.title().strip();
        if (title.length() > MAX_TITLE_LENGTH_IN_FILE_NAME) {
            int end = MAX_TITLE_LENGTH_IN_FILE_NAME;
            // 이모지처럼 두 글자가 한 쌍인 문자가 경계에 걸리면 반쪽이 ZIP 경로에 들어가 압축이 실패하므로 한 칸 앞에서 끊는다.
            if (Character.isHighSurrogate(title.charAt(end - 1))) {
                end--;
            }
            title = title.substring(0, end);
        }
        return title.isBlank() ? when : when + "_" + title;
    }

    public record ExportDocument(String path, MeetingExportData.RecordRow record,
            List<MeetingExportData.ActionRow> actions) {
    }
}
