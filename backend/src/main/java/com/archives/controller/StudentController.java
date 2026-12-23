package com.archives.controller;

import com.archives.common.Result;
import com.archives.dto.ArchiveDtos.DashboardStats;
import com.archives.dto.ArchiveDtos.UpdateStudentRequest;
import com.archives.service.ArchiveService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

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
                                                   @RequestParam(required = false) String className,
                                                   @RequestParam(required = false) String keyword,
                                                   @RequestParam(required = false) Integer complete) {
        return Result.ok(archiveService.pageStudentRecords(pageNum, pageSize, college, className, keyword, complete));
    }

    @GetMapping("/student/options")
    public Result<Map<String, Object>> options() {
        return Result.ok(archiveService.getStudentOptions());
    }

    @PutMapping("/student/{id}")
    public Result<Void> updateStudent(@PathVariable Long id,
                                      @Valid @RequestBody UpdateStudentRequest req) {
        archiveService.updateStudent(id, req);
        return Result.ok();
    }

    @DeleteMapping("/student/{id}")
    public Result<Void> deleteStudent(@PathVariable Long id) {
        archiveService.deleteStudent(id);
        return Result.ok();
    }
}
