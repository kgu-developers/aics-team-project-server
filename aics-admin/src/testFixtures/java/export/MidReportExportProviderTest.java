package export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import kgu.developers.admin.export.application.MidReportExportProvider;
import kgu.developers.common.json.JsonConverter;
import kgu.developers.domain.fileobject.domain.FileObject;
import kgu.developers.domain.fileobject.domain.FileObjectRepository;
import kgu.developers.domain.fileobject.domain.FileStorage;
import kgu.developers.domain.midreport.domain.MidReport;
import kgu.developers.domain.midreport.domain.MidReportBlock;
import kgu.developers.domain.midreport.domain.MidReportBlockStatus;
import kgu.developers.domain.midreport.domain.MidReportRepository;
import kgu.developers.domain.midreport.domain.MidReportStatus;
import kgu.developers.domain.milestone.domain.Milestone;
import kgu.developers.domain.milestone.domain.MilestoneRepository;
import kgu.developers.domain.milestone.domain.MilestoneSchedule;
import kgu.developers.domain.milestone.domain.MilestoneStatus;
import kgu.developers.domain.milestone.domain.MilestoneType;
import kgu.developers.domain.team.domain.Status;
import kgu.developers.domain.team.domain.Team;
import kgu.developers.domain.team.domain.TeamRepository;
import kgu.developers.domain.teamMember.domain.TeamMember;
import kgu.developers.domain.teamMember.domain.TeamMemberRepository;

class MidReportExportProviderTest {

    private final TeamRepository teams = mock(TeamRepository.class);
    private final MilestoneRepository milestones = mock(MilestoneRepository.class);
    private final MidReportRepository reports = mock(MidReportRepository.class);
    private final TeamMemberRepository members = mock(TeamMemberRepository.class);
    private final FileObjectRepository files = mock(FileObjectRepository.class);
    private final FileStorage storage = mock(FileStorage.class);
    private MidReportExportProvider provider;

    @BeforeEach
    void setUp() {
        provider = new MidReportExportProvider(teams, milestones, reports, members, files, storage);
    }

    @Test
    void writesEveryMidReportFieldForTeamsInTheSection() throws Exception {
        Team team = team(10L, 1L, "A팀");
        MidReport report = report(100L, team.getId(), 20L, List.of(
                block("topic", """
                        [{"key":"title","label":"프로젝트 제목","value":"안전한 내보내기"},
                         {"key":"description","label":"주제 설명","value":"본문 전체"}]
                        """)));
        given(teams.findAllBySectionId(1L)).willReturn(List.of(team));
        given(milestones.findAllBySectionIdOrderByWeekNumber(1L)).willReturn(List.of(
                milestone(19L, 1L, MilestoneType.GENERAL), milestone(20L, 1L, MilestoneType.MID_REPORT)));
        given(reports.findAllByTeamIdInAndMilestoneId(List.of(10L), 20L)).willReturn(List.of(report));

        try (Workbook workbook = new XSSFWorkbook()) {
            provider.prepareSheet(1L).writeTo(workbook);
            var sheet = workbook.getSheet("중간보고서");
            assertThat(sheet.getPhysicalNumberOfRows()).isEqualTo(3);
            assertThat(sheet.getRow(1).getCell(0).getStringCellValue()).isEqualTo("10");
            assertThat(sheet.getRow(1).getCell(1).getStringCellValue()).isEqualTo("A팀");
            assertThat(sheet.getRow(1).getCell(9).getStringCellValue()).isEqualTo("title");
            assertThat(sheet.getRow(2).getCell(11).getStringCellValue()).isEqualTo("본문 전체");
        }
    }

    @Test
    void includesOnlyReferencedTeamOwnedImagesAndUsesSafeUniqueZipPaths() throws Exception {
        Team team = team(10L, 1L, "../A팀");
        MidReport report = report(100L, team.getId(), 20L, List.of(guiBlock("""
                [{"id":"home","name":"../홈","description":"첫 화면","imageFileId":1,"imageUrl":"https://signed.example/private"},
                 {"id":"detail","name":"상세","description":"상세 화면","imageFileId":2},
                 {"id":"alien","name":"외부","description":"다른 팀","imageFileId":3},
                 {"id":"text","name":"텍스트","description":"이미지 아님","imageFileId":4}]
                """)));
        stubSnapshot(team, report);
        try (Workbook workbook = new XSSFWorkbook()) {
            provider.prepareSheet(1L).writeTo(workbook);
            assertThat(workbook.getSheet("중간보고서").getRow(1).getCell(11).getStringCellValue())
                    .doesNotContain("imageUrl", "signed.example").contains("imageFileId");
        }
        given(members.findAllByTeamId(10L)).willReturn(List.of(
                TeamMember.builder().teamId(10L).userId("member").build()));
        FileObject first = file(1L, "member", "../../shot.png", "image/png", "one");
        FileObject duplicate = file(2L, "member", "shot.png", "image/png", "two");
        FileObject otherTeam = file(3L, "outsider", "secret.png", "image/png", "three");
        FileObject notImage = file(4L, "member", "memo.txt", "text/plain", "four");
        given(files.findAllByIdAndDeletedAtIsNull(List.of(1L, 2L, 3L, 4L)))
                .willReturn(List.of(first, duplicate, otherTeam, notImage));
        given(storage.download("one")).willReturn(new ByteArrayInputStream(new byte[] {1}));
        given(storage.download("two")).willReturn(new ByteArrayInputStream(new byte[] {2}));

        var prepared = provider.prepareFiles(1L);
        verifyNoInteractions(storage);
        clearInvocations(teams, milestones, reports, members, files);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            prepared.writeTo(zip, "root/분반01/");
        }
        verifyNoInteractions(teams, milestones, reports, members, files);

        List<String> names = new ArrayList<>();
        List<Integer> contents = new ArrayList<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            java.util.zip.ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                names.add(entry.getName());
                contents.add(zip.read());
            }
        }
        assertThat(names).containsExactly(
                "root/분반01/중간보고서/팀0010_A팀/GUI 이미지/1_홈_shot.png",
                "root/분반01/중간보고서/팀0010_A팀/GUI 이미지/2_상세_shot.png");
        assertThat(names).noneMatch(name -> name.contains("..") || name.contains("secret") || name.contains("memo"));
        assertThat(contents).containsExactly(1, 2);
    }

    @Test
    void excludesDraftReportsFromTheSheetAndGuiFiles() throws Exception {
        Team team = team(10L, 1L, "A팀");
        MidReport draft = report(100L, team.getId(), 20L, MidReportStatus.DRAFT, List.of(guiBlock("""
                [{"id":"home","name":"홈","description":"초안","imageFileId":1.5}]
                """)));
        stubSnapshot(team, draft);

        try (Workbook workbook = new XSSFWorkbook()) {
            provider.prepareSheet(1L).writeTo(workbook);
            assertThat(workbook.getSheet("중간보고서").getPhysicalNumberOfRows()).isOne();
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            provider.prepareFiles(1L).writeTo(zip, "root/분반01/");
        }
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            assertThat(zip.getNextEntry()).isNull();
        }
        verifyNoInteractions(members, files, storage);
    }

    @Test
    void previouslySubmittedReportRemainsVisibleWhileRevisionIsRequested() throws Exception {
        Team team = team(10L, 1L, "A팀");
        stubSnapshot(team, report(100L, team.getId(), 20L, MidReportStatus.REVISION_REQUESTED,
                List.of(block("topic", """
                        [{"key":"title","value":"기존 제출"}]
                        """))));
        try (Workbook workbook = new XSSFWorkbook()) {
            provider.prepareSheet(1L).writeTo(workbook);
            var row = workbook.getSheet("중간보고서").getRow(1);
            assertThat(row.getCell(5).getStringCellValue()).isEqualTo("REVISION_REQUESTED");
            assertThat(row.getCell(11).getStringCellValue()).isEqualTo("기존 제출");
        }
    }

    private void stubSnapshot(Team team, MidReport report) {
        given(teams.findAllBySectionId(1L)).willReturn(List.of(team));
        given(milestones.findAllBySectionIdOrderByWeekNumber(1L))
                .willReturn(List.of(milestone(20L, 1L, MilestoneType.MID_REPORT)));
        given(reports.findAllByTeamIdInAndMilestoneId(List.of(team.getId()), 20L)).willReturn(List.of(report));
    }

    private Team team(Long id, Long sectionId, String name) {
        return Team.builder().id(id).sectionId(sectionId).name(name).status(Status.CONFIRMED).build();
    }

    private Milestone milestone(Long id, Long sectionId, MilestoneType type) {
        return Milestone.restore(id, sectionId, "마일스톤", "", 1, MilestoneStatus.PUBLISHED,
                new MilestoneSchedule(null, LocalDateTime.of(2026, 12, 1, 0, 0), null, null, null, null), type, false);
    }

    private MidReport report(Long id, Long teamId, Long milestoneId, List<MidReportBlock> blocks) {
        return report(id, teamId, milestoneId, MidReportStatus.SUBMITTED, blocks);
    }

    private MidReport report(Long id, Long teamId, Long milestoneId, MidReportStatus status,
            List<MidReportBlock> blocks) {
        return MidReport.builder().id(id).teamId(teamId).milestoneId(milestoneId).title("중간보고서")
                .version(1L).status(status).submittedBy("member")
                .submittedAt(LocalDateTime.of(2026, 11, 1, 12, 0)).blocks(blocks).build();
    }

    private MidReportBlock block(String key, String fields) {
        return MidReportBlock.builder().id(1L).key(key).status(MidReportBlockStatus.COMPLETED)
                .fields(JsonConverter.parse(fields)).build();
    }

    private MidReportBlock guiBlock(String screens) {
        var field = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
        field.put("key", "guiScreens");
        field.put("label", "화면 GUI 목록");
        field.put("value", screens);
        var fields = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.arrayNode();
        fields.add(field);
        return MidReportBlock.builder().id(1L).key("gui-design").status(MidReportBlockStatus.COMPLETED)
                .fields(fields).build();
    }

    private FileObject file(Long id, String uploadedBy, String name, String contentType, String storageKey) {
        return FileObject.builder().id(id).uploadedBy(uploadedBy).fileName(name).contentType(contentType)
                .storageKey(storageKey).build();
    }
}
