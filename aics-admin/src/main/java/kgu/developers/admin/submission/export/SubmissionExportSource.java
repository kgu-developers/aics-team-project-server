package kgu.developers.admin.submission.export;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.poi.ss.usermodel.Workbook;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import kgu.developers.admin.submission.application.ZipEntryNames;
import kgu.developers.domain.section.application.query.SectionQueryService;
import kgu.developers.domain.submission.application.query.SubmissionExportData;
import kgu.developers.domain.submission.application.query.SubmissionExportQueryService;
import lombok.RequiredArgsConstructor;

// 분반 내보내기에서 "제출물" 항목이 하는 일을 한곳에 모은다: 조회, 시트 쓰기, ZIP에 넣을 파일 경로 만들기.
// 조회는 각 질의 서비스가 자기 트랜잭션에서 끝내므로 이 클래스에는 트랜잭션을 두지 않는다.
@Component
@RequiredArgsConstructor
public class SubmissionExportSource {
    private final SectionQueryService sectionQueryService;
    private final SubmissionExportQueryService submissionExportQueryService;

    public SubmissionExportData collect(Long sectionId, String professorId) {
        if (!sectionQueryService.isActiveSectionOwnedByProfessor(sectionId, professorId)) {
            throw new AccessDeniedException("담당 분반의 제출물만 내보낼 수 있습니다.");
        }
        return submissionExportQueryService.getSubmissionExport(sectionId);
    }

    public void writeSheets(Workbook workbook, SubmissionExportData data) {
        SubmissionExportSheetWriter.write(workbook, data);
    }

    // "팀명/단계/파일명" 형태의 ZIP 안 경로(앞에 붙는 최상위 폴더는 호출하는 쪽이 정한다).
    // 같은 팀·단계에 같은 이름의 파일이 있어도 서로 덮어쓰지 않도록 폴더마다 중복을 피한다.
    public List<ExportFileEntry> fileEntries(SubmissionExportData data) {
        Map<String, Set<String>> usedNamesByFolder = new HashMap<>();
        return data.files().stream()
                .map(file -> {
                    String folder = ZipEntryNames.sanitizeFolderName(file.teamName())
                            + "/" + ZipEntryNames.sanitizeFolderName(file.milestoneTitle());
                    String name = ZipEntryNames.uniqueName(
                            usedNamesByFolder.computeIfAbsent(folder, key -> new HashSet<>()),
                            ZipEntryNames.sanitizeFileName(file.fileName()));
                    return new ExportFileEntry(folder + "/" + name, file.storageKey(), file.size());
                })
                .toList();
    }

    public record ExportFileEntry(String path, String storageKey, long size) {
    }
}
