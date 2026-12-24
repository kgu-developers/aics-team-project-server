package config;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.Cookie;
import kgu.developers.admin.config.SecurityConfig;
import kgu.developers.admin.export.application.SectionExportFacade;
import kgu.developers.domain.user.application.query.UserQueryService;
import kgu.developers.domain.user.domain.User;
import kgu.developers.domain.user.domain.UserGlobalRole;
import kgu.developers.domain.user.domain.UserRepository;
import kgu.developers.domain.enrollment.domain.EnrollmentRepository;
import kgu.developers.admin.export.presentation.SectionExportAdminControllerImpl;
import kgu.developers.admin.team.application.TeamAdminFacade;
import kgu.developers.admin.team.presentation.TeamAdminControllerImpl;
import kgu.developers.admin.user.application.UserAdminFacade;
import kgu.developers.admin.user.presentation.UserAdminControllerImpl;
import kgu.developers.admin.user.presentation.response.UserAdminListResponse;
import kgu.developers.globalutils.jwt.JwtCookieAuthenticationFilter;
import kgu.developers.common.config.CorsConfig;
import kgu.developers.globalutils.jwt.JwtUtil;
import kgu.developers.globalutils.jwt.TokenRevocationStore;
import kgu.developers.globalutils.jwt.PasswordChangeRequirementChecker;

@WebMvcTest
@Import({SecurityConfig.class, JwtCookieAuthenticationFilter.class, JwtUtil.class, CorsConfig.class,
    UserAdminControllerImpl.class, TeamAdminControllerImpl.class, SectionExportAdminControllerImpl.class})
@TestPropertySource(properties = {
    "jwt.secret_key=local-dev-jwt-secret-key-0123456789",
    "jwt.issuer=kgudevelopers@gmail.com",
    "cors.allowed-origins=http://localhost:5173"
})
class SecurityConfigTest {

    private static final String REASON = "팀 배정 오류를 수정하고 학생들의 팀 구성을 다시 조정하기 위해 취소합니다.";

  private static final String ADMIN_URL = "/api/v1/admin/users";
  private static final String ROSTER_IMPORT_STATUS_URL =
      "/api/v1/admin/sections/1/roster-import-status";
  private static final String STUDENT_NUMBER = "202699999";
  private static final String RESET_URL = ADMIN_URL + "/" + STUDENT_NUMBER + "/password/reset";
  private static final String ORIGIN = "http://localhost:5173";

  @SpringBootConfiguration
  static class TestApp {
  }

  @Autowired
  private MockMvc mockMvc;

  @MockitoSpyBean
  private JwtUtil jwtUtil;

  @MockitoBean
  private UserAdminFacade userAdminFacade;

  @MockitoBean
  private TeamAdminFacade teamAdminFacade;

  @MockitoBean
  private SectionExportFacade sectionExportFacade;

  @Test
  @DisplayName("통합 내보내기는 미인증·학생·조교 요청을 거절한다")
  void exportRejectsUnauthenticatedAndNonAdmin() throws Exception {
    mockMvc.perform(get("/api/v1/admin/exports?year=2026&semester=FALL"))
        .andExpect(status().isUnauthorized());
    for (String role : List.of("USER", "ASSISTANT")) {
      mockMvc.perform(get("/api/v1/admin/exports?year=2026&semester=FALL").cookie(accessTokenCookie(role)))
          .andExpect(status().isForbidden());
    }
    verifyNoInteractions(sectionExportFacade);
  }

  @ParameterizedTest
  @EnumSource(value = UserGlobalRole.class, names = {"ADMIN", "SUPER_ADMIN"})
  @DisplayName("관리자 통합 내보내기는 비동기 응답까지 인증을 유지한다")
  void exportAllowsAdminAsyncResponse(UserGlobalRole globalRole) throws Exception {
    var users = new UserQueryService(org.mockito.Mockito.mock(UserRepository.class),
        org.mockito.Mockito.mock(EnrollmentRepository.class));
    var loginRole = users.getUserRole(User.builder().globalRole(globalRole).build());
    var startStreaming = new java.util.concurrent.CompletableFuture<Void>();
    given(sectionExportFacade.download(eq(2026), eq(kgu.developers.domain.course.domain.SemesterType.FALL),
        isNull(), isNull(), eq(STUDENT_NUMBER), anyLong()))
        .willReturn(output -> {
          startStreaming.join();
          output.write(new byte[] {1, 2, 3});
        });
    var pending = mockMvc.perform(get("/api/v1/admin/exports?year=2026&semester=FALL")
        .cookie(accessTokenCookie(loginRole.name()))).andReturn();
    startStreaming.complete(null);
    pending.getAsyncResult();
    mockMvc.perform(asyncDispatch(pending))
        .andExpect(status().isOk())
        .andExpect(content().bytes(new byte[] {1, 2, 3}));
    var issuedAt = org.mockito.ArgumentCaptor.forClass(Long.class);
    verify(sectionExportFacade).download(eq(2026), eq(kgu.developers.domain.course.domain.SemesterType.FALL),
        isNull(), isNull(), eq(STUDENT_NUMBER), issuedAt.capture());
    assertThat(issuedAt.getValue()).isPositive();
    verify(tokenRevocationStore).isRevoked(STUDENT_NUMBER, issuedAt.getValue());
  }

  @Test
  @DisplayName("최초 인증 후 토큰이 만료되어도 완료 디스패치에서 JWT를 재검사하지 않는다")
  void exportCompletesWithoutRevalidatingExpiredToken() throws Exception {
    var startStreaming = new java.util.concurrent.CompletableFuture<Void>();
    given(sectionExportFacade.download(eq(2026), eq(kgu.developers.domain.course.domain.SemesterType.FALL),
        isNull(), isNull(), eq(STUDENT_NUMBER), anyLong()))
        .willReturn(output -> {
          startStreaming.join();
          output.write(new byte[] {1, 2, 3});
        });
    Cookie cookie = accessTokenCookie("ADMIN");
    var pending = mockMvc.perform(get("/api/v1/admin/exports?year=2026&semester=FALL")
        .cookie(cookie)).andReturn();
    startStreaming.complete(null);
    pending.getAsyncResult();
    doThrow(new io.jsonwebtoken.ExpiredJwtException(null, null, "expired during download"))
        .when(jwtUtil).parseAccessTokenClaims(cookie.getValue());

    mockMvc.perform(asyncDispatch(pending))
        .andExpect(status().isOk())
        .andExpect(content().bytes(new byte[] {1, 2, 3}));
    verify(jwtUtil, times(1)).parseAccessTokenClaims(cookie.getValue());
  }

  @Test
  @DisplayName("확정 취소는 일반 사용자와 조교를 거부하고 상태 변경 경로를 호출하지 않는다")
  void unfinalizeRejectsNonAdmin() throws Exception {
    for (String role : List.of("USER", "ASSISTANT")) {
      mockMvc.perform(patch("/api/v1/admin/sections/1/teams/unfinalize")
          .cookie(accessTokenCookie(role)).with(csrf()))
          .andExpect(status().isForbidden());
    }
    verifyNoInteractions(teamAdminFacade);
  }

  @Test
  @DisplayName("확정 취소는 관리자 JWT와 CSRF가 있으면 호출자와 취소 사유를 전달한다")
  void unfinalizeAdminSuccess() throws Exception {
    mockMvc.perform(patch("/api/v1/admin/sections/1/teams/unfinalize")
        .cookie(accessTokenCookie("ADMIN")).with(csrf())
        .contentType("application/json").content("{\"reason\":\"" + REASON + "\"}"))
        .andExpect(status().isOk());
    verify(teamAdminFacade).unfinalizeTeams(1L, STUDENT_NUMBER, REASON);
  }

  @Test
  @DisplayName("확정 취소는 인증 또는 CSRF가 없으면 변경 경로를 호출하지 않는다")
  void unfinalizeRejectsUnauthenticatedOrMissingCsrf() throws Exception {
    mockMvc.perform(patch("/api/v1/admin/sections/1/teams/unfinalize").with(csrf()))
        .andExpect(status().isUnauthorized());
    mockMvc.perform(patch("/api/v1/admin/sections/1/teams/unfinalize").cookie(accessTokenCookie("ADMIN")))
        .andExpect(status().isForbidden());
    verifyNoInteractions(teamAdminFacade);
  }

  // Redis 없이 도는 슬라이스 테스트라 무효화 조회는 대역으로 둔다 (기본값 false = 무효화 안 됨).
  @MockitoBean
  private TokenRevocationStore tokenRevocationStore;

  @MockitoBean
  private PasswordChangeRequirementChecker passwordChangeRequirementChecker;

  private Cookie accessTokenCookie(String role) {
    return new Cookie("accessToken", jwtUtil.createAccessToken(STUDENT_NUMBER, role));
  }

  @Test
  @DisplayName("미인증 요청은 401을 응답한다")
  void unauthenticated() throws Exception {
    mockMvc.perform(get(ADMIN_URL))
        .andExpect(status().isUnauthorized())
        .andExpect(content().contentTypeCompatibleWith(org.springframework.http.MediaType.APPLICATION_JSON))
        .andExpect(content().encoding(UTF_8))
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
        .andExpect(jsonPath("$.message").value("인증이 필요합니다."));
  }

  @Test
  @DisplayName("일반 사용자 요청은 403을 응답한다")
  @WithMockUser(roles = "USER")
  void notAdmin() throws Exception {
    mockMvc.perform(get(ADMIN_URL))
        .andExpect(status().isForbidden())
        .andExpect(content().contentTypeCompatibleWith(org.springframework.http.MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("ACCESS_DENIED"))
        .andExpect(jsonPath("$.message").value("접근 권한이 없습니다."));
  }

  @Test
  @DisplayName("명단 반영 현황 경로는 일반 사용자도 인증 후 분반 권한 검증 단계로 전달한다")
  @WithMockUser(roles = "USER")
  void rosterImportStatusAuthenticatedUser() throws Exception {
    mockMvc.perform(get(ROSTER_IMPORT_STATUS_URL))
        .andExpect(result -> assertThat(result.getResponse().getStatus()).isNotEqualTo(403));
  }

  @Test
  @DisplayName("관리자 요청은 200을 응답한다")
  @WithMockUser(roles = "ADMIN")
  void admin() throws Exception {
    given(userAdminFacade.getAllUsers()).willReturn(UserAdminListResponse.from(List.of()));

    mockMvc.perform(get(ADMIN_URL))
        .andExpect(status().isOk());
  }

  @Test
  @DisplayName("ADMIN 역할의 accessToken 쿠키를 담으면 200을 응답한다")
  void adminAccessTokenCookie() throws Exception {
    given(userAdminFacade.getAllUsers()).willReturn(UserAdminListResponse.from(List.of()));

    mockMvc.perform(get(ADMIN_URL).cookie(accessTokenCookie("ADMIN")))
        .andExpect(status().isOk());
  }

  @Test
  @DisplayName("USER 역할의 accessToken 쿠키는 403을 응답한다")
  void studentAccessTokenCookie() throws Exception {
    mockMvc.perform(get(ADMIN_URL).cookie(accessTokenCookie("USER")))
        .andExpect(status().isForbidden());
  }

  @Test
  @DisplayName("ASSISTANT 역할의 accessToken 쿠키는 403을 응답한다")
  void assistantAccessTokenCookie() throws Exception {
    mockMvc.perform(get(ADMIN_URL).cookie(accessTokenCookie("ASSISTANT")))
        .andExpect(status().isForbidden());
  }

  @Test
  @DisplayName("비밀번호 초기화는 CSRF를 포함한 미인증 요청을 401로 거부한다")
  void resetPasswordUnauthenticated() throws Exception {
    mockMvc.perform(patch(RESET_URL).with(csrf()))
        .andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("비밀번호 초기화는 일반 사용자 JWT를 403으로 거부한다")
  void resetPasswordRejectsUser() throws Exception {
    mockMvc.perform(patch(RESET_URL).cookie(accessTokenCookie("USER")).with(csrf()))
        .andExpect(status().isForbidden());

    verifyNoInteractions(userAdminFacade);
  }

  @Test
  @DisplayName("비밀번호 초기화는 조교 JWT를 403으로 거부한다")
  void resetPasswordRejectsAssistant() throws Exception {
    mockMvc.perform(patch(RESET_URL).cookie(accessTokenCookie("ASSISTANT")).with(csrf()))
        .andExpect(status().isForbidden());

    verifyNoInteractions(userAdminFacade);
  }

  @Test
  @DisplayName("비밀번호 초기화는 관리자 JWT라도 CSRF 없이는 403으로 거부한다")
  void resetPasswordRejectsMissingCsrf() throws Exception {
    mockMvc.perform(patch(RESET_URL).cookie(accessTokenCookie("ADMIN")))
        .andExpect(status().isForbidden());

    verifyNoInteractions(userAdminFacade);
  }

  @Test
  @DisplayName("비밀번호 초기화는 관리자 JWT와 CSRF가 있으면 파사드에 호출자를 전달한다")
  void resetPasswordAdminSuccess() throws Exception {
    mockMvc.perform(patch(RESET_URL).cookie(accessTokenCookie("ADMIN")).with(csrf()))
        .andExpect(status().isNoContent());

    verify(userAdminFacade).resetPassword(STUDENT_NUMBER, STUDENT_NUMBER);
  }

  @Test
  @DisplayName("무효화된 accessToken 쿠키는 서명이 멀쩡해도 401을 응답한다 (탈퇴·강등 즉시 반영)")
  void revokedAccessTokenCookie() throws Exception {
    given(tokenRevocationStore.isRevoked(org.mockito.ArgumentMatchers.eq(STUDENT_NUMBER),
        org.mockito.ArgumentMatchers.any())).willReturn(true);

    mockMvc.perform(get(ADMIN_URL).cookie(accessTokenCookie("ADMIN")))
        .andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("위조된 accessToken 쿠키는 401을 응답한다")
  void forgedAccessTokenCookie() throws Exception {
    mockMvc.perform(get(ADMIN_URL).cookie(new Cookie("accessToken", "not-a-jwt")))
        .andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("HTTP Basic 자격 증명으로는 통과하지 못한다 (인증은 JWT 쿠키 전용)")
  void httpBasicIsRejected() throws Exception {
    String credentials = Base64.getEncoder().encodeToString("admin:admin".getBytes(UTF_8));

    mockMvc.perform(get(ADMIN_URL).header(HttpHeaders.AUTHORIZATION, "Basic " + credentials))
        .andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("API 문서 경로는 인증 없이 열려 있다")
  void docsArePermitted() throws Exception {
    mockMvc.perform(get("/v3/api-docs"))
        .andExpect(result -> assertThat(result.getResponse().getStatus()).isNotEqualTo(401));
  }

  @Test
  @DisplayName("CSRF 토큰이 없는 관리자 요청은 403을 응답한다")
  @WithMockUser(roles = "ADMIN")
  void adminWriteWithoutCsrfToken() throws Exception {
    mockMvc.perform(delete(ADMIN_URL + "/" + STUDENT_NUMBER))
        .andExpect(status().isForbidden())
        .andExpect(content().contentTypeCompatibleWith(org.springframework.http.MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("ACCESS_DENIED"))
        .andExpect(jsonPath("$.message").value("접근 권한이 없습니다."));
  }

  @Test
  @DisplayName("CSRF 토큰을 담은 관리자 요청은 통과한다")
  @WithMockUser(roles = "ADMIN")
  void adminWriteWithCsrfToken() throws Exception {
    mockMvc.perform(delete(ADMIN_URL + "/" + STUDENT_NUMBER).with(csrf()))
        .andExpect(status().isNoContent());
  }

  @Test
  @DisplayName("오류 페이지 디스패치는 인증을 요구하지 않는다")
  void errorDispatchIsPermitted() throws Exception {
    // 컨테이너가 오류를 렌더링하려고 다시 디스패치할 때 이 체인이 막으면,
    // 실제 400·405·500이 전부 본문 없는 401로 바뀐다.
    mockMvc.perform(get("/error").with(request -> {
          request.setDispatcherType(DispatcherType.ERROR);
          return request;
        }))
        .andExpect(result -> assertThat(result.getResponse().getStatus()).isNotEqualTo(401));
  }

  @Test
  @DisplayName("허용된 origin의 preflight 요청은 인증 없이 통과한다")
  void preflight() throws Exception {
    mockMvc.perform(options(ADMIN_URL)
            .header(HttpHeaders.ORIGIN, ORIGIN)
            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ORIGIN))
        .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"));
  }

  @Test
  @DisplayName("허용되지 않은 origin의 preflight 요청은 403을 응답한다")
  void preflightFromForeignOrigin() throws Exception {
    mockMvc.perform(options(ADMIN_URL)
            .header(HttpHeaders.ORIGIN, "http://evil.example.com")
            .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
        .andExpect(status().isForbidden());
  }
}
