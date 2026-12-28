package com.archives.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("student_course")
public class StudentCourse {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long documentId;
    private Long studentId;
    private String term;
    private String courseName;
    private BigDecimal credit;
    private String courseType;
    private String score;
    private String makeupScore;
    private String status;
    private BigDecimal confidence;
    private LocalDateTime createdAt;
}
