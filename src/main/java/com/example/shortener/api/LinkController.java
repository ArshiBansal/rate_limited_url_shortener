package com.example.shortener.api;

import com.example.shortener.config.ApiKeyPrincipal;
import com.example.shortener.service.LinkService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/v1/links")
public class LinkController {
    private final LinkService links;

    public LinkController(LinkService links) {
        this.links = links;
    }

    @PostMapping
    public ResponseEntity<LinkResponses.Link> create(
            @Valid @RequestBody LinkRequests.CreateLink request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            HttpServletRequest servletRequest) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                links.create(request, principal(servletRequest).ownerId(), idempotencyKey));
    }

    @PostMapping("/bulk")
    public ResponseEntity<List<LinkResponses.Link>> createBulk(
            @Valid @RequestBody LinkRequests.BulkCreateLinks request,
            HttpServletRequest servletRequest) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                links.createBulk(request.links(), principal(servletRequest).ownerId()));
    }

    @GetMapping
    public Page<LinkResponses.Link> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            HttpServletRequest servletRequest) {
        if (page < 0 || size < 1 || size > 100) {
            throw new IllegalArgumentException("page must be non-negative and size must be between 1 and 100");
        }
        return links.list(principal(servletRequest).ownerId(),
                PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt")));
    }

    @GetMapping("/{alias}/stats")
    public LinkResponses.LinkStats stats(
            @PathVariable String alias,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to,
            HttpServletRequest servletRequest) {
        return links.stats(principal(servletRequest).ownerId(), alias, from, to);
    }

    @GetMapping(value = "/{alias}/stats.csv", produces = "text/csv")
    public ResponseEntity<String> exportStats(
            @PathVariable String alias,
            @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to,
            HttpServletRequest servletRequest) {
        LinkResponses.LinkStats stats = links.stats(principal(servletRequest).ownerId(), alias, from, to);
        StringBuilder csv = new StringBuilder("day,clicks\r\n");
        stats.clicksByDay().forEach(day -> csv.append(day.day()).append(',').append(day.clicks()).append("\r\n"));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/csv"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + alias + "-analytics.csv\"")
                .body(csv.toString());
    }

    @GetMapping("/{alias}")
    public LinkResponses.Link get(@PathVariable String alias, HttpServletRequest servletRequest) {
        return links.get(principal(servletRequest).ownerId(), alias);
    }

    @DeleteMapping("/{alias}")
    public ResponseEntity<Void> deactivate(@PathVariable String alias, HttpServletRequest servletRequest) {
        links.deactivate(principal(servletRequest).ownerId(), alias);
        return ResponseEntity.noContent().build();
    }

    private ApiKeyPrincipal principal(HttpServletRequest request) {
        return (ApiKeyPrincipal) request.getAttribute(ApiKeyPrincipal.REQUEST_ATTRIBUTE);
    }
}
