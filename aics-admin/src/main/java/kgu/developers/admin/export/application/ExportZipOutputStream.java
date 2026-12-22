package kgu.developers.admin.export.application;

import java.io.OutputStream;
import java.util.zip.ZipOutputStream;

public class ExportZipOutputStream extends ZipOutputStream {

    public ExportZipOutputStream(OutputStream output) {
        super(output);
    }

    @Override
    public void close() {
        // 목차는 성공 시 finish()로만 기록한다. 응답 스트림은 MVC가 닫고, 압축기는 실패해도 해제한다.
        def.end();
    }
}
