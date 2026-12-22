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
    // 폴더는 팀·단계 ID마다 따로 만든다. 정리한 이름이 같아지는 팀(예: "A/B"와 "A_B")이나 제목이 같은 단계가 있어도
    // 파일이 한 폴더에 섞이지 않는다. 같은 폴더 안의 같은 파일 이름은 번호를 붙여 덮어쓰기를 막는다.
    public List<ExportFileEntry> fileEntries(SubmissionExportData data) {
        Set<String> usedTeamFolders = new HashSet<>();
        Map<Long, String> teamFolders = new HashMap<>();
        Map<Long, Set<String>> usedStageFolders = new HashMap<>();
        Map<String, String> stageFolders = new HashMap<>();
        Map<String, Set<String>> usedNamesByFolder = new HashMap<>();
        return data.files().stream()
                .map(file -> {
                    String teamFolder = teamFolders.computeIfAbsent(file.teamId(),
                            id -> ZipEntryNames.uniqueFolderName(usedTeamFolders, file.teamName()));
                    String stageFolder = stageFolders.computeIfAbsent(file.teamId() + ":" + file.milestoneId(),
                            key -> ZipEntryNames.uniqueFolderName(
                                    usedStageFolders.computeIfAbsent(file.teamId(), id -> new HashSet<>()),
                                    file.milestoneTitle()));
                    String folder = teamFolder + "/" + stageFolder;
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
