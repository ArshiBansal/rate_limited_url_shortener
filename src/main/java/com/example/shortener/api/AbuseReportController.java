package com.example.shortener.api;

import com.example.shortener.service.AbuseReportService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/abuse/reports")
public class AbuseReportController {
    private final AbuseReportService reports;

    public AbuseReportController(AbuseReportService reports) {
        this.reports = reports;
    }

    @PostMapping
    public ResponseEntity<AbuseReportService.ReportAccepted> submit(
            @Valid @RequestBody ReportRequest request) {
        return ResponseEntity.accepted().body(reports.submit(request.alias(), request.reason()));
    }

    public record ReportRequest(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{3,32}") String alias,
            @NotBlank @Size(max = 500) String reason) {
    }
}
