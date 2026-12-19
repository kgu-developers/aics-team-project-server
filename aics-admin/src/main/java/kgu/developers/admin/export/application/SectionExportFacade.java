package kgu.developers.admin.export.application;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;

import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import kgu.developers.common.exception.CustomException;
import kgu.developers.common.exception.GlobalExceptionCode;
import kgu.developers.domain.course.domain.SemesterType;
import kgu.developers.domain.section.application.query.SectionQueryService;
import kgu.developers.domain.section.domain.SectionDetail;
import kgu.developers.domain.user.application.query.UserQueryService;
import kgu.developers.domain.user.domain.UserGlobalRole;
import kgu.developers.globalutils.jwt.TokenRevocationStore;

@Component
public class SectionExportFacade {

    private final SectionQueryService sectionQueryService;
    private final Clock serviceClock;
    private final UserQueryService userQueryService;
    private final TokenRevocationStore tokenRevocationStore;
    private final TransactionTemplate providerTransaction;
    private final Map<String, ExportSheetProvider> providers = new TreeMap<>();

    public SectionExportFacade(SectionQueryService sectionQueryService, List<ExportSheetProvider> providers, Clock serviceClock,
            PlatformTransactionManager transactionManager, UserQueryService userQueryService,
            TokenRevocationStore tokenRevocationStore) {
        this.sectionQueryService = sectionQueryService;
        this.serviceClock = serviceClock;
        this.userQueryService = userQueryService;
        this.tokenRevocationStore = tokenRevocationStore;
        this.providerTransaction = new TransactionTemplate(transactionManager);
        this.providerTransaction.setReadOnly(true);
        this.providerTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        this.providerTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        for (ExportSheetProvider provider : providers) {
            String key = provider.key();
            if (key == null || key.isBlank() || this.providers.putIfAbsent(key, provider) != null) {
                throw new IllegalArgumentException("내보내기 항목 key는 비어 있거나 중복될 수 없습니다: " + key);
            }
        }
    }

    public static String archiveName(int year, SemesterType semester) {
        String term = switch (semester) {
            case SPRING -> "1";
            case FALL -> "2";
            case SUMMER -> "여름";
            case WINTER -> "겨울";
        };
        return year + "-" + term + "_학기종료_데이터";
    }

    public StreamingResponseBody download(int year, SemesterType semester, List<Long> sectionIds,
            List<String> include, String professorId, Long tokenIssuedAtMillis) {
        if (year < 1 || semester == null) {
            throw new CustomException(GlobalExceptionCode.INVALID_INPUT);
        }
        List<SectionDetail> owned = sectionQueryService.getSectionsByProfessorId(professorId, null, year, semester)
                .stream()
                .sorted(Comparator.comparing(detail -> detail.section().getId()))
                .toList();
        Set<Long> allowed = owned.stream().map(detail -> detail.section().getId()).collect(Collectors.toSet());
        Set<Long> requested = sectionIds == null || sectionIds.isEmpty() ? allowed : new HashSet<>(sectionIds);
        if (!allowed.containsAll(requested)) {
            throw new AccessDeniedException("해당 학기의 담당 분반만 내보낼 수 있습니다.");
        }
        if (requested.isEmpty()) {
            throw new CustomException(GlobalExceptionCode.INVALID_INPUT);
        }
        List<SectionDetail> selectedSections = owned.stream()
                .filter(detail -> requested.contains(detail.section().getId())).toList();
        Set<String> keys = include == null || include.isEmpty() ? providers.keySet() : new HashSet<>(include);
        if (keys.isEmpty() || !providers.keySet().containsAll(keys)) {
            throw new CustomException(GlobalExceptionCode.INVALID_INPUT);
        }
        List<ExportSheetProvider> selected = keys.stream().sorted().map(providers::get).toList();
        String root = archiveName(year, semester) + "/";
        StringBuilder readme = new StringBuilder()
                .append("추출 요청 시각: ").append(ZonedDateTime.now(serviceClock)).append("\n")
                .append("기준 학기: ").append(year).append(" / ").append(semester).append("\n")
                .append("선택 항목: ").append(String.join(", ", keys.stream().sorted().toList())).append("\n")
                .append("기준: 각 항목은 추출 시점의 현재 데이터를 조회하며 전체 데이터의 동일 시점 스냅샷은 아닙니다.\n")
                .append("인가: 각 Provider 호출 전에 토큰 철회를 확인하고 관리자 권한과 담당권을 같은 DB 스냅샷에서 재확인합니다. 권한 상실 시 이후 호출은 중단합니다.\n")
                .append("누락 상태: 선택한 항목의 Provider가 제공하지 않는 제출 원본과 PDF는 포함하지 않습니다.\n")
                .append("데이터 조회·파일 생성 실패 시 다운로드를 중단합니다. 전송 중 실패한 ZIP은 다시 다운로드해야 합니다.\n");
        for (SectionDetail detail : selectedSections) {
            readme.append(folderName(detail)).append(": ")
                    .append(detail.section().getName()).append(" (ID: ")
                    .append(detail.section().getId()).append(")\n");
        }
        return outputStream -> writeZip(outputStream, root, readme.toString(), selectedSections, selected, professorId, tokenIssuedAtMillis);
    }

    private String folderName(SectionDetail detail) {
        return "분반%02d".formatted(detail.section().getId());
    }

    private void writeZip(OutputStream outputStream, String root, String readme,
            List<SectionDetail> sections, List<ExportSheetProvider> selected, String professorId, Long tokenIssuedAtMillis) throws IOException {
        try (ExportZipOutputStream zip = new ExportZipOutputStream(outputStream)) {
            zip.putNextEntry(new ZipEntry(root + "README.txt"));
            zip.write(readme.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            for (SectionDetail detail : sections) {
                String folder = root + folderName(detail) + "/";
                try (SXSSFWorkbook workbook = new SXSSFWorkbook(100)) {
                    workbook.setCompressTempFiles(true);
                    for (ExportSheetProvider provider : selected) {
                        withCurrentAccess(detail.section().getId(), professorId, tokenIssuedAtMillis,
                            () -> provider.write(workbook, detail.section().getId()));
                    }
                    zip.putNextEntry(new ZipEntry(folder + folderName(detail) + "_학기결과.xlsx"));
                    workbook.write(zip);
                    zip.closeEntry();
                }
                zip.putNextEntry(new ZipEntry(folder + "제출원본/"));
                zip.closeEntry();
                for (ExportSheetProvider provider : selected) {
                    withCurrentAccess(detail.section().getId(), professorId, tokenIssuedAtMillis, () -> {
                        try {
                            provider.writeFiles(zip, folder, detail.section().getId());
                        } catch (IOException exception) {
                            throw new UncheckedIOException(exception);
                        }
                    });
                }
            }
            zip.finish();
        } catch (UncheckedIOException exception) {
            throw exception.getCause();
        }
    }

    private void withCurrentAccess(Long sectionId, String professorId, Long tokenIssuedAtMillis, Runnable action) {
        if (tokenRevocationStore.isRevoked(professorId, tokenIssuedAtMillis)) {
            throw new AccessDeniedException("인증 정보가 무효화되었습니다.");
        }
        // 관리자 권한·담당권 확인과 Provider 조회에 같은 DB 스냅샷을 사용한다.
        providerTransaction.executeWithoutResult(status -> {
            if (userQueryService.getUserByStudentNumber(professorId).getGlobalRole() != UserGlobalRole.ADMIN) {
                throw new AccessDeniedException("관리자 권한이 필요합니다.");
            }
            if (!sectionQueryService.isActiveSectionOwnedByProfessor(sectionId, professorId)) {
                throw new AccessDeniedException("현재 담당 분반만 내보낼 수 있습니다.");
            }
            action.run();
        });
    }
}
