package com.example.shortener.api;

import com.example.shortener.config.ApiKeyPrincipal;
import com.example.shortener.service.ApiKeyService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Set;

@RestController
@RequestMapping("/api/v1")
public class AccountController {
    private final ApiKeyService apiKeys;

    public AccountController(ApiKeyService apiKeys) {
        this.apiKeys = apiKeys;
    }

    @PostMapping("/users")
    public ResponseEntity<ApiKeyService.KeyCreated> createOwner(
            @Valid @RequestBody CreateOwner request,
            HttpServletRequest servletRequest) {
        ApiKeyPrincipal principal = principal(servletRequest);
        if (!principal.administrator()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the bootstrap administrator can create owners");
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(apiKeys.createOwner(request.name(), principal.keyId(), request.scopes()));
    }

    @PostMapping("/keys")
    public ResponseEntity<ApiKeyService.KeyCreated> createKey(
            @Valid @RequestBody CreateKey request,
            HttpServletRequest servletRequest) {
        ApiKeyPrincipal principal = principal(servletRequest);
        principal.requireScope("keys:manage");
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(apiKeys.createKey(
                        principal.ownerId(), principal.keyId(), request.name(), request.scopes(), principal.scopes()));
    }

    @GetMapping("/keys")
    public ResponseEntity<Page<ApiKeyService.KeyMetadata>> listKeys(
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "0") int page,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "20") int size,
            HttpServletRequest servletRequest) {
        ApiKeyPrincipal principal = principal(servletRequest);
        principal.requireScope("keys:manage");
        validatePage(page, size);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(apiKeys.listKeys(principal.ownerId(), PageRequest.of(
                        page, size, Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by("id")))));
    }

    @GetMapping("/keys/audit")
    public ResponseEntity<Page<ApiKeyService.AuditEvent>> auditEvents(
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "0") int page,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "20") int size,
            HttpServletRequest servletRequest) {
        ApiKeyPrincipal principal = principal(servletRequest);
        principal.requireScope("keys:manage");
        validatePage(page, size);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(apiKeys.listAuditEvents(principal.ownerId(), PageRequest.of(page, size)));
    }

    @DeleteMapping("/keys/{keyId}")
    public ResponseEntity<Void> revokeKey(@PathVariable String keyId, HttpServletRequest servletRequest) {
        ApiKeyPrincipal principal = principal(servletRequest);
        principal.requireScope("keys:manage");
        if (principal.keyId().equals(keyId)) {
            throw new IllegalArgumentException("The key used for this request cannot revoke itself");
        }
        apiKeys.revokeKey(principal.ownerId(), keyId, principal.keyId());
        return ResponseEntity.noContent().build();
    }

    private void validatePage(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new IllegalArgumentException("page must be non-negative and size must be between 1 and 100");
        }
    }

    private ApiKeyPrincipal principal(HttpServletRequest request) {
        return (ApiKeyPrincipal) request.getAttribute(ApiKeyPrincipal.REQUEST_ATTRIBUTE);
    }

    public record CreateOwner(@NotBlank @Size(max = 120) String name, @Size(max = 3) Set<String> scopes) {
    }

    public record CreateKey(@NotBlank @Size(max = 120) String name, @Size(max = 3) Set<String> scopes) {
    }
}
