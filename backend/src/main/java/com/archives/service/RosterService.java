package com.archives.service;

import com.archives.common.BizException;
import com.archives.entity.ArchiveDocument;
import com.archives.entity.StudentProfile;
import com.archives.mapper.ArchiveDocumentMapper;
import com.archives.mapper.StudentProfileMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class RosterService {
    private final StudentProfileMapper studentMapper;
    private final ArchiveDocumentMapper docMapper;

    @Data
    public static class RosterEntry {
        private String studentNo;
        private String name;
        private String className;
        private String college;
        private String major;
        private String archiveStatus;
        private String dbName;
        private Long latestDocId;
        private String note;
    }

    @Data
    public static class RosterCheckResult {
        private int total;
        private int matchedCount;
        private int missingCount;
        private int mismatchCount;
        private List<RosterEntry> matched = new ArrayList<>();
        private List<RosterEntry> missing = new ArrayList<>();
        private List<RosterEntry> mismatch = new ArrayList<>();
    }

    public RosterCheckResult checkRosterCsv(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BizException("请上传 CSV 花名册文件");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new BizException("读取 CSV 文件失败: " + e.getMessage());
        }

        List<RosterEntry> roster = parseCsv(bytes);
        if (roster.isEmpty()) {
            throw new BizException("CSV 中未解析到有效学号行，请确认包含「学号」「姓名」列");
        }

        List<StudentProfile> allStudents = studentMapper.selectList(null);
        Map<String, StudentProfile> dbByNo = allStudents.stream()
                .filter(s -> s.getStudentNo() != null && !s.getStudentNo().isBlank())
                .collect(Collectors.toMap(s -> s.getStudentNo().trim(), s -> s, (a, b) -> a));

        List<ArchiveDocument> archivedDocs = docMapper.selectList(new LambdaQueryWrapper<ArchiveDocument>()
                .eq(ArchiveDocument::getStatus, "ARCHIVED")
                .orderByDesc(ArchiveDocument::getArchivedAt)
                .orderByDesc(ArchiveDocument::getId));
        Map<Long, ArchiveDocument> latestDocByStudent = new HashMap<>();
        for (ArchiveDocument d : archivedDocs) {
            if (d.getStudentId() != null && !latestDocByStudent.containsKey(d.getStudentId())) {
                latestDocByStudent.put(d.getStudentId(), d);
            }
        }

        RosterCheckResult result = new RosterCheckResult();
        result.setTotal(roster.size());

        for (RosterEntry entry : roster) {
            String sno = entry.getStudentNo().trim();
            StudentProfile db = dbByNo.get(sno);
            if (db == null) {
                entry.setArchiveStatus("MISSING");
                entry.setNote("系统内尚未找到该生归档档案");
                result.getMissing().add(entry);
                continue;
            }
            if (db.getClassName() != null && !db.getClassName().isBlank()) {
                entry.setClassName(db.getClassName());
            }
            ArchiveDocument doc = latestDocByStudent.get(db.getId());
            if (doc == null) {
                entry.setDbName(db.getName());
                entry.setArchiveStatus("MISSING");
                entry.setNote("已建档但暂无已归档成绩单文件");
                result.getMissing().add(entry);
                continue;
            }
            entry.setDbName(db.getName());
            entry.setLatestDocId(doc.getId());
            String rName = entry.getName() == null ? "" : entry.getName().trim();
            String dName = db.getName() == null ? "" : db.getName().trim();
            if (!rName.isEmpty() && !dName.isEmpty() && !rName.equals(dName)) {
                entry.setArchiveStatus("MISMATCH");
                entry.setNote("学号相同但姓名不一致：名单「" + rName + "」 ≠ 识别「" + dName + "」");
                result.getMismatch().add(entry);
            } else {
                entry.setArchiveStatus("MATCHED");
                entry.setNote("学号与姓名双匹配，已正常归档");
                result.getMatched().add(entry);
            }
        }

        result.setMatchedCount(result.getMatched().size());
        result.setMissingCount(result.getMissing().size());
        result.setMismatchCount(result.getMismatch().size());
        return result;
    }

    public byte[] exportMissingExcel(RosterCheckResult check) throws IOException {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle headerStyle = wb.createCellStyle();
            Font headerFont = wb.createFont();
            headerFont.setBold(true);
            headerFont.setColor(IndexedColors.WHITE.getIndex());
            headerStyle.setFont(headerFont);
            headerStyle.setFillForegroundColor(IndexedColors.INDIGO.getIndex());
            headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            headerStyle.setAlignment(HorizontalAlignment.CENTER);

            writeSheet(wb, "缺交待催交", check.getMissing(), headerStyle, new String[]{"学号", "姓名", "学院", "专业", "说明"});
            writeSheet(wb, "姓名不一致", check.getMismatch(), headerStyle, new String[]{"学号", "名单姓名", "系统识别姓名", "说明"});

            wb.write(out);
            return out.toByteArray();
        }
    }

    private void writeSheet(Workbook wb, String name, List<RosterEntry> rows, CellStyle headerStyle, String[] headers) {
        Sheet sheet = wb.createSheet(name);
        sheet.createFreezePane(0, 1);
        Row hr = sheet.createRow(0);
        for (int i = 0; i < headers.length; i++) {
            Cell c = hr.createCell(i);
            c.setCellValue(headers[i]);
            c.setCellStyle(headerStyle);
            sheet.setColumnWidth(i, (i == headers.length - 1 ? 34 : 16) * 256);
        }
        int rIdx = 1;
        for (RosterEntry e : rows) {
            Row r = sheet.createRow(rIdx++);
            if (headers.length == 4) {
                r.createCell(0).setCellValue(safe(e.getStudentNo()));
                r.createCell(1).setCellValue(safe(e.getName()));
                r.createCell(2).setCellValue(safe(e.getDbName()));
                r.createCell(3).setCellValue(safe(e.getNote()));
            } else {
                r.createCell(0).setCellValue(safe(e.getStudentNo()));
                r.createCell(1).setCellValue(safe(e.getName()));
                r.createCell(2).setCellValue(safe(e.getCollege()));
                r.createCell(3).setCellValue(safe(e.getMajor()));
                r.createCell(4).setCellValue(safe(e.getNote()));
            }
        }
    }

    private List<RosterEntry> parseCsv(byte[] bytes) {
        String text = decodeSmart(bytes);
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        List<String> lines = new ArrayList<>();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(
                new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (!line.trim().isEmpty()) lines.add(line);
            }
        } catch (IOException ignored) {
        }
        if (lines.isEmpty()) return List.of();

        List<String> headerCols = splitCsvLine(lines.get(0));
        int idxNo = findCol(headerCols, "学号", "student_no", "studentno");
        int idxName = findCol(headerCols, "姓名", "name");
        int idxClass = findCol(headerCols, "班级", "class");
        int idxCollege = findCol(headerCols, "学院", "院系", "college");
        int idxMajor = findCol(headerCols, "专业", "major");

        if (idxNo < 0) {
            // 兜底：无表头时假设第 1 列学号、第 2 列姓名
            idxNo = 0;
            idxName = headerCols.size() > 1 ? 1 : -1;
        }

        List<RosterEntry> out = new ArrayList<>();
        int start = lines.get(0).contains("学号") ? 1 : 0;
        for (int i = start; i < lines.size(); i++) {
            List<String> cols = splitCsvLine(lines.get(i));
            if (idxNo >= cols.size()) continue;
            String sno = cols.get(idxNo).trim();
            if (sno.isEmpty()) continue;
            RosterEntry e = new RosterEntry();
            e.setStudentNo(sno);
            e.setName(idxName >= 0 && idxName < cols.size() ? cols.get(idxName).trim() : "");
            e.setClassName(idxClass >= 0 && idxClass < cols.size() ? cols.get(idxClass).trim() : "");
            e.setCollege(idxCollege >= 0 && idxCollege < cols.size() ? cols.get(idxCollege).trim() : "");
            e.setMajor(idxMajor >= 0 && idxMajor < cols.size() ? cols.get(idxMajor).trim() : "");
            out.add(e);
        }
        return out;
    }

    private String decodeSmart(byte[] bytes) {
        String utf8 = new String(bytes, StandardCharsets.UTF_8);
        if (!utf8.contains("\uFFFD")) return utf8;
        return new String(bytes, Charset.forName("GBK"));
    }

    private int findCol(List<String> headers, String... keys) {
        for (int i = 0; i < headers.size(); i++) {
            String h = headers.get(i).replace(" ", "").toLowerCase(Locale.ROOT);
            for (String k : keys) {
                if (h.contains(k.toLowerCase(Locale.ROOT))) return i;
            }
        }
        return -1;
    }

    private List<String> splitCsvLine(String line) {
        List<String> cols = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        boolean inQuote = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') {
                inQuote = !inQuote;
            } else if (ch == ',' && !inQuote) {
                cols.add(sb.toString());
                sb.setLength(0);
            } else {
                sb.append(ch);
            }
        }
        cols.add(sb.toString());
        return cols;
    }

    private String safe(String s) {
        return s == null ? "" : s;
    }
}
