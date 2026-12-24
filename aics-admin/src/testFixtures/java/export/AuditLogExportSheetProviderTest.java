package export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.LocalDateTime;
import java.util.List;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import kgu.developers.admin.export.application.AuditLogExportSheetProvider;
import kgu.developers.common.json.JsonConverter;
import kgu.developers.domain.auditLog.application.query.AuditLogQueryService;
import kgu.developers.domain.auditLog.domain.AuditLog;
import kgu.developers.domain.auditLog.domain.AuditLogEventType;
import kgu.developers.domain.auditLog.domain.TargetType;

class AuditLogExportSheetProviderTest {

    private final AuditLogQueryService auditLogs = org.mockito.Mockito.mock(AuditLogQueryService.class);
    private final AuditLogExportSheetProvider provider = new AuditLogExportSheetProvider(auditLogs);

    @Test
    void writesOnlySafeColumnsForTheRequestedSection() throws Exception {
        AuditLog first = log(1L, "202600001", LocalDateTime.of(2026, 12, 1, 10, 0));
        given(auditLogs.getSectionActivities(org.mockito.ArgumentMatchers.eq(7L),
                org.mockito.ArgumentMatchers.any(Pageable.class)))
                .willReturn(new PageImpl<>(List.of(first), PageRequest.of(0, 500), 1));

        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            provider.prepareSheet(7L).writeTo(workbook);

            Sheet sheet = workbook.getSheet("감사 로그");
            assertThat(sheet).isNotNull();
            assertThat(sheet.getRow(0).getLastCellNum()).isEqualTo((short) 6);
            assertThat(values(sheet.getRow(0))).containsExactly(
                    "발생 시각", "행위자 학번", "이벤트", "대상 유형", "대상 식별자", "분할번호");
            assertThat(values(sheet.getRow(1))).containsExactly(
                    "2026-12-01 10:00", "202600001", "TEAM_UPDATED", "TEAM", "99", "1");
            assertThat(values(sheet.getRow(1))).doesNotContain("do-not-export");
        }

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(auditLogs).getSectionActivities(org.mockito.ArgumentMatchers.eq(7L), pageable.capture());
        assertThat(pageable.getValue().getPageSize()).isEqualTo(500);
        assertThat(pageable.getValue().getSort().getOrderFor("createdAt")).isNotNull();
        assertThat(provider.key()).isEqualTo("auditLog");
    }

    @Test
    void readsLargeExportsOnePageAtATime() throws Exception {
        Pageable firstPage = PageRequest.of(0, 500,
                org.springframework.data.domain.Sort.by("createdAt", "id"));
        Pageable secondPage = PageRequest.of(1, 500,
                org.springframework.data.domain.Sort.by("createdAt", "id"));
        AuditLog first = log(1L, "202600001", LocalDateTime.of(2026, 12, 1, 10, 0));
        AuditLog second = log(2L, "202600002", LocalDateTime.of(2026, 12, 1, 10, 1));
        given(auditLogs.getSectionActivities(org.mockito.ArgumentMatchers.eq(7L),
                org.mockito.ArgumentMatchers.argThat(page -> page.getPageNumber() == 0)))
                .willReturn(new PageImpl<>(List.of(first), firstPage, 501));
        given(auditLogs.getSectionActivities(org.mockito.ArgumentMatchers.eq(7L),
                org.mockito.ArgumentMatchers.argThat(page -> page.getPageNumber() == 1)))
                .willReturn(new PageImpl<>(List.of(second), secondPage, 501));

        var prepared = provider.prepareSheet(7L);
        verify(auditLogs, org.mockito.Mockito.times(2)).getSectionActivities(
                org.mockito.ArgumentMatchers.eq(7L), org.mockito.ArgumentMatchers.any(Pageable.class));
        clearInvocations(auditLogs);
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            prepared.writeTo(workbook);
            assertThat(workbook.getSheet("감사 로그").getLastRowNum()).isEqualTo(2);
        }
        verifyNoInteractions(auditLogs);
    }

    private AuditLog log(Long id, String actorId, LocalDateTime createdAt) {
        return AuditLog.builder()
                .id(id)
                .sectionId(7L)
                .actorId(actorId)
                .eventType(AuditLogEventType.TEAM_UPDATED)
                .targetType(TargetType.TEAM)
                .targetId(99L)
                .metadata(JsonConverter.parse("{\"secret\":\"do-not-export\"}"))
                .createdAt(createdAt)
                .build();
    }

    private List<String> values(Row row) {
        DataFormatter formatter = new DataFormatter();
        return java.util.stream.StreamSupport.stream(row.spliterator(), false)
                .map(formatter::formatCellValue)
                .toList();
    }
}
