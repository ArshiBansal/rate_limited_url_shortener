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
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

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
                .body(apiKeys.createOwner(request.name()));
    }

    @PostMapping("/keys")
    public ResponseEntity<ApiKeyService.KeyCreated> createKey(
            @Valid @RequestBody CreateKey request,
            HttpServletRequest servletRequest) {
        ApiKeyPrincipal principal = principal(servletRequest);
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(apiKeys.createKey(principal.ownerId(), request.name()));
    }

    @DeleteMapping("/keys/{keyId}")
    public ResponseEntity<Void> revokeKey(@PathVariable String keyId, HttpServletRequest servletRequest) {
        ApiKeyPrincipal principal = principal(servletRequest);
        if (principal.keyId().equals(keyId)) {
            throw new IllegalArgumentException("The key used for this request cannot revoke itself");
        }
        apiKeys.revokeKey(principal.ownerId(), keyId);
        return ResponseEntity.noContent().build();
    }

    private ApiKeyPrincipal principal(HttpServletRequest request) {
        return (ApiKeyPrincipal) request.getAttribute(ApiKeyPrincipal.REQUEST_ATTRIBUTE);
    }

    public record CreateOwner(@NotBlank @Size(max = 120) String name) {
    }

    public record CreateKey(@NotBlank @Size(max = 120) String name) {
    }
}
