package kgu.developers.admin.export.presentation;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import kgu.developers.domain.course.domain.SemesterType;

@Tag(name = "AdminSectionExport", description = "관리자 분반 데이터 통합 내보내기 API")
public interface SectionExportAdminController {

    @Operation(summary = "분반 데이터 통합 다운로드 API", description = """
        담당 교수가 선택한 항목의 데이터를 ZIP으로 내려받는다.
        include를 생략하거나 빈 값으로 보내면 등록된 모든 항목을 포함한다. presurvey는 사전조사 응답 시트를 포함한다.
        presurvey는 현재 수강 중인 학생(ACTIVE·STUDENT)을 학번 오름차순으로 포함하며, 조교와 수강 철회 학생은 제외한다.
        미제출 학생도 포함하고 제출일 칸에 '미제출'로 표시한다.
        주요 열은 학번·분할번호·이름·희망 조원(지목 상태 포함)·희망 역할·주제 의견·기타 의견·제출일이다.
        셀 한도를 넘는 장문은 분할번호를 붙여 여러 행으로 나누어 보존한다.
        쉼표 구분 또는 반복 파라미터로 여러 항목을 선택할 수 있다.
        학기 폴더 아래 README.txt와 분반별 학기결과.xlsx, 제출원본 폴더를 포함한다.
        제출 원본 파일과 PDF는 아직 연결되지 않아 폴더만 생성한다.
        지원하지 않는 항목이나 등록된 항목이 없는 경우 400, 담당 분반이 아니면 403이다.
        """)
    @ApiResponse(responseCode = "200", content = @Content(mediaType = "application/zip"))
    @ApiResponse(responseCode = "400", description = "지원하지 않는 항목 또는 내보낼 항목 없음")
    @ApiResponse(responseCode = "403", description = "담당 분반이 아님")
    ResponseEntity<StreamingResponseBody> download(
        @Parameter(description = "학년도") @RequestParam int year,
        @Parameter(description = "학기: SPRING, SUMMER, FALL, WINTER") @RequestParam SemesterType semester,
        @Parameter(description = "분반 ID 목록. 미지정 시 해당 학기 담당 분반 전체")
        @RequestParam(required = false) List<Long> sectionIds,
        @Parameter(description = "내보낼 항목 key 목록. 미지정 시 전체")
        @RequestParam(required = false) List<String> include,
        Authentication authentication
    );
}
