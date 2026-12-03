package com.example.shortener.api;

import com.example.shortener.service.LinkService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/links")
public class LinkController {
    private final LinkService links;

    public LinkController(LinkService links) {
        this.links = links;
    }

    @PostMapping
    public ResponseEntity<LinkResponses.Link> create(@Valid @RequestBody LinkRequests.CreateLink request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(links.create(request));
    }

    @GetMapping
    public Page<LinkResponses.Link> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new IllegalArgumentException("page must be non-negative and size must be between 1 and 100");
        }
        return links.list(PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt")));
    }

    @GetMapping("/{alias}/stats")
    public LinkResponses.LinkStats stats(@PathVariable String alias) {
        return links.stats(alias);
    }

    @GetMapping("/{alias}")
    public LinkResponses.Link get(@PathVariable String alias) {
        return links.get(alias);
    }

    @DeleteMapping("/{alias}")
    public ResponseEntity<Void> deactivate(@PathVariable String alias) {
        links.deactivate(alias);
        return ResponseEntity.noContent().build();
    }
}
