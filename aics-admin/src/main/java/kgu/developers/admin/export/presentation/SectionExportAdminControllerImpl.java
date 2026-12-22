package kgu.developers.admin.export.presentation;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import kgu.developers.admin.export.application.SectionExportFacade;
import kgu.developers.domain.course.domain.SemesterType;
import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin")
public class SectionExportAdminControllerImpl implements SectionExportAdminController {

    private final SectionExportFacade sectionExportFacade;

    @Override
    @GetMapping("/exports")
    public ResponseEntity<StreamingResponseBody> download(
            @RequestParam int year,
            @RequestParam SemesterType semester,
            @RequestParam(required = false) List<Long> sectionIds,
            @RequestParam(required = false) List<String> include,
            Authentication authentication) {
        Long tokenIssuedAtMillis = authentication.getDetails() instanceof Long issuedAt ? issuedAt : null;
        StreamingResponseBody body = sectionExportFacade.download(year, semester, sectionIds, include,
                authentication.getName(), tokenIssuedAtMillis);
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(SectionExportFacade.archiveName(year, semester) + ".zip", StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.valueOf("application/zip"))
                .body(body);
    }
}
