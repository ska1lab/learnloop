package cn.learnloop.system.ai.indexing.parser;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * PDF 解析器：使用 PDFBox 按物理页提取文本，保留原始页号与空白/扫描页覆盖信息。
 * 不做 OCR；全文无有效文字、加密或损坏文档明确失败。
 */
final class PdfMaterialParser implements FormatParser {

    private static final byte[] PDF_MAGIC = "%PDF-".getBytes(StandardCharsets.US_ASCII);

    @Override
    public ParseDraft parse(byte[] content, ParseContext context) {
        if (!hasPdfHeader(content)) {
            throw ParserSupport.failure(ParseFailureCode.FORMAT_MISMATCH, "文件不是有效的 PDF 文档");
        }
        ParseDraft draft = new ParseDraft();
        try (PDDocument document = Loader.loadPDF(content)) {
            if (document.isEncrypted()) {
                throw ParserSupport.failure(ParseFailureCode.ENCRYPTED, "文档已加密，暂不支持解析");
            }
            int pageCount = document.getNumberOfPages();
            if (pageCount <= 0) {
                throw ParserSupport.failure(ParseFailureCode.NO_EXTRACTABLE_TEXT, "文档没有可提取的文字");
            }
            if (pageCount > context.limits().maxPdfPages()) {
                throw ParserSupport.failure(ParseFailureCode.LIMIT_EXCEEDED, "PDF 页数超过上限");
            }
            List<Integer> emptyPages = new ArrayList<>();
            int pagesWithText = 0;
            for (int page = 1; page <= pageCount; page++) {
                context.checkDeadline();
                String extracted = extractPage(document, page);
                String normalized = ParserSupport.normalizeExtracted(extracted);
                String text = normalized.strip();
                SourceLocation location = SourceLocation.page(page);
                String display = "第 " + page + " 页";
                if (text.isEmpty()) {
                    emptyPages.add(page);
                    draft.addUnit(context, UnitKind.PAGE, display, location, List.of(), "");
                } else {
                    pagesWithText++;
                    UnitBuilder builder = new UnitBuilder();
                    builder.addText(BlockType.PLAIN_TEXT, text, null, null);
                    draft.addUnit(context, UnitKind.PAGE, display, location, builder);
                }
            }
            if (pagesWithText == 0) {
                throw ParserSupport.failure(ParseFailureCode.NO_EXTRACTABLE_TEXT,
                        "文档没有可提取的文字，可能是纯扫描件或空白文档");
            }
            draft.coverage = new CoverageReport(pageCount, pagesWithText, emptyPages);
            if (!emptyPages.isEmpty()) {
                draft.addWarning(ParseWarningCode.PDF_PARTIAL_TEXT_COVERAGE,
                        "部分页面未提取到文字，覆盖不完整，原页号已保留");
            }
            return draft;
        } catch (InvalidPasswordException ex) {
            throw ParserSupport.failure(ParseFailureCode.ENCRYPTED, "文档已加密，暂不支持解析");
        } catch (IOException ex) {
            throw ParserSupport.failure(ParseFailureCode.CORRUPTED, "PDF 文档损坏或无法读取");
        } catch (RuntimeException ex) {
            if (ex instanceof MaterialParseException materialParseException) {
                throw materialParseException;
            }
            throw ParserSupport.failure(ParseFailureCode.CORRUPTED, "PDF 文档损坏或无法解析");
        }
    }

    private static String extractPage(PDDocument document, int page) throws IOException {
        PDFTextStripper stripper = new PDFTextStripper();
        stripper.setSortByPosition(true);
        stripper.setStartPage(page);
        stripper.setEndPage(page);
        return stripper.getText(document);
    }

    private static boolean hasPdfHeader(byte[] bytes) {
        int limit = Math.min(bytes.length - PDF_MAGIC.length, 1024);
        for (int offset = 0; offset <= limit; offset++) {
            boolean match = true;
            for (int i = 0; i < PDF_MAGIC.length; i++) {
                if (bytes[offset + i] != PDF_MAGIC[i]) {
                    match = false;
                    break;
                }
            }
            if (match) {
                return true;
            }
        }
        return false;
    }
}
