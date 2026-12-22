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
        proposal: 제안서 목록·본문·데이터 구성·화면 구성·외부 링크·작성 현황·팀원 동의 엑셀 시트.
        활성 프로젝트가 중복된 팀은 최소 ID만 내보내며, 제안서목록의 내보내기 유의사항에 중복 건수와 나머지 제안서·승인 이력 제외를 표시한다.
        topic: 현재 유효한 주제 후보·투표·선정 현황·현재 제안서 리비전의 팀원 동의를 엑셀로 제공한다.
        활성 프로젝트가 중복된 팀은 최소 ID를 기준으로 주제·승인 상태를 내보내며, 주제선정현황의 내보내기 유의사항에 중복 건수와 나머지 주제 선정·승인 이력 제외를 표시한다.
        취소·삭제된 기록과 탈퇴 팀원의 투표, 과거 리비전 동의는 제외한다.
        쉼표 구분 또는 반복 파라미터로 여러 항목을 선택할 수 있다.
        학기 폴더 아래 README.txt와 분반별 학기결과.xlsx, 제출원본 폴더를 포함한다.
        presentationEvaluation은 팀 발표평가 항목과 교수·학생 점수를, peerEvaluation은 상호평가 양식과 제출 완료 응답을 포함한다.
        grade는 저장된 성적을 내보낸다. 평가자 학번과 교수 메모가 포함될 수 있으므로 교수용으로만 사용한다.
        midReport는 중간보고서 본문과 상태를 기록하고, 유효한 GUI 이미지는 분반별 중간보고서 폴더에 담는다.
        milestone과 requiredArtifact는 일정과 산출물 설정을, auditLog는 원본 메타데이터를 제외한 감사 로그를 내보낸다.
        최종 제출 원본과 PDF는 포함하지 않는다.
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
        @Parameter(description = "내보낼 항목. proposal, topic, presentationEvaluation, peerEvaluation, grade, midReport, milestone, requiredArtifact, auditLog 중 선택. 미지정 시 전체")
        @RequestParam(required = false) List<String> include,
        Authentication authentication
    );
}
