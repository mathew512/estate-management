package com.kasa.estate_management.maintenance.controller;

import com.kasa.estate_management.auth.model.User;
import com.kasa.estate_management.common.Paging;
import com.kasa.estate_management.maintenance.dto.ComplaintDtos.AssignComplaintRequest;
import com.kasa.estate_management.maintenance.dto.ComplaintDtos.ComplaintResponse;
import com.kasa.estate_management.maintenance.dto.ComplaintDtos.CreateComplaintRequest;
import com.kasa.estate_management.maintenance.dto.ComplaintDtos.UpdateComplaintStatusRequest;
import com.kasa.estate_management.maintenance.dto.ComplaintViews.ComplaintView;
import com.kasa.estate_management.maintenance.model.Complaint;
import com.kasa.estate_management.maintenance.model.ComplaintStatus;
import com.kasa.estate_management.maintenance.service.ComplaintQueryService;
import com.kasa.estate_management.maintenance.service.ComplaintService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/complaints")
public class ComplaintController {

    private final ComplaintService complaintService;
    private final ComplaintQueryService queries;

    public ComplaintController(ComplaintService complaintService, ComplaintQueryService queries) {
        this.complaintService = complaintService;
        this.queries = queries;
    }

    @PostMapping
    public ResponseEntity<ComplaintResponse> create(@Valid @RequestBody CreateComplaintRequest request,
                                                    @AuthenticationPrincipal User currentUser) {
        Complaint complaint = complaintService.createComplaint(
            request.unitId(), request.tenantId(), request.category(),
            request.title(), request.description(), request.priority(), currentUser);
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(complaint));
    }

    /**
     * All filters are optional: ?open=true (pending or in progress), ?status=, ?unitId=, ?q= (part of a
     * tenant, unit, property or title), then ?limit= and ?offset=. The total is in the X-Total-Count header.
     */
    @GetMapping
    public ResponseEntity<List<ComplaintView>> list(
        @RequestParam(name = "status", required = false) ComplaintStatus status,
        @RequestParam(name = "open", required = false, defaultValue = "false") boolean open,
        @RequestParam(name = "q", required = false) String q,
        @RequestParam(name = "unitId", required = false) UUID unitId,
        @RequestParam(name = "limit", required = false) Integer limit,
        @RequestParam(name = "offset", required = false) Integer offset
    ) {
        return queries.search(status, open, q, unitId, null, Paging.of(limit, offset, 300, 300)).toResponse();
    }

    @GetMapping("/mine")
    public List<ComplaintView> mine(@AuthenticationPrincipal User currentUser) {
        return queries.search(null, false, null, null, currentUser.getId(), Paging.of(null, null, 300, 300)).items();
    }

    @GetMapping("/{id}")
    public ComplaintView getById(@PathVariable("id") UUID id) {
        return queries.get(id);
    }

    @PatchMapping("/{id}/assign")
    public ComplaintResponse assign(@PathVariable("id") UUID id,
                                    @Valid @RequestBody AssignComplaintRequest request) {
        return toResponse(complaintService.assign(id, request.staffUserId()));
    }

    @PatchMapping("/{id}/status")
    public ComplaintResponse updateStatus(@PathVariable("id") UUID id,
                                          @Valid @RequestBody UpdateComplaintStatusRequest request,
                                          @AuthenticationPrincipal User currentUser) {
        return toResponse(complaintService.updateStatus(id, request.status(), request.notes(), currentUser));
    }

    private ComplaintResponse toResponse(Complaint c) {
        return new ComplaintResponse(
            c.getId(),
            c.getUnit().getId(),
            c.getUnit().getUnitNumber(),
            c.getTenant().getId(),
            c.getTenant().getFullName(),
            c.getCategory(),
            c.getTitle(),
            c.getDescription(),
            c.getPriority(),
            c.getStatus(),
            c.getAssignedTo() != null ? c.getAssignedTo().getId() : null,
            c.getAssignedTo() != null ? c.getAssignedTo().getFullName() : null,
            c.getResolutionNotes(),
            c.getResolvedAt(),
            c.getCreatedAt(),
            c.getUpdatedAt()
        );
    }
}
