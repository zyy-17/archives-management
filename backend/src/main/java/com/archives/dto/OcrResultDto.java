package com.archives.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

@Data
public class OcrResultDto {
    private boolean ok;
    private String strategy;
    private BigDecimal confidence;
    private Integer elapsedMs;
    private String filename;
    private ParsedFields parsed;
    private List<String> warnings;
    private List<String> rawHeaderLines;
    private List<String> rawSummaryLines;

    @Data
    public static class ParsedFields {
        private String studentNo;
        private String name;
        private String gender;
        private String college;
        private String major;
        private String className;
        private String enrollmentDate;
        private String duration;
        private BigDecimal totalCredits;
        private BigDecimal avgScore;
        private BigDecimal gpa;
        private Integer cet4Score;
        private Integer cet6Score;
        private BigDecimal peScore;
    }
}
