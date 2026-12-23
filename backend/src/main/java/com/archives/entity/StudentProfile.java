package com.archives.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("student_profile")
public class StudentProfile {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String studentNo;
    private String archiveCode;
    private String name;
    private String gender;
    private String college;
    private String major;
    private String className;
    private LocalDate enrollmentDate;
    private String duration;
    private BigDecimal totalCredits;
    private BigDecimal avgScore;
    private BigDecimal gpa;
    private Integer cet4Score;
    private Integer cet6Score;
    private BigDecimal peScore;
    private Integer archiveComplete;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
