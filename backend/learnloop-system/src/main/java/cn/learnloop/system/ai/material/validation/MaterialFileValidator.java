package cn.learnloop.system.ai.material.validation;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.MaterialErrorCodeConstants;
import cn.learnloop.system.ai.material.domain.enums.MaterialFileFormat;
import org.springframework.stereotype.Component;

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 上传原件格式与真实容器校验：PDF 头/尾、TXT/MD 文本检查、PPTX/DOCX zip 主部件与宏拒绝。
 * <p>全部结构读取使用 JDK {@link ZipFile} 与禁用 DTD/外部实体的 StAX，不引入新依赖。</p>
 */
@Component
public class MaterialFileValidator {

    private static final int MAX_ENTRIES = 4000;
    private static final long MAX_SINGLE_ENTRY_UNCOMPRESSED = 64L * 1024 * 1024;
    private static final long MAX_TOTAL_UNCOMPRESSED = 256L * 1024 * 1024;
    private static final long MAX_XML_ENTRY_BYTES = 16L * 1024 * 1024;
    private static final int MAX_FILE_NAME_LENGTH = 255;

    private static final String CONTENT_TYPES = "[Content_Types].xml";

    /**
     * 清洗用户原始文件名：仅保留最后一段（剥离路径）、移除控制字符并限制长度；非法时拒绝。
     */
    public String sanitizeFileName(String raw) {
        if (raw == null) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILENAME_INVALID);
        }
        String normalized = raw.replace('\\', '/');
        int slash = normalized.lastIndexOf('/');
        String base = slash >= 0 ? normalized.substring(slash + 1) : normalized;
        StringBuilder sb = new StringBuilder(base.length());
        for (int i = 0; i < base.length(); i++) {
            char c = base.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                continue;
            }
            sb.append(c);
        }
        String cleaned = sb.toString().strip();
        if (cleaned.isEmpty() || cleaned.equals(".") || cleaned.equals("..") || cleaned.length() > MAX_FILE_NAME_LENGTH) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILENAME_INVALID);
        }
        return cleaned;
    }

    public MaterialFileFormat detectFormat(String sanitizedFileName) {
        MaterialFileFormat format = MaterialFileFormat.fromFileName(sanitizedFileName);
        if (format == null) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FORMAT_UNSUPPORTED);
        }
        return format;
    }

    /**
     * 校验暂存文件真实内容。文件损坏/伪装扩展名返回 {@code MATERIAL_FILE_INVALID}，宏文档返回 {@code MATERIAL_MACRO_NOT_ALLOWED}。
     */
    public void validateContent(Path path, MaterialFileFormat format) {
        if (path == null || format == null) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID);
        }
        try {
            if (Files.size(path) <= 0) {
                throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_EMPTY);
            }
            switch (format) {
                case PDF -> validatePdf(path);
                case TXT, MD -> validateText(path);
                case PPTX -> validateOoxml(path, MaterialFileFormat.PPTX);
                case DOCX -> validateOoxml(path, MaterialFileFormat.DOCX);
                default -> throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FORMAT_UNSUPPORTED);
            }
        } catch (ServiceException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID);
        }
    }

    private void validatePdf(Path path) throws IOException {
        long size = Files.size(path);
        if (size < 16) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID);
        }
        byte[] head = new byte[5];
        try (InputStream in = Files.newInputStream(path)) {
            if (in.readNBytes(head, 0, 5) != 5) {
                throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID);
            }
        }
        if (!"%PDF-".equals(new String(head, StandardCharsets.US_ASCII))) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID);
        }
        int tailLen = (int) Math.min(size, 2048L);
        byte[] tail = new byte[tailLen];
        try (RandomAccessFile raf = new RandomAccessFile(path.toFile(), "r")) {
            raf.seek(size - tailLen);
            raf.readFully(tail);
        }
        String tailText = new String(tail, StandardCharsets.ISO_8859_1);
        if (!tailText.contains("%%EOF")) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID);
        }
    }

    private void validateText(Path path) throws IOException {
        boolean hasVisible = false;
        byte[] buffer = new byte[64 * 1024];
        try (InputStream in = Files.newInputStream(path)) {
            int n;
            while ((n = in.read(buffer)) != -1) {
                for (int i = 0; i < n; i++) {
                    int b = buffer[i] & 0xFF;
                    if (b == 0) {
                        throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID);
                    }
                    if (b != ' ' && b != '\t' && b != '\r' && b != '\n' && b != '\f' && b != 0x0B) {
                        hasVisible = true;
                    }
                }
            }
        }
        if (!hasVisible) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_EMPTY);
        }
    }

    private void validateOoxml(Path path, MaterialFileFormat format) throws IOException {
        try (ZipFile zip = new ZipFile(path.toFile())) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            int count = 0;
            long totalUncompressed = 0;
            Set<String> names = new HashSet<>();
            boolean hasContentTypes = false;
            boolean hasMainPart = false;
            String mainPart = format == MaterialFileFormat.PPTX ? "ppt/presentation.xml" : "word/document.xml";
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                count++;
                if (count > MAX_ENTRIES) {
                    throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID);
                }
                String name = entry.getName();
                validateZipEntryName(name);
                names.add(name);
                String lower = name.toLowerCase(Locale.ROOT);
                if (lower.equals("vbaproject.bin") || lower.endsWith("/vbaproject.bin")) {
                    throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_MACRO_NOT_ALLOWED);
                }
                if (entry.isDirectory()) {
                    continue;
                }
                long size = entry.getSize();
                if (size < 0 || size > MAX_SINGLE_ENTRY_UNCOMPRESSED) {
                    throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID);
                }
                totalUncompressed += size;
                if (totalUncompressed > MAX_TOTAL_UNCOMPRESSED) {
                    throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID);
                }
                if (name.equals(CONTENT_TYPES)) {
                    hasContentTypes = true;
                }
                if (name.equals(mainPart)) {
                    hasMainPart = true;
                }
            }
            if (!hasContentTypes || !hasMainPart) {
                throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID);
            }
            validateContentTypes(zip, names);
            validateRootElement(zip, mainPart, format == MaterialFileFormat.PPTX ? "presentation" : "document");
        } catch (ServiceException ex) {
            throw ex;
        } catch (IOException | XMLStreamException ex) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID);
        }
    }

    private void validateZipEntryName(String name) {
        if (name == null || name.isEmpty() || name.length() > 512 || name.startsWith("/") || name.contains("\\") || name.indexOf('\0') >= 0) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID);
        }
        String[] segments = name.split("/", -1);
        for (int i = 0; i < segments.length; i++) {
            String segment = segments[i];
            if (segment.equals("..")) {
                throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID);
            }
            if (segment.isEmpty() && i != segments.length - 1) {
                throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID);
            }
        }
    }

    private void validateContentTypes(ZipFile zip, Set<String> names) throws IOException, XMLStreamException {
        ZipEntry entry = zip.getEntry(CONTENT_TYPES);
        if (entry == null || entry.getSize() > MAX_XML_ENTRY_BYTES) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID);
        }
        try (InputStream in = zip.getInputStream(entry)) {
            XMLStreamReader reader = SecureXml.newFactory().createXMLStreamReader(in);
            try {
                boolean rootSeen = false;
                while (reader.hasNext()) {
                    int event = reader.next();
                    if (event == XMLStreamConstants.START_ELEMENT) {
                        String local = reader.getLocalName();
                        if (!rootSeen) {
                            rootSeen = true;
                            if (!"Types".equals(local)) {
                                throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID);
                            }
                        }
                        for (int i = 0; i < reader.getAttributeCount(); i++) {
                            String attrLocal = reader.getAttributeLocalName(i);
                            if ("ContentType".equals(attrLocal)) {
                                String value = reader.getAttributeValue(i);
                                if (value != null) {
                                    String lower = value.toLowerCase(Locale.ROOT);
                                    if (lower.contains("macroenabled") || lower.contains("vbaproject")
                                            || lower.contains("vbadata")) {
                                        throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_MACRO_NOT_ALLOWED);
                                    }
                                }
                            }
                        }
                    }
                }
                if (!rootSeen) {
                    throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID);
                }
            } finally {
                reader.close();
            }
        }
    }

    private void validateRootElement(ZipFile zip, String partName, String expectedRoot) throws IOException, XMLStreamException {
        ZipEntry entry = zip.getEntry(partName);
        if (entry == null || entry.getSize() > MAX_XML_ENTRY_BYTES) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID);
        }
        try (InputStream in = zip.getInputStream(entry)) {
            XMLStreamReader reader = SecureXml.newFactory().createXMLStreamReader(in);
            try {
                boolean rootSeen = false;
                while (reader.hasNext()) {
                    int event = reader.next();
                    if (event == XMLStreamConstants.START_ELEMENT) {
                        if (!expectedRoot.equals(reader.getLocalName())) {
                            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID);
                        }
                        rootSeen = true;
                        break;
                    }
                }
                if (!rootSeen) {
                    throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID);
                }
            } finally {
                reader.close();
            }
        }
    }
}
