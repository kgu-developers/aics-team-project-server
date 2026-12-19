package kgu.developers.admin.export.application;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;

import org.apache.poi.ss.usermodel.Workbook;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import kgu.developers.common.json.JsonConverter;
import kgu.developers.domain.fileobject.domain.FileObject;
import kgu.developers.domain.fileobject.domain.FileObjectRepository;
import kgu.developers.domain.fileobject.domain.FileStorage;
import kgu.developers.domain.midreport.domain.MidReport;
import kgu.developers.domain.midreport.domain.MidReportBlock;
import kgu.developers.domain.midreport.domain.MidReportBlockDefinition;
import kgu.developers.domain.midreport.domain.MidReportRepository;
import kgu.developers.domain.midreport.domain.MidReportStatus;
import kgu.developers.domain.milestone.domain.Milestone;
import kgu.developers.domain.milestone.domain.MilestoneRepository;
import kgu.developers.domain.milestone.domain.MilestoneType;
import kgu.developers.domain.team.domain.Team;
import kgu.developers.domain.team.domain.TeamRepository;
import kgu.developers.domain.teamMember.domain.TeamMember;
import kgu.developers.domain.teamMember.domain.TeamMemberRepository;
import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class MidReportExportProvider implements ExportSheetProvider {

    private static final int TEAM_BATCH_SIZE = 20;
    // 팀명과 화면명, 파일명을 조합한 ZIP 경로에서도 각 파일명 길이와 확장자를 보존한다.
    private static final int MAX_NAME_CODE_POINTS = 26;
    private static final String GUI_BLOCK_KEY = MidReportBlockDefinition.GUI_DESIGN.key();
    private static final String GUI_SCREENS_FIELD_KEY = "guiScreens";

    private final TeamRepository teamRepository;
    private final MilestoneRepository milestoneRepository;
    private final MidReportRepository midReportRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final FileObjectRepository fileObjectRepository;
    private final FileStorage fileStorage;

    @Override
    public String key() {
        return "midReport";
    }

    @Override
    public void write(Workbook workbook, Long sectionId) {
        ExportTable table = new ExportTable(workbook, "중간보고서",
                "팀 ID", "팀명", "보고서 ID", "마일스톤 ID", "보고서 제목", "상태",
                "제출 시각", "제출자", "블록", "항목", "항목명", "내용");
        forEachReport(sectionId, snapshot -> {
            for (MidReportBlock block : snapshot.report().getBlocks()) {
                if (block.getFields() == null || !block.getFields().isArray()) {
                    table.row(snapshot.team().getId(), snapshot.team().getName(), snapshot.report().getId(),
                            snapshot.report().getMilestoneId(), snapshot.report().getTitle(), snapshot.report().getStatus(),
                            snapshot.report().getSubmittedAt(), snapshot.report().getSubmittedBy(), block.getKey(),
                            null, null, "[유효하지 않은 항목 데이터]");
                    continue;
                }
                for (JsonNode field : block.getFields()) {
                    table.row(snapshot.team().getId(), snapshot.team().getName(), snapshot.report().getId(),
                            snapshot.report().getMilestoneId(), snapshot.report().getTitle(), snapshot.report().getStatus(),
                            snapshot.report().getSubmittedAt(), snapshot.report().getSubmittedBy(), block.getKey(),
                            field.path("key").asText(), field.path("label").asText(), sheetValue(block, field));
                }
            }
        });
    }

    @Override
    public PreparedFiles prepareFiles(Long sectionId) {
        List<ImageEntry> entries = new ArrayList<>();
        Set<String> usedEntryNames = new HashSet<>();
        forEachReport(sectionId, snapshot -> {
            List<GuiImage> images = guiImages(snapshot.report());
            if (images.isEmpty()) {
                return;
            }
            Map<Long, FileObject> validImages = validImages(snapshot.team().getId(), images);
            for (GuiImage image : images) {
                FileObject file = validImages.get(image.fileId());
                if (file == null) {
                    continue;
                }
                String teamFolder = "팀%04d_%s".formatted(snapshot.team().getId(), safeName(snapshot.team().getName()));
                String preferredName = file.getId() + "_" + safeName(image.screenName()) + "_" + safeName(file.getFileName());
                String entryName = uniqueEntryName(usedEntryNames,
                        "중간보고서/" + teamFolder + "/GUI 이미지/" + preferredName);
                entries.add(new ImageEntry(entryName, file.getStorageKey()));
            }
        });
        return (zip, sectionFolder) -> {
            for (ImageEntry entry : entries) {
                zip.putNextEntry(new ZipEntry(sectionFolder + entry.name()));
                try (InputStream input = fileStorage.download(entry.storageKey())) {
                    input.transferTo(zip);
                }
                zip.closeEntry();
            }
        };
    }

    // 본문과 GUI를 한꺼번에 메모리에 쌓지 않고 마일스톤별로 팀을 나눠 처리한다.
    private void forEachReport(Long sectionId, Consumer<ReportSnapshot> consumer) {
        Map<Long, Team> teams = teamRepository.findAllBySectionId(sectionId).stream()
                .collect(Collectors.toMap(Team::getId, Function.identity()));
        List<Long> ids = teams.keySet().stream().sorted().toList();
        if (ids.isEmpty()) {
            return;
        }
        for (Milestone milestone : milestoneRepository.findAllBySectionIdOrderByWeekNumber(sectionId)) {
            if (milestone.getType() != MilestoneType.MID_REPORT) {
                continue;
            }
            for (int start = 0; start < ids.size(); start += TEAM_BATCH_SIZE) {
                List<Long> batch = ids.subList(start, Math.min(start + TEAM_BATCH_SIZE, ids.size()));
                List<MidReport> reports = midReportRepository.findAllByTeamIdInAndMilestoneId(batch, milestone.getId())
                        .stream()
                        .filter(report -> batch.contains(report.getTeamId())
                                && milestone.getId().equals(report.getMilestoneId()))
                        .filter(report -> report.getStatus() == MidReportStatus.SUBMITTED
                                || report.getStatus() == MidReportStatus.REVISION_REQUESTED)
                        .sorted(Comparator.comparing(MidReport::getTeamId).thenComparing(MidReport::getId))
                        .toList();
                for (MidReport report : reports) {
                    consumer.accept(new ReportSnapshot(teams.get(report.getTeamId()), report));
                }
            }
        }
    }

    private Map<Long, FileObject> validImages(Long teamId, List<GuiImage> images) {
        Set<String> memberIds = teamMemberRepository.findAllByTeamId(teamId).stream()
                .map(TeamMember::getUserId)
                .collect(Collectors.toSet());
        List<Long> referencedIds = images.stream().map(GuiImage::fileId).distinct().toList();
        return fileObjectRepository.findAllByIdAndDeletedAtIsNull(referencedIds).stream()
                .filter(file -> memberIds.contains(file.getUploadedBy()))
                .filter(this::isImage)
                .collect(Collectors.toMap(FileObject::getId, Function.identity()));
    }

    private List<GuiImage> guiImages(MidReport report) {
        List<GuiImage> result = new ArrayList<>();
        for (MidReportBlock block : report.getBlocks()) {
            JsonNode fields = block.getFields();
            if (!GUI_BLOCK_KEY.equals(block.getKey()) || fields == null || !fields.isArray()) {
                continue;
            }
            for (JsonNode field : fields) {
                if (GUI_SCREENS_FIELD_KEY.equals(field.path("key").asText())) {
                    result.addAll(parseScreens(field.path("value").asText()));
                }
            }
        }
        return result;
    }

    private List<GuiImage> parseScreens(String value) {
        try {
            JsonNode screens = JsonConverter.parse(value == null ? "" : value);
            if (!screens.isArray()) {
                return List.of();
            }
            List<GuiImage> result = new ArrayList<>();
            for (JsonNode screen : screens) {
                JsonNode fileId = screen.get("imageFileId");
                if (!screen.isObject() || fileId == null || !fileId.isIntegralNumber()
                        || !fileId.canConvertToLong() || fileId.asLong() <= 0) {
                    continue;
                }
                String screenName = screen.path("name").asText(screen.path("id").asText("화면"));
                result.add(new GuiImage(fileId.asLong(), screenName));
            }
            return result;
        } catch (IllegalArgumentException exception) {
            return List.of();
        }
    }

    private String sheetValue(MidReportBlock block, JsonNode field) {
        String value = field.path("value").asText();
        if (!GUI_BLOCK_KEY.equals(block.getKey())
                || !GUI_SCREENS_FIELD_KEY.equals(field.path("key").asText())) {
            return value;
        }
        try {
            JsonNode screens = JsonConverter.parse(value == null ? "" : value);
            if (!screens.isArray()) {
                return "[유효하지 않은 GUI 데이터]";
            }
            for (JsonNode screen : screens) {
                if (screen instanceof ObjectNode object) {
                    object.remove("imageUrl");
                }
            }
            return screens.toString();
        } catch (IllegalArgumentException exception) {
            return "[유효하지 않은 GUI 데이터]";
        }
    }

    private boolean isImage(FileObject file) {
        return file.getContentType() != null && file.getContentType().startsWith("image/");
    }

    private String safeName(String value) {
        if (value == null) {
            return "file";
        }
        String normalized = value.replace('\\', '/');
        int lastSlash = normalized.lastIndexOf('/');
        String baseName = lastSlash >= 0 ? normalized.substring(lastSlash + 1) : normalized;
        baseName = baseName.replaceAll("[\\x00-\\x1F\\x7F]", "").strip();
        baseName = baseName.replaceAll("[<>:|?*\"]", "_");
        if (baseName.isBlank() || baseName.equals(".") || baseName.equals("..")) {
            return "file";
        }
        if (baseName.codePointCount(0, baseName.length()) <= MAX_NAME_CODE_POINTS) {
            return baseName;
        }
        int dot = baseName.lastIndexOf('.');
        String suffix = dot > 0 && baseName.length() - dot <= 8 ? baseName.substring(dot) : "";
        int end = baseName.offsetByCodePoints(0, MAX_NAME_CODE_POINTS - suffix.length());
        return baseName.substring(0, end) + suffix;
    }

    private String uniqueEntryName(Set<String> used, String entryName) {
        if (used.add(entryName)) {
            return entryName;
        }
        int dot = entryName.lastIndexOf('.');
        String base = dot > entryName.lastIndexOf('/') ? entryName.substring(0, dot) : entryName;
        String extension = dot > entryName.lastIndexOf('/') ? entryName.substring(dot) : "";
        for (int suffix = 2; ; suffix++) {
            String candidate = base + " (" + suffix + ")" + extension;
            if (used.add(candidate)) {
                return candidate;
            }
        }
    }

    private record ReportSnapshot(Team team, MidReport report) {
    }

    private record ImageEntry(String name, String storageKey) {
    }

    private record GuiImage(long fileId, String screenName) {
    }
}
