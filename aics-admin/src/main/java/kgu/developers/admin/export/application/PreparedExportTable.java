package kgu.developers.admin.export.application;

import java.util.ArrayList;
import java.util.List;

import org.apache.poi.ss.usermodel.Workbook;

// 권한을 확인한 트랜잭션 안에서는 출력할 열만 모으고, POI 작업은 조회가 끝나면 수행한다.
final class PreparedExportTable implements ExportSheetProvider.PreparedSheet {
    private final String name;
    private final String[] headers;
    private final List<Object[]> rows = new ArrayList<>();

    PreparedExportTable(String name, String... headers) {
        this.name = name;
        this.headers = headers;
    }

    void row(Object... values) {
        rows.add(values);
    }

    @Override
    public void writeTo(Workbook workbook) {
        ExportTable table = new ExportTable(workbook, name, headers);
        rows.forEach(table::row);
    }
}
