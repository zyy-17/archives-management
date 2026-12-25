package com.archives.service;

import com.archives.dto.ArchiveDtos.StudentRecordItem;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

@Service
public class ExcelExportService {
    private static final String[] HEADERS = {
            "档案编号", "学号", "姓名", "性别", "学院", "专业", "班级",
            "入学日期", "学制", "总学分", "平均学分绩", "GPA",
            "CET4", "CET6", "体测成绩", "档案文件数", "完整状态"
    };

    private static final int[] COL_WIDTHS = {
            16, 14, 10, 7, 24, 24, 12,
            13, 8, 10, 12, 8,
            9, 9, 10, 12, 10
    };

    public byte[] exportStudentSummary(List<StudentRecordItem> rows) throws IOException {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("学生档案汇总");
            sheet.createFreezePane(0, 1);

            CellStyle headerStyle = wb.createCellStyle();
            Font headerFont = wb.createFont();
            headerFont.setBold(true);
            headerFont.setColor(IndexedColors.WHITE.getIndex());
            headerStyle.setFont(headerFont);
            headerStyle.setFillForegroundColor(IndexedColors.INDIGO.getIndex());
            headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            headerStyle.setAlignment(HorizontalAlignment.CENTER);
            headerStyle.setVerticalAlignment(VerticalAlignment.CENTER);

            Row headerRow = sheet.createRow(0);
            headerRow.setHeightInPoints(24);
            for (int i = 0; i < HEADERS.length; i++) {
                Cell c = headerRow.createCell(i);
                c.setCellValue(HEADERS[i]);
                c.setCellStyle(headerStyle);
                sheet.setColumnWidth(i, COL_WIDTHS[i] * 256);
            }

            int rIdx = 1;
            for (StudentRecordItem s : rows) {
                Row row = sheet.createRow(rIdx++);
                row.createCell(0).setCellValue(str(s.getArchiveCode()));
                row.createCell(1).setCellValue(str(s.getStudentNo()));
                row.createCell(2).setCellValue(str(s.getName()));
                row.createCell(3).setCellValue(str(s.getGender()));
                row.createCell(4).setCellValue(str(s.getCollege()));
                row.createCell(5).setCellValue(str(s.getMajor()));
                row.createCell(6).setCellValue(str(s.getClassName()));
                row.createCell(7).setCellValue(s.getEnrollmentDate() == null ? "" : s.getEnrollmentDate().toString());
                row.createCell(8).setCellValue(str(s.getDuration()));
                setNum(row, 9, s.getTotalCredits());
                setNum(row, 10, s.getAvgScore());
                setNum(row, 11, s.getGpa());
                setInt(row, 12, s.getCet4Score());
                setInt(row, 13, s.getCet6Score());
                setNum(row, 14, s.getPeScore());
                row.createCell(15).setCellValue(s.getFileCount() == null ? 0 : s.getFileCount());
                row.createCell(16).setCellValue(Boolean.TRUE.equals(s.getArchiveComplete()) ? "完整" : "缺项");
            }

            wb.write(out);
            return out.toByteArray();
        }
    }

    private static String str(String s) {
        return s == null ? "" : s;
    }

    private static void setNum(Row row, int col, Number n) {
        Cell cell = row.createCell(col);
        if (n != null) cell.setCellValue(n.doubleValue());
    }

    private static void setInt(Row row, int col, Integer n) {
        Cell cell = row.createCell(col);
        if (n != null) cell.setCellValue(n);
    }
}
