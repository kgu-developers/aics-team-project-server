package kgu.developers.admin.submission.export;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.poi.ss.usermodel.Workbook;
import org.springframework.stereotype.Component;

import kgu.developers.admin.submission.application.ZipEntryNames;
import kgu.developers.domain.submission.application.query.SubmissionExportData;

// 분반 내보내기의 "제출물" 항목에서 조회 이후의 일을 맡는다: 시트 쓰기, ZIP에 넣을 파일 경로 만들기.
// 조회와 소유권 확인은 SubmissionExportSheetProvider와 분반 내보내기 틀이 한다.
@Component
public class SubmissionExportSource {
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
