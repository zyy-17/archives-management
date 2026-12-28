package com.archives.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Data
public class OcrResultDto {
    private boolean ok;
    private String strategy;
    private String templateId;
    private BigDecimal confidence;
    private Integer elapsedMs;
    private String filename;
    private ParsedFields parsed;
    private Map<String, FieldMeta> fieldMeta;
    private List<CourseItem> courses;
    private CrossValidation crossValidation;
    private Map<String, Object> llmComparison;
    private List<String> warnings;
    private List<String> preprocessApplied;
    private List<String> rawHeaderLines;
    private List<String> rawSummaryLines;

    @Data
    public static class FieldMeta {
        private BigDecimal score;
        private List<Double> bbox;
    }

    @Data
    public static class CourseItem {
        private String term;
        private String courseName;
        private BigDecimal credit;
        private String courseType;
        private String score;
        private String makeupScore;
        private Double scoreNumeric;
        private String status;
        private BigDecimal confidence;
        private List<Double> bbox;
    }

    @Data
    public static class CrossValidation {
        private String status;
        private Integer courseCount;
        private BigDecimal calcTotalCredits;
        private BigDecimal calcAvgScore;
        private BigDecimal summaryTotalCredits;
        private BigDecimal summaryAvgScore;
        private BigDecimal creditDiff;
        private BigDecimal avgDiff;
        private Integer failedCount;
        private Integer makeupCount;
        private String message;
    }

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
