package com.growfin.stockpilot.movement;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.security.Principal;

@RestController
@RequestMapping("/api/movements")
public class MovementController {

    private final MovementService movementService;

    public MovementController(MovementService movementService) {
        this.movementService = movementService;
    }

    @PostMapping
    // The shared movement endpoint checks the requested type before the business service runs.
    @PreAuthorize("#request.type().name() != 'ADJUSTMENT' or hasRole('MANAGER')")
    public ResponseEntity<MovementResponse> create(
            @RequestHeader(name = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody MovementRequest request, Principal principal) {
        // Resource Server supplies the verified account ID. The caller cannot choose the audit identity.
        String createdBy = principal.getName();
        MovementService.CreationResult result = movementService.create(request, key, createdBy);
        URI location = ServletUriComponentsBuilder.fromCurrentRequestUri()
                .path("/{id}").buildAndExpand(result.movement().id()).toUri();
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).location(location).body(result.movement());
    }

    @GetMapping("/{id}")
    public MovementResponse get(@PathVariable Long id) {
        return movementService.get(id);
    }

    @GetMapping
    public PagedModel<MovementResponse> list(
            @RequestParam(required = false) @Positive Long itemId,
            @RequestParam(required = false) MovementType type,
            @RequestParam(required = false) MovementStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return new PagedModel<>(movementService.list(itemId, type, status, page, size));
    }
}
