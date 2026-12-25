package cn.learnloop.system.system.service.user;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.system.system.domain.bo.CreateUserBO;
import cn.learnloop.system.system.domain.vo.UserImportResultVO.RowError;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.dhatim.fastexcel.Workbook;
import org.dhatim.fastexcel.reader.CellType;
import org.dhatim.fastexcel.reader.ReadableWorkbook;
import org.dhatim.fastexcel.reader.Row;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

public final class UserImportWorkbook {
    private static final List<String> HEADERS = List.of("登录名", "姓名", "用户类型", "学院", "专业", "年级", "行政班级", "职称");

    private static final List<String> FIELDS = List.of("username", "realName", "userType", "college", "major",
            "grade", "className", "professionalTitle");
    private static final int MAX_ROWS = 500;

    record Entry(int row, CreateUserBO input) {
    }

    private UserImportWorkbook() {
    }

    public static void writeTemplate(OutputStream out) throws IOException {
        try (Workbook book = new Workbook(out, "LearnLoop", "1.0")) {
            var sheet = book.newWorksheet("批量开户");
            for (int i = 0; i < HEADERS.size(); i++) {
                sheet.value(0, i, HEADERS.get(i));
                sheet.width(i, 20);
            }
            sheet.range(1, 0, MAX_ROWS, HEADERS.size() - 1).style().format("@").set();
        }
    }

    static List<Entry> read(MultipartFile file, List<RowError> errors) {
        String name = file == null ? null : file.getOriginalFilename();
        if (name == null || !name.toLowerCase(Locale.ROOT).endsWith(".xlsx")
                || file.isEmpty() || file.getSize() > 2 * 1024 * 1024) {
            throw invalid("请选择不超过 2 MB 的 XLSX 文件");
        }
        try {
            byte[] bytes = file.getBytes();
            checkArchive(bytes);
            try (var book = new ReadableWorkbook(new ByteArrayInputStream(bytes))) {
                if (book.getSheets().count() != 1) {
                    throw invalid("仅允许一个工作表");
                }
                try (var rows = book.getFirstSheet().openStream()) {
                    var iterator = rows.iterator();
                    if (!iterator.hasNext()) {
                        throw invalid("缺少表头");
                    }
                    checkHeader(iterator.next());
                    List<Entry> entries = new ArrayList<>();
                    int previous = 1;
                    while (iterator.hasNext()) {
                        Row row = iterator.next();
                        if (row.getRowNum() <= previous) {
                            throw invalid("工作表行号异常");
                        }
                        previous = row.getRowNum();
                        Entry entry = parseRow(row, errors);
                        if (entry != null) {
                            entries.add(entry);
                            if (entries.size() > MAX_ROWS) {
                                throw invalid("每次最多导入 500 行数据");
                            }
                        }
                    }
                    if (entries.isEmpty()) {
                        throw invalid("请填写至少一行数据");
                    }
                    return entries;
                }
            }
        } catch (ServiceException ex) {
            throw ex;
        } catch (IOException | RuntimeException ex) {
            throw invalid("无法解析 XLSX 文件，请使用下载的模板");
        }
    }

    private static void checkArchive(byte[] bytes) throws IOException {
        if (!ReadableWorkbook.isOOXMLZipHeader(bytes)) {
            throw invalid("文件格式不是 XLSX");
        }
        var names = new HashSet<String>();
        // 使用与 FastExcel 相同的 ZIP 目录解析器，支持含 ZIP64 数据描述符的模板。
        try (var zip = ZipFile.builder().setByteArray(bytes).get()) {
            byte[] buffer = new byte[8192];
            int remaining = 32 * 1024 * 1024;
            var parts = zip.getEntries();
            while (parts.hasMoreElements()) {
                var part = parts.nextElement();
                String name = part.getName().toLowerCase(Locale.ROOT);
                if (!names.add(name) || names.size() > 256 || name.endsWith(".bin")) {
                    throw invalid("工作簿含异常或不支持的内容");
                }
                if (name.equals("[content_types].xml")) {
                    try (var content = zip.getInputStream(part)) {
                        byte[] manifest = content.readNBytes(256 * 1024 + 1);
                        String xml = new String(manifest, java.nio.charset.StandardCharsets.UTF_8);
                        if (manifest.length > 256 * 1024 || xml.contains("macroEnabled")
                                || !xml.contains("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml")) {
                            throw invalid("仅支持不含宏的 XLSX 工作簿");
                        }
                    }
                }
                try (var stream = zip.getInputStream(part)) {
                    int n;
                    while ((n = stream.read(buffer)) != -1) {
                        remaining -= n;
                        if (remaining < 0) {
                            throw invalid("工作簿解压后超过 32 MB");
                        }
                    }
                }
            }
        }
        if (!names.containsAll(List.of("[content_types].xml", "xl/workbook.xml", "xl/_rels/workbook.xml.rels"))) {
            throw invalid("工作簿结构不完整");
        }
    }

    private static void checkHeader(Row row) {
        if (row.getRowNum() != 1 || row.getCellCount() != HEADERS.size()) {
            throw invalid("请使用模板的八列表头");
        }
        for (int i = 0; i < HEADERS.size(); i++) {
            if (!HEADERS.get(i).equals(row.getCellAsString(i).orElse(null))) {
                throw invalid("表头第 " + (i + 1) + " 列应为" + HEADERS.get(i));
            }
        }
    }

    private static Entry parseRow(Row row, List<RowError> errors) {
        String[] values = new String[HEADERS.size()];
        boolean empty = true;
        for (var cell : row) {
            if (cell == null || cell.getType() == CellType.EMPTY) {
                continue;
            }
            int col = cell.getColumnIndex();
            if (col >= values.length) {
                throw invalid("第 " + row.getRowNum() + " 行含模板外数据");
            }
            if (cell.getType() != CellType.STRING && !(col > 0 && cell.getType() == CellType.NUMBER)) {
                errors.add(new RowError(row.getRowNum(), FIELDS.get(col), "请使用文本格式，禁止公式或错误值"));
                empty = false;
                continue;
            }
            String value = cell.getText().strip();
            if (!value.isEmpty()) {
                values[col] = value;
                empty = false;
            }
        }
        if (empty) {
            return null;
        }
        var input = new CreateUserBO();
        input.setUsername(values[0]);
        input.setRealName(values[1]);
        input.setUserType(values[2]);
        input.setCollege(values[3]);
        if (values[4] != null || values[5] != null || values[6] != null) {
            var student = new CreateUserBO.StudentProfileInput();
            student.setMajor(values[4]);
            student.setGrade(values[5]);
            student.setClassName(values[6]);
            input.setStudentProfile(student);
        }
        if (values[7] != null) {
            var teacher = new CreateUserBO.TeacherProfileInput();
            teacher.setProfessionalTitle(values[7]);
            input.setTeacherProfile(teacher);
        }
        return new Entry(row.getRowNum(), input);
    }

    private static ServiceException invalid(String message) {
        return new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, message);
    }
}
