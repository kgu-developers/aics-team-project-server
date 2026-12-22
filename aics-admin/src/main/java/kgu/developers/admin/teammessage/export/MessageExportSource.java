package kgu.developers.admin.teammessage.export;

import org.apache.poi.ss.usermodel.Workbook;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import kgu.developers.domain.section.application.query.SectionQueryService;
import kgu.developers.domain.teammessage.application.query.MessageExportData;
import kgu.developers.domain.teammessage.application.query.MessageExportQueryService;
import lombok.RequiredArgsConstructor;

// 분반 내보내기의 "쪽지" 항목: 소유권 확인 후 조회하고 시트를 쓴다. 쪽지에는 첨부 파일이 없어 ZIP에 넣을 파일은 없다.
@Component
@RequiredArgsConstructor
public class MessageExportSource {
    private final SectionQueryService sectionQueryService;
    private final MessageExportQueryService messageExportQueryService;

    public MessageExportData collect(Long sectionId, String professorId) {
        if (!sectionQueryService.isActiveSectionOwnedByProfessor(sectionId, professorId)) {
            throw new AccessDeniedException("담당 분반의 쪽지만 내보낼 수 있습니다.");
        }
        return messageExportQueryService.getMessageExport(sectionId);
    }

    public void writeSheets(Workbook workbook, MessageExportData data) {
        MessageExportSheetWriter.write(workbook, data);
    }
}
