package com.example.shortener.api;

import com.example.shortener.config.ApiKeyPrincipal;
import com.example.shortener.service.AbuseReportService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/admin/abuse-reports")
public class AbuseModerationController {
    private final AbuseReportService reports;

    public AbuseModerationController(AbuseReportService reports) {
        this.reports = reports;
    }

    @GetMapping
    public Page<AbuseReportService.ReportView> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            HttpServletRequest request) {
        requireAdministrator(request);
        validatePage(page, size);
        return reports.list(PageRequest.of(
                page, size, Sort.by(Sort.Direction.DESC, "reportedAt").and(Sort.by(Sort.Direction.DESC, "id"))));
    }

    @PostMapping("/{reportId}/reactivate")
    public ResponseEntity<Void> reactivate(
            @PathVariable Long reportId,
            HttpServletRequest request) {
        ApiKeyPrincipal principal = requireAdministrator(request);
        reports.reactivateByAdministrator(reportId, principal.keyId());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{reportId}/disable")
    public ResponseEntity<Void> disable(
            @PathVariable Long reportId,
            HttpServletRequest request) {
        ApiKeyPrincipal principal = requireAdministrator(request);
        reports.disableByAdministrator(reportId, principal.keyId());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{reportId}/dismiss")
    public ResponseEntity<Void> dismiss(
            @PathVariable Long reportId,
            HttpServletRequest request) {
        ApiKeyPrincipal principal = requireAdministrator(request);
        reports.dismissByAdministrator(reportId, principal.keyId());
        return ResponseEntity.noContent().build();
    }

    private ApiKeyPrincipal requireAdministrator(HttpServletRequest request) {
        Object value = request.getAttribute(ApiKeyPrincipal.REQUEST_ATTRIBUTE);
        if (!(value instanceof ApiKeyPrincipal principal) || !principal.administrator()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the bootstrap administrator can moderate reports");
        }
        return principal;
    }

    private void validatePage(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new IllegalArgumentException("page must be non-negative and size must be between 1 and 100");
        }
    }
}
