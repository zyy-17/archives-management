package com.archives.controller;

import com.archives.common.Result;
import com.archives.entity.CorrectionRequest;
import com.archives.security.AuthUser;
import com.archives.service.CorrectionService;
import com.archives.service.CorrectionService.ReviewCorrectionDto;
import com.archives.service.CorrectionService.SubmitCorrectionDto;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/correction")
@RequiredArgsConstructor
public class CorrectionController {
    private final CorrectionService correctionService;

    @PostMapping
    public Result<CorrectionRequest> submit(@RequestBody SubmitCorrectionDto req,
                                            @AuthenticationPrincipal AuthUser user) {
        return Result.ok(correctionService.submit(req, user));
    }

    @GetMapping("/my")
    public Result<List<CorrectionRequest>> myList(@AuthenticationPrincipal AuthUser user) {
        return Result.ok(correctionService.listMy(user));
    }

    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/list")
    public Result<List<CorrectionRequest>> listAll(@RequestParam(required = false) String status) {
        return Result.ok(correctionService.listAll(status));
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/{id}/review")
    public Result<CorrectionRequest> review(@PathVariable Long id,
                                            @RequestBody ReviewCorrectionDto req,
                                            @AuthenticationPrincipal AuthUser user) {
        return Result.ok(correctionService.review(id, req, user));
    }
}
