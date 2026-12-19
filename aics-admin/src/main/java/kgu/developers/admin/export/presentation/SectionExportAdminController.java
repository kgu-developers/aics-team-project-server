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
        include를 생략하거나 빈 값으로 보내면 등록된 모든 항목을 포함한다.
        students는 삭제되지 않은 Enrollment를 학번순으로 학생명단 시트에 출력하며, 조교와 철회 수강도 포함한다.
        분반·수강 ID, 분할번호, 학번, 이름, 이메일, 전화번호, 전공, 학년, 수강 역할·상태, 등록 시각을 제공한다.
        탈퇴 회원 정보도 조회하며, 회원 정보가 없어도 학번·학년·수강 역할·상태 등 수강 정보 행은 유지하고 회원 정보 칸만 비운다.
        학년은 해당 분반의 Enrollment.grade를 사용하며, 값이 없으면 빈칸으로 출력한다.
        기본적으로 수강 정보 1건당 1행이며, 긴 값은 분할번호를 붙여 여러 행으로 나눈다. 빈 분반은 헤더만 출력한다.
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
