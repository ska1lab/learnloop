package cn.learnloop.system.ai.material.validation;

import cn.learnloop.common.exception.ErrorCode;
import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.MaterialErrorCodeConstants;
import cn.learnloop.system.ai.material.domain.enums.MaterialFileFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MaterialFileValidatorTest {

    private final MaterialFileValidator validator = new MaterialFileValidator();

    @TempDir
    Path tempDir;

    @Test
    void sanitizeFileNameStripsPathsControlsAndWhitespace() {
        assertEquals("report.pdf", validator.sanitizeFileName("C:\\Users\\teacher\\report.pdf"));
        assertEquals("报告.pdf", validator.sanitizeFileName("../../报告.pdf"));
        assertEquals("ab.pdf", validator.sanitizeFileName("a\u0000b.pdf"));
        assertEquals("trim.pdf", validator.sanitizeFileName("  trim.pdf  "));
        assertEquals("literal..pdf", validator.sanitizeFileName("literal..pdf"));
    }

    @Test
    void sanitizeFileNameRejectsInvalidNames() {
        assertCode(MaterialErrorCodeConstants.MATERIAL_FILENAME_INVALID, () -> validator.sanitizeFileName(null));
        assertCode(MaterialErrorCodeConstants.MATERIAL_FILENAME_INVALID, () -> validator.sanitizeFileName("  "));
        assertCode(MaterialErrorCodeConstants.MATERIAL_FILENAME_INVALID, () -> validator.sanitizeFileName("../"));
        assertCode(MaterialErrorCodeConstants.MATERIAL_FILENAME_INVALID, () -> validator.sanitizeFileName(".."));
        assertCode(MaterialErrorCodeConstants.MATERIAL_FILENAME_INVALID, () -> validator.sanitizeFileName("文件夹/"));
        assertCode(MaterialErrorCodeConstants.MATERIAL_FILENAME_INVALID,
                () -> validator.sanitizeFileName("a".repeat(252) + ".pdf"));
    }

    @Test
    void detectFormatUsesSanitizedExtensionOnly() {
        assertEquals(MaterialFileFormat.PDF, validator.detectFormat("a.PDF"));
        assertEquals(MaterialFileFormat.PPTX, validator.detectFormat("a.pptx"));
        assertEquals(MaterialFileFormat.DOCX, validator.detectFormat("a.docx"));
        assertEquals(MaterialFileFormat.TXT, validator.detectFormat("a.txt"));
        assertEquals(MaterialFileFormat.MD, validator.detectFormat("a.md"));
        assertEquals(MaterialFileFormat.MD, validator.detectFormat("a.markdown"));
        assertCode(MaterialErrorCodeConstants.MATERIAL_FORMAT_UNSUPPORTED, () -> validator.detectFormat("a.exe"));
        assertCode(MaterialErrorCodeConstants.MATERIAL_FORMAT_UNSUPPORTED, () -> validator.detectFormat("noext"));
        assertCode(MaterialErrorCodeConstants.MATERIAL_FORMAT_UNSUPPORTED, () -> validator.detectFormat("a.pdf.exe"));
    }

    @Test
    void pdfValidationRequiresHeaderAndEof() throws IOException {
        Path ok = write("ok.pdf", ("%PDF-1.7\n" + "x".repeat(32) + "\n%%EOF\n").getBytes(StandardCharsets.ISO_8859_1));
        assertDoesNotThrow(() -> validator.validateContent(ok, MaterialFileFormat.PDF));

        Path badHeader = write("bad.pdf", ("NotPDF\n" + "x".repeat(32) + "%%EOF").getBytes(StandardCharsets.ISO_8859_1));
        assertCode(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID,
                () -> validator.validateContent(badHeader, MaterialFileFormat.PDF));

        Path noEof = write("noeof.pdf", ("%PDF-1.7\n" + "x".repeat(64)).getBytes(StandardCharsets.ISO_8859_1));
        assertCode(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID,
                () -> validator.validateContent(noEof, MaterialFileFormat.PDF));

        Path tooShort = write("short.pdf", "%PDF-".getBytes(StandardCharsets.ISO_8859_1));
        assertCode(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID,
                () -> validator.validateContent(tooShort, MaterialFileFormat.PDF));
    }

    @Test
    void textValidationRejectsEmptyBinaryAndWhitespace() throws IOException {
        Path ok = write("ok.txt", "课程资料\nline two".getBytes(StandardCharsets.UTF_8));
        assertDoesNotThrow(() -> validator.validateContent(ok, MaterialFileFormat.TXT));
        assertDoesNotThrow(() -> validator.validateContent(ok, MaterialFileFormat.MD));

        Path empty = write("empty.md", new byte[0]);
        assertCode(MaterialErrorCodeConstants.MATERIAL_FILE_EMPTY,
                () -> validator.validateContent(empty, MaterialFileFormat.MD));

        Path blank = write("blank.txt", " \r\n\t".getBytes(StandardCharsets.UTF_8));
        assertCode(MaterialErrorCodeConstants.MATERIAL_FILE_EMPTY,
                () -> validator.validateContent(blank, MaterialFileFormat.TXT));

        Path nul = write("nul.txt", new byte[]{'a', 0, 'b'});
        assertCode(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID,
                () -> validator.validateContent(nul, MaterialFileFormat.TXT));
    }

    @Test
    void validPptxAndDocxPass() throws IOException {
        Path pptx = writeZip("ok.pptx", pptxEntries());
        assertDoesNotThrow(() -> validator.validateContent(pptx, MaterialFileFormat.PPTX));
        assertCode(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID,
                () -> validator.validateContent(pptx, MaterialFileFormat.DOCX));

        Path docx = writeZip("ok.docx", docxEntries());
        assertDoesNotThrow(() -> validator.validateContent(docx, MaterialFileFormat.DOCX));
        assertCode(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID,
                () -> validator.validateContent(docx, MaterialFileFormat.PPTX));
    }

    @Test
    void macroAndVbaContentRejected() throws IOException {
        Map<String, String> macroPart = pptxEntries();
        macroPart.put("ppt/vbaProject.bin", "binary");
        Path macro1 = writeZip("macro1.pptx", macroPart);
        assertCode(MaterialErrorCodeConstants.MATERIAL_MACRO_NOT_ALLOWED,
                () -> validator.validateContent(macro1, MaterialFileFormat.PPTX));

        Map<String, String> macroType = docxEntries();
        macroType.put("[Content_Types].xml", typesXml()
                .replace("application/xml", "application/vnd.ms-word.document.macroEnabled.main+xml"));
        Path macro2 = writeZip("macro2.docx", macroType);
        assertCode(MaterialErrorCodeConstants.MATERIAL_MACRO_NOT_ALLOWED,
                () -> validator.validateContent(macro2, MaterialFileFormat.DOCX));
    }

    @Test
    void invalidZipStructureRejected() throws IOException {
        Map<String, String> traversal = pptxEntries();
        traversal.put("../evil.xml", "<x/>");
        Path traversalZip = writeZip("traversal.pptx", traversal);
        assertCode(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID,
                () -> validator.validateContent(traversalZip, MaterialFileFormat.PPTX));

        Map<String, String> noTypes = pptxEntries();
        noTypes.remove("[Content_Types].xml");
        Path noTypesZip = writeZip("notypes.pptx", noTypes);
        assertCode(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID,
                () -> validator.validateContent(noTypesZip, MaterialFileFormat.PPTX));

        Map<String, String> badRoot = pptxEntries();
        badRoot.put("ppt/presentation.xml", "<wrong/>");
        Path badRootZip = writeZip("badroot.pptx", badRoot);
        assertCode(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID,
                () -> validator.validateContent(badRootZip, MaterialFileFormat.PPTX));

        Path notZip = write("fake.pptx", "plain text pretending to be pptx".getBytes(StandardCharsets.UTF_8));
        assertCode(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID,
                () -> validator.validateContent(notZip, MaterialFileFormat.PPTX));
    }

    @Test
    void dtdIsDisabledAndExternalEntityIsNotResolved() throws IOException {
        Map<String, String> xxe = pptxEntries();
        xxe.put("ppt/presentation.xml",
                "<?xml version=\"1.0\"?><!DOCTYPE presentation [<!ENTITY xxe SYSTEM \"file:///nonexistent-learnloop-xxe-probe\">]>"
                        + "<p:presentation xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\">&xxe;</p:presentation>");
        Path xxeZip = writeZip("xxe.pptx", xxe);
        // 若外部实体解析未禁用，解析器会尝试读取不存在的外部文件并抛出 IO/XML 错误；安全配置下直接忽略 DTD。
        assertDoesNotThrow(() -> validator.validateContent(xxeZip, MaterialFileFormat.PPTX));
    }

    @Test
    void nullInputsRejected() {
        assertCode(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID, () -> validator.validateContent(null, MaterialFileFormat.PDF));
        assertCode(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID,
                () -> validator.validateContent(tempDir.resolve("whatever.pdf"), null));
        assertTrue(Files.notExists(tempDir.resolve("whatever.pdf")));
    }

    private static Map<String, String> pptxEntries() {
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("[Content_Types].xml", typesXml());
        entries.put("ppt/presentation.xml",
                "<p:presentation xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\"/>");
        return entries;
    }

    private static Map<String, String> docxEntries() {
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("[Content_Types].xml", typesXml());
        entries.put("word/document.xml",
                "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"/>");
        return entries;
    }

    private static String typesXml() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"xml\" ContentType=\"application/xml\"/></Types>";
    }

    private Path write(String name, byte[] content) throws IOException {
        Path path = tempDir.resolve(name);
        Files.write(path, content);
        return path;
    }

    private Path writeZip(String name, Map<String, String> entries) throws IOException {
        Path path = tempDir.resolve(name);
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(path))) {
            for (Map.Entry<String, String> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return path;
    }

    private static void assertCode(ErrorCode expected, Runnable action) {
        ServiceException ex = assertThrows(ServiceException.class, action::run);
        assertEquals(expected.code(), ex.getCode());
    }
}
