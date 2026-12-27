package cn.learnloop.system.ai.indexing.parser;

import org.apache.commons.compress.archivers.zip.GeneralPurposeBit;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.ErrorHandler;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * OOXML 容器（DOCX/PPTX）解析前的内存安全预检：不解压到磁盘，不执行宏，不访问外部链接。
 * 校验魔数、条目数、累计解压量、重复/穿越路径、加密条目、宏/嵌入对象与外链关系。
 */
final class ZipPackageGuard {

    private static final int MAX_INSPECTED_MANIFEST_BYTES = 4 * 1024 * 1024;
    private static final Pattern XML_DECLARATION_ENCODING = Pattern.compile(
            "encoding\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern ALLOWED_PRINTER_SETTINGS_PART = Pattern.compile(
            "^(?:word|ppt|xl)/printersettings/printersettings[0-9]+\\.bin$");
    private static final byte[] OLE_MAGIC = {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0,
            (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1};

    static {
        // 全局一次性设置 POI 的 ZIP 防护阈值；进入 POI 前仍会由本类完成独立预检。
        ZipSecureFile.setMinInflateRatio(0.01);
        ZipSecureFile.setMaxEntrySize(ParseLimits.DEFAULT_MAX_OFFICE_UNCOMPRESSED_BYTES);
        ZipSecureFile.setMaxTextSize(ParseLimits.DEFAULT_MAX_EXTRACTED_CHARS);
    }

    private ZipPackageGuard() {
    }

    static void validate(byte[] bytes, List<String> requiredEntries, ParseContext context) {
        if (bytes == null || bytes.length < 4) {
            throw ParserSupport.failure(ParseFailureCode.FORMAT_MISMATCH, "文件不是有效的 OOXML 文档");
        }
        if (startsWith(bytes, OLE_MAGIC)) {
            throw ParserSupport.failure(ParseFailureCode.ENCRYPTED, "文档已加密或不是受支持的 OOXML 格式");
        }
        if (!(bytes[0] == 'P' && bytes[1] == 'K' && bytes[2] == 3 && bytes[3] == 4)) {
            throw ParserSupport.failure(ParseFailureCode.FORMAT_MISMATCH, "文件不是有效的 OOXML 文档");
        }

        ParseLimits limits = context.limits();
        Set<String> names = new HashSet<>();
        int entryCount = 0;
        long totalUncompressed = 0;

        try (ZipFile zip = ZipFile.builder().setByteArray(bytes).get()) {
            Enumeration<ZipArchiveEntry> entries = zip.getEntries();
            while (entries.hasMoreElements()) {
                ZipArchiveEntry entry = entries.nextElement();
                context.checkDeadline();
                entryCount++;
                if (entryCount > limits.maxOfficeEntries()) {
                    throw ParserSupport.failure(ParseFailureCode.LIMIT_EXCEEDED, "文档压缩包条目数超过上限");
                }
                String name = entry.getName();
                validateEntryName(name);
                String lower = name.toLowerCase(Locale.ROOT);
                if (!names.add(lower)) {
                    throw ParserSupport.failure(ParseFailureCode.MALICIOUS_PACKAGE, "文档压缩包包含重复条目");
                }
                GeneralPurposeBit generalPurposeBit = entry.getGeneralPurposeBit();
                if (generalPurposeBit != null && generalPurposeBit.usesEncryption()) {
                    throw ParserSupport.failure(ParseFailureCode.MALICIOUS_PACKAGE, "文档压缩包包含加密条目");
                }
                // 宏/VBA/OLE/嵌入对象/外部链接名称规则优先于打印设置白名单；
                // 仅精确放行三端的 printerSettingsN.bin，其他 .bin 一律拒绝。
                if (isForbiddenActiveContentPart(lower)) {
                    throw ParserSupport.failure(ParseFailureCode.MALICIOUS_PACKAGE,
                            "文档包含宏、嵌入对象或外部链接，暂不支持解析");
                }
                if (isPrinterSettingsPath(lower) && !isAllowedPrinterSettingsPart(lower)) {
                    throw ParserSupport.failure(ParseFailureCode.MALICIOUS_PACKAGE,
                            "文档包含宏、嵌入对象或外部链接，暂不支持解析");
                }
                if (lower.endsWith(".bin") && !isAllowedPrinterSettingsPart(lower)) {
                    throw ParserSupport.failure(ParseFailureCode.MALICIOUS_PACKAGE,
                            "文档包含宏、嵌入对象或外部链接，暂不支持解析");
                }
                boolean inspectManifest = lower.endsWith(".rels")
                        || "[content_types].xml".equals(lower);
                ByteArrayOutputStream manifest = inspectManifest ? new ByteArrayOutputStream() : null;
                try (InputStream in = zip.getInputStream(entry)) {
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        context.checkDeadline();
                        totalUncompressed += read;
                        if (totalUncompressed > limits.maxOfficeUncompressedBytes()) {
                            throw ParserSupport.failure(ParseFailureCode.LIMIT_EXCEEDED,
                                    "文档解压后的累计体积超过安全上限");
                        }
                        if (manifest != null) {
                            if (manifest.size() + (long) read > MAX_INSPECTED_MANIFEST_BYTES) {
                                throw ParserSupport.failure(ParseFailureCode.MALICIOUS_PACKAGE,
                                        "文档关系或内容类型清单异常");
                            }
                            manifest.write(buffer, 0, read);
                        }
                    }
                }
                if (manifest != null) {
                    validateManifest(manifest.toByteArray(), "[content_types].xml".equals(lower));
                }
            }
        } catch (MaterialParseException ex) {
            throw ex;
        } catch (IOException | RuntimeException ex) {
            throw ParserSupport.failure(ParseFailureCode.CORRUPTED, "文档压缩结构损坏或无法读取");
        }

        for (String required : requiredEntries) {
            if (!names.contains(required.toLowerCase(Locale.ROOT))) {
                throw ParserSupport.failure(ParseFailureCode.CORRUPTED, "文档缺少必需的结构部件");
            }
        }
    }

    private static boolean isForbiddenActiveContentPart(String lowerName) {
        return lowerName.contains("vbaproject") || lowerName.contains("vbadata")
                || lowerName.contains("activex") || lowerName.contains("embeddings/")
                || lowerName.contains("externallinks/") || lowerName.contains("oleobject");
    }

    private static boolean isPrinterSettingsPath(String lowerName) {
        return lowerName.startsWith("word/printersettings/")
                || lowerName.startsWith("ppt/printersettings/")
                || lowerName.startsWith("xl/printersettings/");
    }

    private static boolean isAllowedPrinterSettingsPart(String lowerName) {
        return ALLOWED_PRINTER_SETTINGS_PART.matcher(lowerName).matches();
    }

    private static void validateManifest(byte[] bytes, boolean contentTypes) {
        if (bytes == null || bytes.length == 0) {
            return;
        }
        String xml = decodeManifest(bytes);
        if (xml.toLowerCase(Locale.ROOT).contains("<!doctype")) {
            throw ParserSupport.failure(ParseFailureCode.MALICIOUS_PACKAGE,
                    "文档清单包含不允许的 DOCTYPE 声明");
        }
        Document document = parseManifestXml(xml);
        NodeList elements = document.getElementsByTagName("*");
        for (int i = 0; i < elements.getLength(); i++) {
            Node node = elements.item(i);
            if (!(node instanceof Element element)) {
                continue;
            }
            String targetMode = attributeValueIgnoreCase(element, "TargetMode");
            if (!targetMode.isEmpty() && "external".equalsIgnoreCase(targetMode.strip())) {
                throw ParserSupport.failure(ParseFailureCode.MALICIOUS_PACKAGE,
                        "文档包含外部链接关系，暂不支持解析");
            }
            if (contentTypes) {
                String contentType = attributeValueIgnoreCase(element, "ContentType")
                        .toLowerCase(Locale.ROOT);
                if (contentType.contains("macroenabled") || contentType.contains("vbaproject")) {
                    throw ParserSupport.failure(ParseFailureCode.MALICIOUS_PACKAGE,
                            "文档包含宏内容，暂不支持解析");
                }
            }
        }
    }

    private static Document parseManifestXml(String xml) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            try {
                factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            } catch (IllegalArgumentException ignored) {
                // 部分解析器实现不支持该属性；已通过 SAX 特性与 EntityResolver 禁用外部实体
            }
            try {
                factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            } catch (IllegalArgumentException ignored) {
                // 同上
            }
            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setEntityResolver((publicId, systemId) -> {
                throw new SAXException("外部实体不允许");
            });
            builder.setErrorHandler(new ErrorHandler() {
                @Override
                public void warning(SAXParseException exception) {
                    // 忽略告警，仅阻止解析错误
                }

                @Override
                public void error(SAXParseException exception) throws SAXException {
                    throw exception;
                }

                @Override
                public void fatalError(SAXParseException exception) throws SAXException {
                    throw exception;
                }
            });
            return builder.parse(new InputSource(new StringReader(xml)));
        } catch (ParserConfigurationException | SAXException | IOException ex) {
            throw ParserSupport.failure(ParseFailureCode.CORRUPTED, "文档清单损坏或无法解析");
        }
    }

    private static String attributeValueIgnoreCase(Element element, String name) {
        NamedNodeMap attributes = element.getAttributes();
        if (attributes == null) {
            return "";
        }
        for (int i = 0; i < attributes.getLength(); i++) {
            Node attribute = attributes.item(i);
            String localName = attribute.getLocalName() != null
                    ? attribute.getLocalName() : attribute.getNodeName();
            if (name.equalsIgnoreCase(localName)) {
                String value = attribute.getNodeValue();
                return value == null ? "" : value;
            }
        }
        return "";
    }

    private static String decodeManifest(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return "";
        }
        Charset charset;
        int offset = 0;
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB
                && (bytes[2] & 0xFF) == 0xBF) {
            charset = StandardCharsets.UTF_8;
            offset = 3;
        } else if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xFE) {
            charset = StandardCharsets.UTF_16LE;
            offset = 2;
        } else if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFE && (bytes[1] & 0xFF) == 0xFF) {
            charset = StandardCharsets.UTF_16BE;
            offset = 2;
        } else {
            charset = detectUtf16WithoutBom(bytes);
            if (charset == null) {
                if (containsZeroByte(bytes)) {
                    throw ParserSupport.failure(ParseFailureCode.MALICIOUS_PACKAGE, "文档清单编码异常");
                }
                charset = declaredXmlEncoding(bytes);
                if (charset == null) {
                    charset = StandardCharsets.UTF_8;
                }
            }
        }
        CharsetDecoder decoder = charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        String text;
        try {
            text = decoder.decode(ByteBuffer.wrap(bytes, offset, bytes.length - offset)).toString();
        } catch (CharacterCodingException ex) {
            throw ParserSupport.failure(ParseFailureCode.MALICIOUS_PACKAGE, "文档清单编码异常");
        }
        if (text.indexOf('\0') >= 0) {
            throw ParserSupport.failure(ParseFailureCode.MALICIOUS_PACKAGE, "文档清单编码异常");
        }
        return text;
    }

    /**
     * 无 BOM 的 UTF-16 XML 清单必须从 XML 标记起始字符 '&lt;'（可前导 XML 空白）识别，
     * 不依赖 ASCII 字符占比，避免非 ASCII 为主的中文清单被误按 UTF-8 解码。
     */
    private static Charset detectUtf16WithoutBom(byte[] bytes) {
        if (bytes.length < 4 || bytes.length % 2 != 0) {
            return null;
        }
        boolean lePossible = true;
        boolean bePossible = true;
        for (int offset = 0; offset + 1 < bytes.length && (lePossible || bePossible); offset += 2) {
            int le = (bytes[offset] & 0xFF) | ((bytes[offset + 1] & 0xFF) << 8);
            int be = ((bytes[offset] & 0xFF) << 8) | (bytes[offset + 1] & 0xFF);
            if (lePossible) {
                if (le == '<') {
                    return StandardCharsets.UTF_16LE;
                }
                if (!isXmlWhitespace(le)) {
                    lePossible = false;
                }
            }
            if (bePossible) {
                if (be == '<') {
                    return StandardCharsets.UTF_16BE;
                }
                if (!isXmlWhitespace(be)) {
                    bePossible = false;
                }
            }
        }
        return null;
    }

    private static boolean isXmlWhitespace(int c) {
        return c == 0x20 || c == 0x09 || c == 0x0A || c == 0x0D;
    }

    private static boolean containsZeroByte(byte[] bytes) {
        for (byte value : bytes) {
            if (value == 0) {
                return true;
            }
        }
        return false;
    }

    private static Charset declaredXmlEncoding(byte[] bytes) {
        int length = Math.min(bytes.length, 256);
        String head = new String(bytes, 0, length, StandardCharsets.ISO_8859_1);
        Matcher matcher = XML_DECLARATION_ENCODING.matcher(head);
        if (!matcher.find()) {
            return null;
        }
        try {
            Charset charset = Charset.forName(matcher.group(1));
            String canonical = charset.name().toUpperCase(Locale.ROOT);
            if (canonical.startsWith("UTF-16") || canonical.startsWith("UTF-32")) {
                throw ParserSupport.failure(ParseFailureCode.MALICIOUS_PACKAGE, "文档清单编码声明与内容不符");
            }
            return charset;
        } catch (MaterialParseException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw ParserSupport.failure(ParseFailureCode.MALICIOUS_PACKAGE, "文档清单声明的编码无效");
        }
    }

    private static void validateEntryName(String name) {
        if (name == null || name.isEmpty() || name.startsWith("/") || name.startsWith("\\")
                || name.contains("\\") || name.contains(":")) {
            throw ParserSupport.failure(ParseFailureCode.MALICIOUS_PACKAGE, "文档压缩包包含非法路径");
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                throw ParserSupport.failure(ParseFailureCode.MALICIOUS_PACKAGE, "文档压缩包包含非法路径");
            }
        }
        String[] segments = name.split("/");
        for (String segment : segments) {
            if ("..".equals(segment)) {
                throw ParserSupport.failure(ParseFailureCode.MALICIOUS_PACKAGE, "文档压缩包包含非法路径");
            }
        }
    }

    private static boolean startsWith(byte[] bytes, byte[] prefix) {
        if (bytes.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (bytes[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }
}
