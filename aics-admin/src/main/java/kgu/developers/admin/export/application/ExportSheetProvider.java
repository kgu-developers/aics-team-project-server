package kgu.developers.admin.export.application;

import java.io.IOException;
import java.util.zip.ZipOutputStream;

import org.apache.poi.ss.usermodel.Workbook;

public interface ExportSheetProvider {

    String key();  // include= 에 쓰는 이름 (예: "meeting")

    void write(Workbook workbook, Long sectionId);  // 시트 만들기

    // sectionFolder는 끝에 /가 붙은 ZIP 내부 분반 경로다. 추가한 entry는 닫고 ZIP 자체는 닫지 않는다.
    default void writeFiles(ZipOutputStream zip, String sectionFolder, Long sectionId) throws IOException {
    }
}
