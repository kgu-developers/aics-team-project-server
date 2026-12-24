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
        team은 팀현황·팀원명단을 포함하며, 연락처 공개 기간과 관계없이 이메일·전화번호를 제공한다.
        현재 팀 소속 레코드를 기준으로 하며, 탈퇴 회원도 남아 있는 이름·전공·이메일·전화번호를 그대로 출력하고 회원 상태를 '탈퇴'로 표시한다.
        회원 정보가 없어도 팀원 행과 학번은 유지하며, 이름·전공·이메일·전화번호는 빈칸, 회원 상태는 '회원 정보 없음'으로 표시한다.
        수강 정보가 없어도 팀원 행은 유지하며, 학년은 빈칸, 수강 역할·수강 상태는 '수강 정보 없음'으로 표시한다.
        수강 정보가 남아 있으면 학년·역할·상태(WITHDRAWN 포함)를 그대로 출력한다.
        include를 생략하거나 빈 값으로 보내면 등록된 모든 항목을 포함한다.
        proposal: 제안서 목록·본문·데이터 구성·화면 구성·외부 링크·작성 현황·팀원 동의 엑셀 시트와 팀별 제안서 PDF.
        PDF는 분반별 제안서/팀{팀ID}_제안서_{프로젝트ID}.pdf 경로에 제공하며, 작성 중 제안서도 포함하고 미작성 팀은 엑셀에만 남긴다.
        PDF에는 소유권·형식 검증을 통과한 화면 이미지만 포함하고, 미등록·삭제·소유권 없음·이미지 해석 실패 등은 사유를 표시한다.
        이미지 다운로드 또는 PDF 생성 실패 시 ZIP 다운로드를 중단한다.
        활성 프로젝트가 중복된 팀은 최소 ID만 내보내며, 제안서목록의 내보내기 유의사항에 중복 건수와 나머지 제안서·승인 이력 제외를 표시한다.
        topic: 현재 유효한 주제 후보·투표·선정 현황·현재 제안서 리비전의 팀원 동의를 엑셀로 제공한다.
        활성 프로젝트가 중복된 팀은 최소 ID를 기준으로 주제·승인 상태를 내보내며, 주제선정현황의 내보내기 유의사항에 중복 건수와 나머지 주제 선정·승인 이력 제외를 표시한다.
        취소·삭제된 기록과 탈퇴 팀원의 투표, 과거 리비전 동의는 제외한다.
        students는 삭제되지 않은 Enrollment를 학번순으로 학생명단 시트에 출력하며, 조교와 철회 수강도 포함한다.
        분반·수강 ID, 분할번호, 학번, 이름, 이메일, 전화번호, 전공, 학년, 수강 역할·상태, 등록 시각을 제공한다.
        탈퇴 회원 정보도 조회하며, 회원 정보가 없어도 학번·학년·수강 역할·상태 등 수강 정보 행은 유지하고 회원 정보 칸만 비운다.
        학년은 해당 분반의 Enrollment.grade를 사용하며, 값이 없으면 빈칸으로 출력한다.
        기본적으로 수강 정보 1건당 1행이며, 긴 값은 분할번호를 붙여 여러 행으로 나눈다. 빈 분반은 헤더만 출력한다.
        presurvey는 사전조사 응답 시트를 포함한다.
        presurvey는 현재 수강 중인 학생(ACTIVE·STUDENT)을 학번 오름차순으로 포함하며, 조교와 수강 철회 학생은 제외한다.
        미제출 학생도 포함하고 제출일 칸에 '미제출'로 표시한다.
        주요 열은 학번·분할번호·이름·희망 조원(지목 상태 포함)·희망 역할·주제 의견·기타 의견·제출일이다.
        셀 한도를 넘는 장문은 분할번호를 붙여 여러 행으로 나누어 보존한다.
        쉼표 구분 또는 반복 파라미터로 여러 항목을 선택할 수 있다.
        학기 폴더 아래 README.txt와 분반별 학기결과.xlsx, 제출원본 폴더를 포함한다.
        presentationEvaluation은 팀 발표평가 항목과 교수·학생 점수를, peerEvaluation은 상호평가 양식과 제출 완료 응답을 포함한다.
        grade는 저장된 성적을 내보낸다. 평가자 학번과 교수 메모가 포함될 수 있으므로 교수용으로만 사용한다.
        midReport는 중간보고서 본문과 상태를 기록하고, 유효한 GUI 이미지는 분반별 중간보고서 폴더에 담는다.
        milestone과 requiredArtifact는 일정과 산출물 설정을, auditLog는 원본 메타데이터를 제외한 감사 로그를 내보낸다.
        submission은 제출 현황과 제출 원본 파일을, meeting은 회의록·액션플랜 시트와 회의록 PDF를 포함한다.
        message는 쪽지 시트를, announcement는 공지 목록과 첨부파일을 포함한다.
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
        @Parameter(description = "내보낼 항목 key 목록. 미지정 시 전체. "
            + "proposal, topic, team, students, presurvey, submission, meeting, message, announcement, "
            + "presentationEvaluation, peerEvaluation, grade, midReport, milestone, requiredArtifact, auditLog")
        @RequestParam(required = false) List<String> include,
        Authentication authentication
    );
}
