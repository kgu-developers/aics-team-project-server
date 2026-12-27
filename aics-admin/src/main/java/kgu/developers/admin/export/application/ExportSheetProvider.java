package kgu.developers.admin.export.application;

import java.io.IOException;
import java.util.function.Supplier;
import java.util.zip.ZipOutputStream;

import org.apache.poi.ss.usermodel.Workbook;

public interface ExportSheetProvider {

    String key();  // include= 에 쓰는 이름 (예: "meeting")

    // 권한 확인과 같은 트랜잭션에서 DTO를 확정한다. 반환 작업에서는 DB를 조회하지 않는다.
    PreparedSheet prepareSheet(Long sectionId);

    @FunctionalInterface
    interface PreparedSheet {
        // 트랜잭션과 조회 제한 밖에서 행을 작성하며 Workbook 자체는 닫지 않는다.
        void writeTo(Workbook workbook);
    }

    // 담당권 확인과 같은 트랜잭션에서 DTO·파일 메타데이터를 확정한다.
    default PreparedFiles prepareFiles(Long sectionId) {
        return (zip, sectionFolder) -> { };
    }

    // 시트와 파일을 한 번의 조회로 확정한다. 같은 조회를 쓰는 Provider는 재정의해 중복 조회를 없앤다.
    default Prepared prepare(Long sectionId) {
        return new Prepared(prepareSheet(sectionId), prepareFiles(sectionId));
    }

    // 반환된 파일 작업의 수신자 권한 확인·재검증 조회에 사용한다. 준비 중에는 이미 조회 제한을 보유한다.
    default Prepared prepare(Long sectionId, QueryExecutor queries) {
        return prepare(sectionId);
    }

    @FunctionalInterface
    interface QueryExecutor {
        <T> T execute(Supplier<T> query);
    }

    record Prepared(PreparedSheet sheet, PreparedFiles files) { }

    @FunctionalInterface
    interface PreparedFiles {
        // sectionFolder는 /로 끝나며 ZIP 자체는 닫지 않는다. 재검증은 QueryExecutor로, 전송은 트랜잭션 밖에서 수행한다.
        void writeTo(ZipOutputStream zip, String sectionFolder) throws IOException;
    }
}
