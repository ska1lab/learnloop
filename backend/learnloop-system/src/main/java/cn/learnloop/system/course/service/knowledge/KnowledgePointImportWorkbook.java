package cn.learnloop.system.course.service.knowledge;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.system.course.domain.enums.KnowledgeDifficulty;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.reader.CellType;
import org.dhatim.fastexcel.reader.ReadableWorkbook;
import org.dhatim.fastexcel.reader.Row;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/**
 * 课程知识点批量导入 XLSX 模板生成与安全解析器（最大 5 MiB、500 行、无宏、无外部链接、单工作表 6 列）。
 * <p>参照 LESSONS.md：使用 Commons Compress {@link ZipFile} 做内存 ZIP 预检，兼容 FastExcel 0.20.4 生成的 ZIP64 数据描述符。</p>
 */
public final class KnowledgePointImportWorkbook {

    public static final long DEFAULT_MAX_FILE_BYTES = 5L * 1024 * 1024;
    public static final int DEFAULT_MAX_ROWS = 500;
    public static final long DEFAULT_MAX_UNCOMPRESSED_BYTES = 64L * 1024 * 1024;
    private static final int MAX_ZIP_ENTRIES = 256;
    private static final int MAX_NAME_LENGTH = 128;
    public static final List<String> HEADERS = List.of("一级章节", "二级章节", "知识点名称", "难度", "预计时长", "教学重点");
    private static final List<String> FIELDS = List.of("level1Chapter", "level2Chapter", "pointName", "difficulty", "estimatedMinutes", "isKeyPoint");

    public record ParsedRow(
            int rowNumber,
            String level1Chapter,
            String level2Chapter,
            String pointName,
            String difficulty,
            Integer estimatedMinutes,
            boolean isKeyPoint,
            String errorField,
            String errorCode,
            String formatError
    ) {
    }

    public record ReadResult(byte[] fileBytes, List<ParsedRow> rows) {
    }

    private KnowledgePointImportWorkbook() {
    }

    public static void writeTemplate(OutputStream out) throws IOException {
        writeTemplate(out, DEFAULT_MAX_ROWS);
    }

    public static void writeTemplate(OutputStream out, int maxRows) throws IOException {
        int safeMaxRows = Math.max(1, maxRows);
        try (Workbook book = new Workbook(out, "LearnLoop", "1.0")) {
            var sheet = book.newWorksheet("知识点导入");
            for (int i = 0; i < HEADERS.size(); i++) {
                sheet.value(0, i, HEADERS.get(i));
                sheet.width(i, i <= 2 ? 26 : 16);
            }
            sheet.range(1, 0, safeMaxRows, HEADERS.size() - 1).style().format("@").set();
        }
    }

    public static List<ParsedRow> read(MultipartFile file) {
        return readWithBytes(file, DEFAULT_MAX_FILE_BYTES, DEFAULT_MAX_ROWS, DEFAULT_MAX_UNCOMPRESSED_BYTES).rows();
    }

    public static ReadResult readWithBytes(MultipartFile file,
                                           long maxFileBytes,
                                           int maxRows,
                                           long maxUncompressedBytes) {
        if (file == null || file.isEmpty()) {
            throw invalidTemplate("请选择非空的 .xlsx 文件");
        }
        String name = file.getOriginalFilename();
        if (name == null || !name.toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
            throw invalidTemplate("仅支持 .xlsx 格式文件");
        }
        if (file.getSize() > maxFileBytes) {
            throw limitExceeded(formatSizeLimitMessage(maxFileBytes));
        }
        try {
            byte[] bytes = file.getBytes();
            if (bytes.length == 0) {
                throw invalidTemplate("请选择非空的 .xlsx 文件");
            }
            if (bytes.length > maxFileBytes) {
                throw limitExceeded(formatSizeLimitMessage(maxFileBytes));
            }
            checkArchive(bytes, maxUncompressedBytes);
            List<ParsedRow> entries = parseWorkbookBytes(bytes, maxRows);
            return new ReadResult(bytes, entries);
        } catch (ServiceException ex) {
            throw ex;
        } catch (IOException | RuntimeException ex) {
            throw invalidTemplate("无法解析 XLSX 文件，请使用下载的标准模板");
        }
    }

    private static List<ParsedRow> parseWorkbookBytes(byte[] bytes, int maxRows) throws IOException {
        try (var book = new ReadableWorkbook(new ByteArrayInputStream(bytes))) {
            if (book.getSheets().count() != 1) {
                throw invalidTemplate("仅允许包含一个工作表");
            }
            try (var rows = book.getFirstSheet().openStream()) {
                var iterator = rows.iterator();
                if (!iterator.hasNext()) {
                    throw invalidTemplate("缺少表头，请下载并使用标准模板");
                }
                checkHeader(iterator.next());
                List<ParsedRow> entries = new ArrayList<>();
                int previous = 1;
                while (iterator.hasNext()) {
                    Row row = iterator.next();
                    if (row.getRowNum() <= previous) {
                        throw invalidTemplate("工作表行号异常");
                    }
                    previous = row.getRowNum();
                    ParsedRow parsed = parseRow(row);
                    if (parsed != null) {
                        entries.add(parsed);
                        if (entries.size() > maxRows) {
                            throw limitExceeded("单次最多导入 " + maxRows + " 行知识点数据");
                        }
                    }
                }
                if (entries.isEmpty()) {
                    throw invalidTemplate("请至少填写一行知识点数据");
                }
                return entries;
            }
        }
    }

    private static void checkArchive(byte[] bytes, long maxUncompressedBytes) throws IOException {
        if (!ReadableWorkbook.isOOXMLZipHeader(bytes)) {
            throw invalidTemplate("文件格式不是有效的 XLSX 工作簿");
        }
        var names = new HashSet<String>();
        long remaining = maxUncompressedBytes;
        try (var zip = ZipFile.builder().setByteArray(bytes).get()) {
            byte[] buffer = new byte[8192];
            var parts = zip.getEntries();
            while (parts.hasMoreElements()) {
                var part = parts.nextElement();
                String entryName = part.getName().toLowerCase(Locale.ROOT);
                if (!names.add(entryName)
                        || names.size() > MAX_ZIP_ENTRIES
                        || entryName.endsWith(".bin")
                        || entryName.contains("vbaproject")
                        || entryName.startsWith("xl/externallinks/")) {
                    throw invalidTemplate("工作簿包含宏、外部链接或不支持的内容");
                }
                if ("[content_types].xml".equals(entryName)) {
                    try (var content = zip.getInputStream(part)) {
                        byte[] manifest = content.readNBytes(256 * 1024 + 1);
                        String xml = new String(manifest, StandardCharsets.UTF_8);
                        if (manifest.length > 256 * 1024
                                || xml.toLowerCase(Locale.ROOT).contains("macroenabled")
                                || !xml.contains("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml")) {
                            throw invalidTemplate("仅支持不含宏的标准 XLSX 工作簿");
                        }
                    }
                }
                try (var stream = zip.getInputStream(part)) {
                    int n;
                    while ((n = stream.read(buffer)) != -1) {
                        remaining -= n;
                        if (remaining < 0) {
                            throw limitExceeded("工作簿解压体积超过安全上限");
                        }
                    }
                }
            }
        }
        if (!names.containsAll(List.of("[content_types].xml", "xl/workbook.xml", "xl/_rels/workbook.xml.rels"))) {
            throw invalidTemplate("工作簿结构不完整");
        }
    }

    private static void checkHeader(Row row) {
        if (row.getRowNum() != 1 || row.getCellCount() < HEADERS.size()) {
            throw invalidTemplate("请使用标准模板的六列表头（一级章节、二级章节、知识点名称、难度、预计时长、教学重点）");
        }
        for (var cell : row) {
            if (cell != null && cell.getType() != CellType.EMPTY && cell.getColumnIndex() >= HEADERS.size()) {
                throw invalidTemplate("表头包含模板外列，请使用标准模板");
            }
        }
        for (int i = 0; i < HEADERS.size(); i++) {
            String header = row.getCellAsString(i).map(String::strip).orElse(null);
            if (!HEADERS.get(i).equals(header)) {
                throw invalidTemplate("表头第 " + (i + 1) + " 列应为“" + HEADERS.get(i) + "”");
            }
        }
    }

    private static ParsedRow parseRow(Row row) {
        String[] values = new String[HEADERS.size()];
        boolean hasAnyContent = false;
        String errorField = null;
        String errorCode = null;
        String formatError = null;

        for (var cell : row) {
            if (cell == null || cell.getType() == CellType.EMPTY) {
                continue;
            }
            int col = cell.getColumnIndex();
            if (col >= HEADERS.size()) {
                throw invalidTemplate("第 " + row.getRowNum() + " 行含模板外列数据");
            }
            CellType type = cell.getType();
            if (type == CellType.STRING) {
                String text = cell.getText() == null ? "" : cell.getText().strip();
                if (!text.isEmpty()) {
                    hasAnyContent = true;
                    values[col] = text;
                }
            } else if (type == CellType.NUMBER && col == 4) {
                hasAnyContent = true;
                BigDecimal num = cell.asNumber();
                if (num == null) {
                    if (formatError == null) {
                        errorField = FIELDS.get(col);
                        errorCode = "INVALID_ROW_FORMAT";
                        formatError = "预计时长须为 1 到 10080 的正整数分钟";
                    }
                } else {
                    values[col] = num.toPlainString().strip();
                }
            } else {
                hasAnyContent = true;
                if (formatError == null) {
                    errorField = FIELDS.get(col);
                    errorCode = "INVALID_ROW_FORMAT";
                    formatError = col == 4
                            ? "预计时长须为文本或正整数，禁止公式、布尔值或错误值"
                            : "请使用文本格式，禁止公式、数字、布尔值或错误值";
                }
            }
        }

        if (!hasAnyContent) {
            return null;
        }
        String level1 = truncate(values[0]);
        String level2 = truncate(values[1]);
        String pointName = truncate(values[2]);

        if (formatError != null) {
            return new ParsedRow(row.getRowNum(), level1, level2, pointName, null, null, false,
                    errorField, errorCode, formatError);
        }

        if (values[0] != null && values[0].length() > MAX_NAME_LENGTH) {
            return rowError(row.getRowNum(), level1, level2, pointName, "level1Chapter", "INVALID_ROW_FORMAT",
                    "一级章节名称不能超过 128 个字符");
        }
        if (values[1] != null && values[1].length() > MAX_NAME_LENGTH) {
            return rowError(row.getRowNum(), level1, level2, pointName, "level2Chapter", "INVALID_ROW_FORMAT",
                    "二级章节名称不能超过 128 个字符");
        }
        if (values[1] != null && values[0] == null) {
            return rowError(row.getRowNum(), null, level2, pointName, "level1Chapter", "MISSING_LEVEL1_CHAPTER",
                    "填写二级章节时必须同时填写一级章节");
        }
        if (values[2] == null || values[2].isEmpty()) {
            return rowError(row.getRowNum(), level1, level2, null, "pointName", "INVALID_ROW_FORMAT",
                    "知识点名称不能为空");
        }
        if (values[2].length() > MAX_NAME_LENGTH) {
            return rowError(row.getRowNum(), level1, level2, pointName, "pointName", "INVALID_ROW_FORMAT",
                    "知识点名称不能超过 128 个字符");
        }

        String difficulty = null;
        if (values[3] != null) {
            difficulty = parseDifficulty(values[3]);
            if (difficulty == null) {
                return rowError(row.getRowNum(), level1, level2, pointName, "difficulty", "INVALID_ROW_FORMAT",
                        "难度仅支持：基础 / 进阶 / 挑战（或 BASIC / INTERMEDIATE / CHALLENGE）");
            }
        }

        Integer estimatedMinutes = null;
        if (values[4] != null) {
            estimatedMinutes = parseEstimatedMinutes(values[4]);
            if (estimatedMinutes == null) {
                return rowError(row.getRowNum(), level1, level2, pointName, "estimatedMinutes", "INVALID_ROW_FORMAT",
                        "预计时长须为 1 到 10080 之间的整数（分钟）");
            }
        }

        boolean isKeyPoint = false;
        if (values[5] != null) {
            Boolean parsedFlag = parseBooleanFlag(values[5]);
            if (parsedFlag == null) {
                return rowError(row.getRowNum(), level1, level2, pointName, "isKeyPoint", "INVALID_ROW_FORMAT",
                        "教学重点仅支持：是 / 否（或 true / false / 1 / 0 / Y / N）");
            }
            isKeyPoint = parsedFlag;
        }

        return new ParsedRow(row.getRowNum(), values[0], values[1], values[2], difficulty, estimatedMinutes, isKeyPoint,
                null, null, null);
    }

    private static String parseDifficulty(String raw) {
        String trimmed = raw.strip();
        if ("基础".equals(trimmed)) {
            return KnowledgeDifficulty.BASIC.name();
        }
        if ("进阶".equals(trimmed)) {
            return KnowledgeDifficulty.INTERMEDIATE.name();
        }
        if ("挑战".equals(trimmed)) {
            return KnowledgeDifficulty.CHALLENGE.name();
        }
        KnowledgeDifficulty code = KnowledgeDifficulty.fromCode(trimmed);
        return code != null ? code.name() : null;
    }

    private static Integer parseEstimatedMinutes(String raw) {
        String trimmed = raw.strip();
        try {
            BigDecimal bd = new BigDecimal(trimmed);
            bd = bd.stripTrailingZeros();
            if (bd.scale() > 0) {
                return null;
            }
            int value = bd.intValueExact();
            if (value < 1 || value > KnowledgePointTreeRules.MAX_ESTIMATED_MINUTES) {
                return null;
            }
            return value;
        } catch (NumberFormatException | ArithmeticException ex) {
            return null;
        }
    }

    private static Boolean parseBooleanFlag(String raw) {
        String lower = raw.strip().toLowerCase(Locale.ROOT);
        return switch (lower) {
            case "是", "true", "1", "y", "yes" -> Boolean.TRUE;
            case "否", "false", "0", "n", "no" -> Boolean.FALSE;
            default -> null;
        };
    }

    private static ParsedRow rowError(int rowNumber,
                                      String level1,
                                      String level2,
                                      String pointName,
                                      String field,
                                      String code,
                                      String message) {
        return new ParsedRow(rowNumber, level1, level2, pointName, null, null, false, field, code, message);
    }

    private static String truncate(String raw) {
        if (raw == null) {
            return null;
        }
        return raw.length() <= MAX_NAME_LENGTH ? raw : raw.substring(0, MAX_NAME_LENGTH);
    }

    private static ServiceException invalidTemplate(String message) {
        return new ServiceException(CourseErrorCodeConstants.COURSE_IMPORT_TEMPLATE_INVALID, message);
    }

    private static String formatSizeLimitMessage(long maxFileBytes) {
        long mib = 1024L * 1024L;
        if (maxFileBytes % mib == 0) {
            return "导入文件大小超过 " + (maxFileBytes / mib) + " MiB 限制";
        }
        return "导入文件大小超过上限（" + maxFileBytes + " 字节）";
    }

    private static ServiceException limitExceeded(String message) {
        return new ServiceException(CourseErrorCodeConstants.COURSE_IMPORT_LIMIT_EXCEEDED, message);
    }
}
