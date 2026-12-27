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
        담당 분반의 데이터를 선택한 항목별로 ZIP 다운로드합니다.
        ZIP에는 분반별 엑셀과 선택 항목에 해당하는 원본 파일·PDF·이미지가 포함됩니다.
        선택 가능한 항목과 전달 방법은 `include` 파라미터 설명을 참고하세요.

        - `team`은 연락처 공개 기간과 관계없이 이메일·전화번호를 포함합니다.
        - `students`는 조교·수강 철회를 포함하고, `presurvey`는 현재 수강 중인 학생과 미제출 현황을 제공합니다.
        - `proposal`은 작성된 제안서를 팀별 PDF로도 제공하며, 검증되지 않은 화면 이미지는 사유만 표시합니다.
        - 제안서 PDF의 화면 이미지는 읽기 직전에 팀 소유권·활성 파일·형식을 재검증합니다.
          이미지 읽기 전과 팀별 PDF 기록 전에 수신자의 권한도 재확인하며, 권한이 사라지면 다운로드를 중단합니다.
          파일당 10MiB, 가로·세로 각각 4096px 또는 1600만 픽셀을 초과하는 이미지는 제외하고 사유를 표시합니다.
          허용된 큰 이미지는 디코딩 단계에서 긴 변이 1600px 이하가 되도록 축소해 PDF에 포함합니다.
        - `grade`에는 평가자 학번·교수 메모가 포함될 수 있으므로 교수용으로만 사용하세요.
        - 지원하지 않는 항목이나 내보낼 항목이 없으면 `400`, 해당 학기의 담당 분반이 아니면 `403`을 반환합니다.
        """)
    @ApiResponse(responseCode = "200", content = @Content(mediaType = "application/zip"))
    @ApiResponse(responseCode = "400", description = "지원하지 않는 항목 또는 내보낼 항목 없음")
    @ApiResponse(responseCode = "403", description = "담당 분반이 아님")
    ResponseEntity<StreamingResponseBody> download(
        @Parameter(description = "학년도") @RequestParam int year,
        @Parameter(description = "학기: SPRING, SUMMER, FALL, WINTER") @RequestParam SemesterType semester,
        @Parameter(description = "분반 ID 목록. 미지정 시 해당 학기 담당 분반 전체")
        @RequestParam(required = false) List<Long> sectionIds,
        @Parameter(description = """
            내보낼 항목 목록. 생략하거나 빈 목록이면 전체 항목을 포함합니다.
            대소문자를 구분하며, 쉼표 또는 반복 파라미터로 여러 항목을 전달합니다.

            - 팀·수강: `team`, `students`, `presurvey`
            - 프로젝트: `proposal`, `topic`, `midReport`
            - 제출·소통: `submission`, `meeting`, `message`, `announcement`
            - 평가·성적: `presentationEvaluation`, `peerEvaluation`, `grade`
            - 운영: `milestone`, `requiredArtifact`, `auditLog`

            예: `include=team,students,presurvey`
            """)
        @RequestParam(required = false) List<String> include,
        Authentication authentication
    );
}
