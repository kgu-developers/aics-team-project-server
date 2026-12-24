package kgu.developers.admin.teammessage.export;

import org.apache.poi.ss.usermodel.Workbook;
import org.springframework.stereotype.Component;

import kgu.developers.domain.teammessage.application.query.MessageExportData;

// 분반 내보내기의 "쪽지" 항목에서 조회 이후의 일(시트 쓰기)을 맡는다. 쪽지에는 첨부 파일이 없어 ZIP에 넣을 파일은 없다.
@Component
public class MessageExportSource {
    public void writeSheets(Workbook workbook, MessageExportData data) {
        MessageExportSheetWriter.write(workbook, data);
    }
}
