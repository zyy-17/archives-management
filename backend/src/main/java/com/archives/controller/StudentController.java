package com.archives.controller;

import com.archives.common.Result;
import com.archives.dto.ArchiveDtos.DashboardStats;
import com.archives.dto.ArchiveDtos.UpdateStudentRequest;
import com.archives.security.AuthUser;
import com.archives.service.ArchiveService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class StudentController {
    private final ArchiveService archiveService;

    @GetMapping("/dashboard/stats")
    public Result<DashboardStats> dashboardStats() {
        return Result.ok(archiveService.getDashboardStats());
    }

    @GetMapping("/student/records")
    public Result<Map<String, Object>> pageRecords(@RequestParam(defaultValue = "1") int pageNum,
                                                   @RequestParam(defaultValue = "20") int pageSize,
                                                   @RequestParam(required = false) String college,
                                                   @RequestParam(required = false) String major,
                                                   @RequestParam(required = false) String className,
                                                   @RequestParam(required = false) Integer enrollYear,
                                                   @RequestParam(required = false) BigDecimal minGpa,
                                                   @RequestParam(required = false) BigDecimal maxGpa,
                                                   @RequestParam(required = false) String cet4Status,
                                                   @RequestParam(required = false) String cet6Status,
                                                   @RequestParam(required = false) String keyword,
                                                   @RequestParam(required = false) Integer complete) {
        return Result.ok(archiveService.pageStudentRecords(
                pageNum, pageSize, college, major, className, enrollYear,
                minGpa, maxGpa, cet4Status, cet6Status, keyword, complete
        ));
    }

    @GetMapping("/student/options")
    public Result<Map<String, Object>> options() {
        return Result.ok(archiveService.getStudentOptions());
    }

    @GetMapping("/student/export/excel")
    public ResponseEntity<byte[]> exportExcel(@RequestParam(required = false) String college,
                                              @RequestParam(required = false) String major,
                                              @RequestParam(required = false) String className,
                                              @RequestParam(required = false) Integer enrollYear,
                                              @RequestParam(required = false) BigDecimal minGpa,
                                              @RequestParam(required = false) BigDecimal maxGpa,
                                              @RequestParam(required = false) String cet4Status,
                                              @RequestParam(required = false) String cet6Status,
                                              @RequestParam(required = false) String keyword,
                                              @RequestParam(required = false) Integer complete,
                                              @RequestParam(required = false) List<Long> studentIds,
                                              @AuthenticationPrincipal AuthUser user) {
        byte[] bytes = archiveService.exportStudentsExcel(
                college, major, className, enrollYear, minGpa, maxGpa,
                cet4Status, cet6Status, keyword, complete, studentIds, user
        );
        String fname = "学生档案汇总-" + LocalDate.now() + ".xlsx";
        ContentDisposition cd = ContentDisposition.attachment().filename(fname, StandardCharsets.UTF_8).build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, cd.toString())
                .header(HttpHeaders.CONTENT_TYPE, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                .header("X-Content-Type-Options", "nosniff")
                .body(bytes);
    }

    @GetMapping("/student/export/zip")
    public ResponseEntity<byte[]> exportZip(@RequestParam(required = false) String college,
                                            @RequestParam(required = false) String major,
                                            @RequestParam(required = false) String className,
                                            @RequestParam(required = false) Integer enrollYear,
                                            @RequestParam(required = false) BigDecimal minGpa,
                                            @RequestParam(required = false) BigDecimal maxGpa,
                                            @RequestParam(required = false) String cet4Status,
                                            @RequestParam(required = false) String cet6Status,
                                            @RequestParam(required = false) String keyword,
                                            @RequestParam(required = false) Integer complete,
                                            @RequestParam(required = false) List<Long> studentIds,
                                            @AuthenticationPrincipal AuthUser user) {
        byte[] bytes = archiveService.exportStudentsZip(
                college, major, className, enrollYear, minGpa, maxGpa,
                cet4Status, cet6Status, keyword, complete, studentIds, user
        );
        String fname = "学生成绩单档案-" + LocalDate.now() + ".zip";
        ContentDisposition cd = ContentDisposition.attachment().filename(fname, StandardCharsets.UTF_8).build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, cd.toString())
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_OCTET_STREAM_VALUE)
                .header("X-Content-Type-Options", "nosniff")
                .body(bytes);
    }

    @PutMapping("/student/{id}")
    public Result<Void> updateStudent(@PathVariable Long id,
                                      @Valid @RequestBody UpdateStudentRequest req,
                                      @AuthenticationPrincipal AuthUser user) {
        archiveService.updateStudent(id, req, user);
        return Result.ok();
    }

    @DeleteMapping("/student/{id}")
    public Result<Void> deleteStudent(@PathVariable Long id,
                                      @AuthenticationPrincipal AuthUser user) {
        archiveService.deleteStudent(id, user);
        return Result.ok();
    }

    @PostMapping("/student/{id}/reset-password")
    public Result<Void> resetStudentPassword(@PathVariable Long id,
                                             @AuthenticationPrincipal AuthUser user) {
        archiveService.resetStudentPassword(id, user);
        return Result.ok();
    }
}
