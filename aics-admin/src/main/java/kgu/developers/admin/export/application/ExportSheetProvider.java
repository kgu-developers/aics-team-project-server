package kgu.developers.admin.export.application;

import java.io.IOException;
import java.util.zip.ZipOutputStream;

import org.apache.poi.ss.usermodel.Workbook;

public interface ExportSheetProvider {

    String key();  // include= 에 쓰는 이름 (예: "meeting")

    // 조회 서비스는 공통 읽기 트랜잭션에 참여하고, 외부 파일 수신은 prepareFiles의 반환 작업에서 수행한다.
    void write(Workbook workbook, Long sectionId);

    // 담당권 확인과 같은 트랜잭션에서 DTO·파일 메타데이터를 확정한다. 반환 작업에서는 DB를 조회하지 않는다.
    default PreparedFiles prepareFiles(Long sectionId) {
        return (zip, sectionFolder) -> { };
    }

    @FunctionalInterface
    interface PreparedFiles {
        // sectionFolder는 /로 끝난다. 트랜잭션 밖에서 전송하며 entry만 닫고 ZIP 자체는 닫지 않는다.
        void writeTo(ZipOutputStream zip, String sectionFolder) throws IOException;
    }
}
