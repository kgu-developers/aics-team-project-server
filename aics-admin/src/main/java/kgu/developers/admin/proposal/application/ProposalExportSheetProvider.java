package kgu.developers.admin.proposal.application;

import java.util.function.Supplier;
import java.util.zip.ZipEntry;

import kgu.developers.admin.export.application.ExportSheetProvider;
import kgu.developers.domain.fileobject.domain.FileStorage;
import kgu.developers.domain.project.application.query.ProposalExportQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ProposalExportSheetProvider implements ExportSheetProvider {
    private final ProposalExportQueryService queryService;
    private final FileStorage fileStorage;

    @Override
    public String key() {
        return "proposal";
    }

    @Override
    public PreparedSheet prepareSheet(Long sectionId) {
        return prepare(sectionId).sheet();
    }

    @Override
    public PreparedFiles prepareFiles(Long sectionId) {
        return prepare(sectionId).files();
    }

    // 엑셀과 PDF가 같은 조회 결과를 쓰도록 한 번만 조회한다.
    @Override
    public Prepared prepare(Long sectionId) {
        return prepare(sectionId, Supplier::get);
    }

    @Override
    public Prepared prepare(Long sectionId, QueryExecutor queries) {
        var data = queryService.getBySectionId(sectionId);
        var written = data.stream().filter(team -> team.proposal() != null).toList();
        return new Prepared(workbook -> ProposalExportSheetWriter.write(workbook, data), (zip, sectionFolder) -> {
            for (var team : written) {
                String name = "제안서/팀" + team.teamId() + "_제안서_" + team.proposal().id() + ".pdf";
                zip.putNextEntry(new ZipEntry(sectionFolder + name));
                zip.write(ProposalPdfWriter.render(team, fileStorage,
                        imageId -> queries.execute(() -> queryService.getCurrentImage(team.teamId(), imageId))));
                zip.closeEntry();
            }
        });
    }
}
