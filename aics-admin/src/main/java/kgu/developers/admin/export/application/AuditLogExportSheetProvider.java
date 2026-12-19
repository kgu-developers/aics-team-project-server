package kgu.developers.admin.export.application;

import org.apache.poi.ss.usermodel.Workbook;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

import kgu.developers.domain.auditLog.application.query.AuditLogQueryService;
import kgu.developers.domain.auditLog.domain.AuditLog;
import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class AuditLogExportSheetProvider implements ExportSheetProvider {

    private static final int PAGE_SIZE = 500;
    private static final Sort EXPORT_ORDER = Sort.by(
            Sort.Order.asc("createdAt"), Sort.Order.asc("id"));

    private final AuditLogQueryService auditLogQueryService;

    @Override
    public String key() {
        return "auditLog";
    }

    @Override
    public void write(Workbook workbook, Long sectionId) {
        ExportTable table = new ExportTable(workbook, "감사 로그",
                "발생 시각", "행위자 학번", "이벤트", "대상 유형", "대상 식별자");
        int pageNumber = 0;
        Page<AuditLog> page;
        do {
            page = auditLogQueryService.getSectionActivities(
                    sectionId, PageRequest.of(pageNumber, PAGE_SIZE, EXPORT_ORDER));
            page.getContent().forEach(log -> table.row(
                    log.getCreatedAt(),
                    log.getActorId(),
                    log.getEventType(),
                    log.getTargetType(),
                    log.getTargetId()));
            pageNumber++;
        } while (page.hasNext());
    }
}
