package kgu.developers.admin.preSurveyResponse.application;

import static java.util.stream.Collectors.joining;
import static kgu.developers.admin.preSurveyResponse.presentation.response.PreSurveyResponseAdminListResponse.WITHDRAWN_USER_NAME;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.stream.StreamSupport;

import org.apache.poi.ss.SpreadsheetVersion;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import com.fasterxml.jackson.databind.JsonNode;

import kgu.developers.admin.export.application.ExportRows;
import kgu.developers.domain.preSurveyResponse.application.query.PreSurveyResponseRow;
import kgu.developers.domain.preSurveyResponse.domain.PreSurveyResponse;
import kgu.developers.domain.preSurveyResponse.domain.PreferredPeerStatus;

// 조회한 행을 xlsx 바이트로 만든다. DB 조회와 분리해 두어야 통합문서를 만드는 동안 트랜잭션과
// 커넥션을 붙잡지 않는다.
public final class PreSurveyResponseExcelWriter {

    private static final String[] HEADERS = {"학번", "이름", "희망 조원", "희망 역할", "주제 의견", "기타 의견", "제출일"};
    // 통합 내보내기는 셀 한도를 넘는 값을 자르지 않고 여러 행으로 나누므로 분할번호 열이 붙는다.
    private static final String[] EXPORT_HEADERS = {"학번", "분할번호", "이름", "희망 조원", "희망 역할", "주제 의견", "기타 의견", "제출일"};
    private static final DateTimeFormatter SUBMITTED_AT_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final String NOT_SUBMITTED = "미제출";
    // 의견에는 길이 제한이 없어서 이미 쌓인 응답 중에도 셀 한도를 넘는 값이 있을 수 있다. 그대로
    // 넣으면 POI가 IllegalArgumentException을 던져 분반 전체 다운로드가 500이 되므로, 넘치는
    // 값은 잘라 넣고 잘렸다는 사실을 셀에 남긴다. 원문은 목록 조회 API로 확인할 수 있다.
    private static final int MAX_CELL_LENGTH = SpreadsheetVersion.EXCEL2007.getMaxTextLength();
    private static final String TRUNCATED_MARK = "…(이하 생략)";
    // 학생이 자유롭게 적는 값이라 =HYPERLINK(...)처럼 수식으로 읽힐 수 있는 문자로 시작할 수 있다.
    private static final String FORMULA_STARTERS = "=+-@";

    private PreSurveyResponseExcelWriter() {
    }

    public static void write(Workbook workbook, List<PreSurveyResponseRow> rows) {
        Sheet sheet = workbook.createSheet("사전조사 응답");
        CellStyle textStyle = workbook.createCellStyle();
        textStyle.setQuotePrefixed(true);

        Row header = sheet.createRow(0);
        for (int i = 0; i < EXPORT_HEADERS.length; i++) {
            header.createCell(i).setCellValue(EXPORT_HEADERS[i]);
        }
        sheet.createFreezePane(0, 1);

        for (PreSurveyResponseRow source : rows) {
            String name = source.name() == null ? WITHDRAWN_USER_NAME : source.name();
            PreSurveyResponse response = source.response();
            String[] values = response == null
                    ? new String[] {name, "", "", "", "", NOT_SUBMITTED}
                    : new String[] {
                        name,
                        preferredPeer(response, source.preferredPeerName(), source.mutual()),
                        preferredRoles(response.getPreferredRoles()),
                        response.getTopicOpinion(),
                        response.getEtcOpinion(),
                        response.getSubmittedAt().format(SUBMITTED_AT_FORMATTER)
                    };
            ExportRows.write(sheet, textStyle, new String[] {source.userId()}, values);
        }
    }

    public static byte[] write(List<PreSurveyResponseRow> rows) {
        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("사전조사 응답");
            CellStyle textStyle = workbook.createCellStyle();
            textStyle.setQuotePrefixed(true);

            Row header = sheet.createRow(0);
            for (int i = 0; i < HEADERS.length; i++) {
                header.createCell(i).setCellValue(HEADERS[i]);
            }

            int rowNumber = 1;
            for (PreSurveyResponseRow source : rows) {
                Row row = sheet.createRow(rowNumber++);
                row.createCell(0).setCellValue(source.userId());
                writeText(row, 1, source.name() == null ? WITHDRAWN_USER_NAME : source.name(), textStyle);

                PreSurveyResponse response = source.response();
                if (response == null) {
                    row.createCell(6).setCellValue(NOT_SUBMITTED);
                    continue;
                }
                writeText(row, 2, preferredPeer(response, source.preferredPeerName(), source.mutual()), textStyle);
                writeText(row, 3, preferredRoles(response.getPreferredRoles()), textStyle);
                writeText(row, 4, response.getTopicOpinion(), textStyle);
                writeText(row, 5, response.getEtcOpinion(), textStyle);
                row.createCell(6).setCellValue(response.getSubmittedAt().format(SUBMITTED_AT_FORMATTER));
            }

            workbook.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // 학생·사용자가 입력한 값이 들어가는 칸은 모두 이 경로로 쓴다. 길이를 셀 한도에 맞추고,
    // 수식으로 읽힐 수 있는 문자로 시작하면 인용 접두(quotePrefix) 스타일을 줘서 엑셀이 항상
    // 텍스트로 다루게 한다. 따옴표를 값에 직접 붙이지 않으므로 "- 금요일 회의 어려움" 같은
    // 정상 입력이 화면에서 지저분해지지 않는다.
    private static void writeText(Row row, int column, String value, CellStyle textStyle) {
        Cell cell = row.createCell(column);
        String text = fit(value);
        cell.setCellValue(text);
        if (text != null && !text.isEmpty() && FORMULA_STARTERS.indexOf(text.charAt(0)) >= 0) {
            cell.setCellStyle(textStyle);
        }
    }

    // 셀 한도를 넘는 값만 잘라 표시를 붙인다. null은 그대로 둬 빈 셀로 들어가게 한다.
    private static String fit(String value) {
        if (value == null || value.length() <= MAX_CELL_LENGTH) {
            return value;
        }
        return value.substring(0, MAX_CELL_LENGTH - TRUNCATED_MARK.length()) + TRUNCATED_MARK;
    }

    // 희망 역할은 형식 제약이 없는 jsonb라 배열이면 사람이 읽을 수 있게 풀고, 그 외 형태는 원본 그대로 적는다.
    private static String preferredRoles(JsonNode preferredRoles) {
        if (preferredRoles == null) {
            return "";
        }
        if (!preferredRoles.isArray()) {
            return preferredRoles.toString();
        }
        return StreamSupport.stream(preferredRoles.spliterator(), false)
                .map(JsonNode::asText)
                .collect(joining(", "));
    }

    // 교수가 엑셀만 보고 조를 짜므로 "누구를 지목했는지"에 더해 그게 받아들여졌는지까지 한 칸에 적는다.
    // 상호 지목은 목록 API의 mutual과 같은 규칙(PreSurveyResponse.isMutualWith)으로 판정한 값을 쓴다.
    private static String preferredPeer(PreSurveyResponse response, String preferredPeerName, boolean mutual) {
        String preferredPeerUserId = response.getPreferredPeerUserId();
        if (preferredPeerUserId == null) {
            return null;
        }
        // WITHDRAWN_USER_NAME은 이미 괄호를 포함한 문구라 여기서 다시 감싸지 않는다.
        String name = preferredPeerName == null ? WITHDRAWN_USER_NAME : "(" + preferredPeerName + ")";
        return preferredPeerUserId + " " + name + " - " + peerStatus(response.getPreferredPeerStatus(), mutual);
    }

    private static String peerStatus(PreferredPeerStatus status, boolean mutual) {
        if (status == PreferredPeerStatus.PENDING && mutual) {
            return "서로 지목 (상대 응답 대기)";
        }
        return status.getDescription();
    }
}
