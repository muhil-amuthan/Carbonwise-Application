package com.carbonwise.controller;

import com.carbonwise.dto.ReportDTO;
import com.carbonwise.security.SecurityUtils;
import com.carbonwise.service.ReportService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/reports")
@RequiredArgsConstructor
public class ReportController {

    private final ReportService reportService;

    @GetMapping("/daily")
    public ResponseEntity<ReportDTO> getDaily(
            @RequestParam(required = false) String userId,
            Authentication authentication) {
        String targetUserId = SecurityUtils.resolveTargetUserId(authentication, userId);
        ReportDTO report = reportService.getDailyReport(targetUserId);
        return report != null ? ResponseEntity.ok(report) : ResponseEntity.notFound().build();
    }

    @GetMapping("/weekly")
    public ResponseEntity<ReportDTO> getWeekly(
            @RequestParam(required = false) String userId,
            Authentication authentication) {
        String targetUserId = SecurityUtils.resolveTargetUserId(authentication, userId);
        ReportDTO report = reportService.getWeeklyReport(targetUserId);
        return report != null ? ResponseEntity.ok(report) : ResponseEntity.notFound().build();
    }

    @GetMapping("/monthly")
    public ResponseEntity<ReportDTO> getMonthly(
            @RequestParam(required = false) String userId,
            Authentication authentication) {
        String targetUserId = SecurityUtils.resolveTargetUserId(authentication, userId);
        ReportDTO report = reportService.getMonthlyReport(targetUserId);
        return report != null ? ResponseEntity.ok(report) : ResponseEntity.notFound().build();
    }
}
