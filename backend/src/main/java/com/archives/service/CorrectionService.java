package com.archives.service;

import com.archives.common.BizException;
import com.archives.entity.ArchiveDocument;
import com.archives.entity.CorrectionRequest;
import com.archives.entity.StudentProfile;
import com.archives.mapper.ArchiveDocumentMapper;
import com.archives.mapper.CorrectionRequestMapper;
import com.archives.mapper.StudentProfileMapper;
import com.archives.security.AuthUser;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class CorrectionService {
    private static final Map<String, String> FIELD_LABELS = Map.ofEntries(
            Map.entry("name", "姓名"),
            Map.entry("gender", "性别"),
            Map.entry("college", "学院"),
            Map.entry("major", "专业"),
            Map.entry("className", "班级"),
            Map.entry("enrollmentDate", "入学日期"),
            Map.entry("duration", "学制"),
            Map.entry("totalCredits", "总学分"),
            Map.entry("avgScore", "平均学分绩"),
            Map.entry("gpa", "GPA"),
            Map.entry("cet4Score", "CET4"),
            Map.entry("cet6Score", "CET6"),
            Map.entry("peScore", "体测成绩")
    );

    private final CorrectionRequestMapper correctionMapper;
    private final ArchiveDocumentMapper docMapper;
    private final StudentProfileMapper studentMapper;
    private final AuditLogService auditLogService;

    @Data
    public static class SubmitCorrectionDto {
        private Long documentId;
        private String fieldName;
        private String currentValue;
        private String suggestedValue;
        private String reason;
    }

    @Data
    public static class ReviewCorrectionDto {
        private Boolean approve;
        private String reply;
        private Boolean applyChange;
    }

    public CorrectionRequest submit(SubmitCorrectionDto req, AuthUser user) {
        if (req.getDocumentId() == null) throw new BizException("缺少档案 ID");
        if (req.getFieldName() == null || !FIELD_LABELS.containsKey(req.getFieldName())) {
            throw new BizException("不支持的纠错字段");
        }
        if (req.getSuggestedValue() == null || req.getSuggestedValue().trim().isEmpty()) {
            throw new BizException("建议修改值不能为空");
        }
        ArchiveDocument doc = docMapper.selectById(req.getDocumentId());
        if (doc == null) throw new BizException(404, "档案不存在");

        StudentProfile student = doc.getStudentId() == null ? null : studentMapper.selectById(doc.getStudentId());
        if (!user.isAdmin()) {
            if (student == null || !user.id().equals(student.getUserId())) {
                throw new BizException(403, "只能对本人档案发起纠错申请");
            }
        }

        CorrectionRequest cr = new CorrectionRequest();
        cr.setDocumentId(doc.getId());
        cr.setStudentId(student == null ? null : student.getId());
        cr.setRequesterId(user.id());
        cr.setRequesterName(user.realName() != null && !user.realName().isBlank() ? user.realName() : user.username());
        cr.setStudentNo(student == null ? user.username() : student.getStudentNo());
        cr.setFieldName(req.getFieldName());
        cr.setFieldLabel(FIELD_LABELS.get(req.getFieldName()));
        cr.setCurrentValue(req.getCurrentValue());
        cr.setSuggestedValue(req.getSuggestedValue().trim());
        cr.setReason(req.getReason() == null ? "" : req.getReason().trim());
        cr.setStatus("PENDING");
        correctionMapper.insert(cr);

        auditLogService.record(user, "CORRECTION_SUBMIT", "DOCUMENT", String.valueOf(doc.getId()),
                "申请纠错字段「" + cr.getFieldLabel() + "」：" + cr.getCurrentValue() + " → " + cr.getSuggestedValue(), "SUCCESS");
        return cr;
    }

    public List<CorrectionRequest> listMy(AuthUser user) {
        return correctionMapper.selectList(new LambdaQueryWrapper<CorrectionRequest>()
                .eq(CorrectionRequest::getRequesterId, user.id())
                .orderByDesc(CorrectionRequest::getCreatedAt));
    }

    public List<CorrectionRequest> listAll(String status) {
        LambdaQueryWrapper<CorrectionRequest> qw = new LambdaQueryWrapper<>();
        if (status != null && !status.isBlank()) {
            qw.eq(CorrectionRequest::getStatus, status.trim().toUpperCase());
        }
        qw.orderByDesc(CorrectionRequest::getCreatedAt);
        return correctionMapper.selectList(qw);
    }

    @Transactional
    public CorrectionRequest review(Long id, ReviewCorrectionDto req, AuthUser admin) {
        CorrectionRequest cr = correctionMapper.selectById(id);
        if (cr == null) throw new BizException(404, "纠错申请不存在");
        if (!"PENDING".equals(cr.getStatus())) {
            throw new BizException("该申请已审核，请勿重复操作");
        }
        boolean approve = Boolean.TRUE.equals(req.getApprove());
        cr.setStatus(approve ? "APPROVED" : "REJECTED");
        cr.setReviewerId(admin.id());
        cr.setReviewerName(admin.realName() != null && !admin.realName().isBlank() ? admin.realName() : admin.username());
        cr.setReviewReply(req.getReply() == null ? "" : req.getReply().trim());
        cr.setReviewedAt(LocalDateTime.now());

        if (approve && !Boolean.FALSE.equals(req.getApplyChange()) && cr.getStudentId() != null) {
            StudentProfile student = studentMapper.selectById(cr.getStudentId());
            if (student != null) {
                applyFieldUpdate(student, cr.getFieldName(), cr.getSuggestedValue());
                studentMapper.updateById(student);
            }
        }
        correctionMapper.updateById(cr);

        auditLogService.record(admin, "CORRECTION_REVIEW", "DOCUMENT", String.valueOf(cr.getDocumentId()),
                (approve ? "通过" : "驳回") + "纠错申请「" + cr.getFieldLabel() + "」→ " + cr.getSuggestedValue(), "SUCCESS");
        return cr;
    }

    private void applyFieldUpdate(StudentProfile s, String field, String val) {
        try {
            switch (field) {
                case "name" -> s.setName(val);
                case "gender" -> s.setGender(val);
                case "college" -> s.setCollege(val);
                case "major" -> s.setMajor(val);
                case "className" -> s.setClassName(val);
                case "enrollmentDate" -> s.setEnrollmentDate(LocalDate.parse(val));
                case "duration" -> s.setDuration(val);
                case "totalCredits" -> s.setTotalCredits(new BigDecimal(val));
                case "avgScore" -> s.setAvgScore(new BigDecimal(val));
                case "gpa" -> s.setGpa(new BigDecimal(val));
                case "cet4Score" -> s.setCet4Score(Integer.parseInt(val));
                case "cet6Score" -> s.setCet6Score(Integer.parseInt(val));
                case "peScore" -> s.setPeScore(new BigDecimal(val));
                default -> throw new BizException("未知字段: " + field);
            }
        } catch (IllegalArgumentException e) {
            throw new BizException("建议修改值格式不正确，无法自动应用: " + val);
        }
    }
}
