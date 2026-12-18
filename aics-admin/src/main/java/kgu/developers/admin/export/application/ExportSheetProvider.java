package kgu.developers.admin.export.application;

import org.apache.poi.ss.usermodel.Workbook;

public interface ExportSheetProvider {

    String key();  // include= 에 쓰는 이름 (예: "meeting")

    void write(Workbook workbook, Long sectionId);  // 시트 만들기
}
