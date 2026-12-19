package kgu.developers.admin.export.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;

import org.junit.jupiter.api.Test;

class ExportZipOutputStreamTest {

    @Test
    void releasesCompressorAfterSuccessAndFailureWithoutFinalizingFailedZip() throws Exception {
        for (boolean success : new boolean[] {true, false}) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            Probe zip = new Probe(output);
            try (zip) {
                zip.putNextEntry(new ZipEntry("test.txt"));
                zip.write(1);
                zip.closeEntry();
                if (success) zip.finish();
            }
            assertThatThrownBy(zip::bytesWritten).isInstanceOf(NullPointerException.class);
            assertThat(new String(output.toByteArray(), StandardCharsets.ISO_8859_1)
                    .contains("PK\u0005\u0006")).isEqualTo(success);
        }
    }

    private static class Probe extends ExportZipOutputStream {
        Probe(ByteArrayOutputStream output) { super(output); }
        long bytesWritten() { return def.getBytesWritten(); }
    }
}
