package cn.learnloop.system.ai.material.validation;

import cn.learnloop.system.ai.material.domain.enums.MaterialHiddenContentStatus;
import org.springframework.stereotype.Component;

import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * PPTX 隐藏内容只读检测器：识别 {@code show="0"} 隐藏幻灯片与演讲者备注正文。
 * <p>只读包结构与 StAX 事件流，不保留、不记录备注原文。任何 zip/关系/XML 异常或超安全限额
 * 均返回 {@link MaterialHiddenContentStatus#INDETERMINATE}（失败关闭）。</p>
 */
@Component
public class PptxHiddenContentInspector {

    private static final String P_NS = "http://schemas.openxmlformats.org/presentationml/2006/main";
    private static final String R_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";

    private static final int MAX_ENTRIES = 4000;
    private static final long MAX_XML_ENTRY_BYTES = 16L * 1024 * 1024;
    private static final long MAX_TOTAL_PARSED_BYTES = 64L * 1024 * 1024;
    private static final int MAX_SLIDES = 2000;
    private static final int MAX_RELATIONSHIPS = 5000;
    private static final int MAX_NOTES_PARTS = 2000;

    private static final Set<String> IGNORED_NOTES_PLACEHOLDERS = Set.of("sldimg", "sldnum", "hdr", "ftr", "dt");

    public record InspectResult(MaterialHiddenContentStatus status, boolean hiddenSlides, boolean speakerNotes) {

        public static InspectResult indeterminate() {
            return new InspectResult(MaterialHiddenContentStatus.INDETERMINATE, false, false);
        }

        public static InspectResult of(boolean hiddenSlides, boolean speakerNotes) {
            MaterialHiddenContentStatus status = (hiddenSlides || speakerNotes)
                    ? MaterialHiddenContentStatus.HIDDEN_DETECTED
                    : MaterialHiddenContentStatus.CLEAR;
            return new InspectResult(status, hiddenSlides, speakerNotes);
        }
    }

    private static final class Indeterminate extends RuntimeException {
        Indeterminate() {
            super(null, null, false, false);
        }
    }

    private record Relationship(String id, String type, String target, String targetMode) {
    }

    private static final class ParseBudget {
        private long parsedBytes;

        void consume(long bytes) {
            if (bytes < 0 || bytes > MAX_XML_ENTRY_BYTES) {
                throw new Indeterminate();
            }
            parsedBytes += bytes;
            if (parsedBytes > MAX_TOTAL_PARSED_BYTES) {
                throw new Indeterminate();
            }
        }
    }

    /**
     * 对 PPTX 文件执行检测；任何不可靠情形都返回 INDETERMINATE，绝不抛异常泄漏内部细节。
     */
    public InspectResult inspect(Path pptxPath) {
        if (pptxPath == null) {
            return InspectResult.indeterminate();
        }
        try (ZipFile zip = new ZipFile(pptxPath.toFile())) {
            return inspectZip(zip);
        } catch (Indeterminate ex) {
            return InspectResult.indeterminate();
        } catch (Exception ex) {
            return InspectResult.indeterminate();
        }
    }

    private InspectResult inspectZip(ZipFile zip) throws IOException, XMLStreamException {
        Map<String, ZipEntry> entries = collectEntries(zip);
        ParseBudget budget = new ParseBudget();

        String presentationPart = "ppt/presentation.xml";
        ZipEntry presentation = entries.get(presentationPart);
        if (presentation == null) {
            throw new Indeterminate();
        }
        Map<String, Relationship> presentationRels = parseRelationships(zip, entries, relsPathFor(presentationPart), budget);
        List<String> slideRelIds = parsePresentationSlideRelIds(zip, presentation, budget);
        if (slideRelIds.size() > MAX_SLIDES) {
            throw new Indeterminate();
        }

        Set<String> slideParts = new LinkedHashSet<>();
        for (String relId : slideRelIds) {
            Relationship rel = presentationRels.get(relId);
            if (rel == null || isExternal(rel)) {
                throw new Indeterminate();
            }
            if (rel.type() != null && !rel.type().endsWith("/slide")) {
                throw new Indeterminate();
            }
            String part = resolvePart(presentationPart, rel.target());
            if (part == null || !entries.containsKey(part)) {
                throw new Indeterminate();
            }
            slideParts.add(part);
        }

        Set<String> notesParts = new LinkedHashSet<>();
        boolean hiddenSlides = false;
        for (String slidePart : slideParts) {
            ZipEntry slideEntry = entries.get(slidePart);
            if (slideEntry == null || slideEntry.isDirectory()) {
                throw new Indeterminate();
            }
            Map<String, Relationship> slideRels = parseRelationships(zip, entries, relsPathFor(slidePart), budget);
            for (Relationship rel : slideRels.values()) {
                if (rel.type() != null && rel.type().endsWith("/notesSlide")) {
                    if (isExternal(rel)) {
                        throw new Indeterminate();
                    }
                    String notesPart = resolvePart(slidePart, rel.target());
                    if (notesPart == null || !entries.containsKey(notesPart)) {
                        throw new Indeterminate();
                    }
                    notesParts.add(notesPart);
                }
            }
            if (parseSlideHidden(zip, slideEntry, budget)) {
                hiddenSlides = true;
            }
        }

        for (Map.Entry<String, ZipEntry> entry : entries.entrySet()) {
            String name = entry.getKey();
            if (name.startsWith("ppt/notesSlides/") && name.endsWith(".xml")
                    && !name.startsWith("ppt/notesSlides/_rels/")
                    && !entry.getValue().isDirectory()) {
                notesParts.add(name);
            }
        }
        if (notesParts.size() > MAX_NOTES_PARTS) {
            throw new Indeterminate();
        }

        boolean speakerNotes = false;
        for (String notesPart : notesParts) {
            ZipEntry notesEntry = entries.get(notesPart);
            if (notesEntry == null || notesEntry.isDirectory()) {
                throw new Indeterminate();
            }
            if (parseNotesForContent(zip, notesEntry, budget)) {
                speakerNotes = true;
            }
        }
        return InspectResult.of(hiddenSlides, speakerNotes);
    }

    private Map<String, ZipEntry> collectEntries(ZipFile zip) {
        Map<String, ZipEntry> entries = new HashMap<>();
        var enumeration = zip.entries();
        int count = 0;
        while (enumeration.hasMoreElements()) {
            ZipEntry entry = enumeration.nextElement();
            count++;
            if (count > MAX_ENTRIES) {
                throw new Indeterminate();
            }
            String name = entry.getName();
            if (name == null || name.isEmpty() || name.contains("\\") || name.startsWith("/")) {
                throw new Indeterminate();
            }
            if (entries.put(name, entry) != null) {
                throw new Indeterminate();
            }
        }
        return entries;
    }

    private Map<String, Relationship> parseRelationships(ZipFile zip,
                                                         Map<String, ZipEntry> entries,
                                                         String relsPath,
                                                         ParseBudget budget) throws IOException, XMLStreamException {
        ZipEntry entry = entries.get(relsPath);
        if (entry == null) {
            return Map.of();
        }
        if (entry.isDirectory()) {
            throw new Indeterminate();
        }
        budget.consume(entry.getSize());
        Map<String, Relationship> result = new HashMap<>();
        try (InputStream in = zip.getInputStream(entry)) {
            XMLStreamReader reader = SecureXml.newFactory().createXMLStreamReader(in);
            try {
                boolean rootSeen = false;
                while (reader.hasNext()) {
                    int event = reader.next();
                    if (event == XMLStreamConstants.START_ELEMENT) {
                        String local = reader.getLocalName();
                        if (!rootSeen) {
                            if (!"Relationships".equals(local)) {
                                throw new Indeterminate();
                            }
                            rootSeen = true;
                        }
                        if ("Relationship".equals(local)) {
                            if (result.size() >= MAX_RELATIONSHIPS) {
                                throw new Indeterminate();
                            }
                            String id = attribute(reader, "Id");
                            String type = attribute(reader, "Type");
                            String target = attribute(reader, "Target");
                            String mode = attribute(reader, "TargetMode");
                            if (id == null || id.isBlank() || target == null || target.isBlank()) {
                                throw new Indeterminate();
                            }
                            if (result.put(id, new Relationship(id, type, target, mode)) != null) {
                                throw new Indeterminate();
                            }
                        }
                    }
                }
                if (!rootSeen) {
                    throw new Indeterminate();
                }
            } finally {
                reader.close();
            }
        }
        return result;
    }

    private List<String> parsePresentationSlideRelIds(ZipFile zip, ZipEntry presentation, ParseBudget budget)
            throws IOException, XMLStreamException {
        budget.consume(presentation.getSize());
        List<String> relIds = new ArrayList<>();
        try (InputStream in = zip.getInputStream(presentation)) {
            XMLStreamReader reader = SecureXml.newFactory().createXMLStreamReader(in);
            try {
                boolean rootSeen = false;
                while (reader.hasNext()) {
                    int event = reader.next();
                    if (event == XMLStreamConstants.START_ELEMENT) {
                        String local = reader.getLocalName();
                        if (!rootSeen) {
                            if (!"presentation".equals(local)) {
                                throw new Indeterminate();
                            }
                            rootSeen = true;
                        }
                        if ("sldId".equals(local)) {
                            String relId = null;
                            for (int i = 0; i < reader.getAttributeCount(); i++) {
                                String attrLocal = reader.getAttributeLocalName(i);
                                String attrNs = reader.getAttributeNamespace(i);
                                if ("id".equals(attrLocal) && R_NS.equals(attrNs)) {
                                    relId = reader.getAttributeValue(i);
                                    break;
                                }
                            }
                            if (relId == null || relId.isBlank()) {
                                throw new Indeterminate();
                            }
                            relIds.add(relId);
                            if (relIds.size() > MAX_SLIDES) {
                                throw new Indeterminate();
                            }
                        }
                    }
                }
                if (!rootSeen) {
                    throw new Indeterminate();
                }
            } finally {
                reader.close();
            }
        }
        return relIds;
    }

    private boolean parseSlideHidden(ZipFile zip, ZipEntry slide, ParseBudget budget)
            throws IOException, XMLStreamException {
        budget.consume(slide.getSize());
        boolean hidden = false;
        try (InputStream in = zip.getInputStream(slide)) {
            XMLStreamReader reader = SecureXml.newFactory().createXMLStreamReader(in);
            try {
                boolean rootSeen = false;
                while (reader.hasNext()) {
                    int event = reader.next();
                    if (event == XMLStreamConstants.START_ELEMENT) {
                        if (!rootSeen) {
                            if (!"sld".equals(reader.getLocalName())) {
                                throw new Indeterminate();
                            }
                            rootSeen = true;
                            for (int i = 0; i < reader.getAttributeCount(); i++) {
                                if ("show".equals(reader.getAttributeLocalName(i))) {
                                    String value = reader.getAttributeValue(i);
                                    if (value != null) {
                                        String normalized = value.strip().toLowerCase(Locale.ROOT);
                                        if ("0".equals(normalized) || "false".equals(normalized)) {
                                            hidden = true;
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (!rootSeen) {
                    throw new Indeterminate();
                }
            } finally {
                reader.close();
            }
        }
        return hidden;
    }

    /**
     * 流式扫描备注页形状：仅当非忽略占位符（或非占位形状）含非空白文本时视为存在演讲者备注。
     */
    private boolean parseNotesForContent(ZipFile zip, ZipEntry notes, ParseBudget budget)
            throws IOException, XMLStreamException {
        budget.consume(notes.getSize());
        boolean found = false;
        try (InputStream in = zip.getInputStream(notes)) {
            XMLStreamReader reader = SecureXml.newFactory().createXMLStreamReader(in);
            try {
                boolean rootSeen = false;
                boolean inShape = false;
                boolean shapeIgnored = false;
                boolean shapeHasText = false;
                boolean inText = false;
                while (reader.hasNext()) {
                    int event = reader.next();
                    if (event == XMLStreamConstants.START_ELEMENT) {
                        String local = reader.getLocalName();
                        if (!rootSeen) {
                            if (!"notes".equals(local)) {
                                throw new Indeterminate();
                            }
                            rootSeen = true;
                        }
                        if ("sp".equals(local)) {
                            inShape = true;
                            shapeIgnored = false;
                            shapeHasText = false;
                        } else if (inShape && "ph".equals(local)) {
                            String type = attribute(reader, "type");
                            if (type != null && IGNORED_NOTES_PLACEHOLDERS.contains(type.strip().toLowerCase(Locale.ROOT))) {
                                shapeIgnored = true;
                            }
                        } else if (inShape && "t".equals(local)) {
                            inText = true;
                        }
                    } else if (event == XMLStreamConstants.CHARACTERS || event == XMLStreamConstants.CDATA) {
                        if (inShape && inText && !shapeHasText && containsNonWhitespace(reader.getText())) {
                            shapeHasText = true;
                        }
                    } else if (event == XMLStreamConstants.END_ELEMENT) {
                        String local = reader.getLocalName();
                        if ("t".equals(local)) {
                            inText = false;
                        } else if ("sp".equals(local) && inShape) {
                            if (!shapeIgnored && shapeHasText) {
                                found = true;
                            }
                            inShape = false;
                            shapeIgnored = false;
                            shapeHasText = false;
                            inText = false;
                        }
                    }
                }
                if (!rootSeen) {
                    throw new Indeterminate();
                }
            } finally {
                reader.close();
            }
        }
        return found;
    }

    private static boolean containsNonWhitespace(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            if (!Character.isWhitespace(text.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static String attribute(XMLStreamReader reader, String localName) {
        for (int i = 0; i < reader.getAttributeCount(); i++) {
            if (localName.equals(reader.getAttributeLocalName(i))) {
                return reader.getAttributeValue(i);
            }
        }
        return null;
    }

    private static boolean isExternal(Relationship rel) {
        return rel.targetMode() != null && "External".equalsIgnoreCase(rel.targetMode().strip());
    }

    private static String relsPathFor(String part) {
        int slash = part.lastIndexOf('/');
        String dir = slash >= 0 ? part.substring(0, slash + 1) : "";
        String file = slash >= 0 ? part.substring(slash + 1) : part;
        return dir + "_rels/" + file + ".rels";
    }

    /**
     * 解析关系目标为包内部件规范路径；绝对路径、相对路径与 {@code ..} 均受限于包根。
     */
    static String resolvePart(String sourcePart, String target) {
        if (target == null || target.isBlank()) {
            return null;
        }
        String trimmed = target.strip();
        if (trimmed.contains("\\") || trimmed.contains("?") || trimmed.contains("#")) {
            return null;
        }
        String decoded = percentDecode(trimmed);
        if (decoded == null) {
            return null;
        }
        String combined;
        if (decoded.startsWith("/")) {
            combined = decoded.substring(1);
        } else {
            int slash = sourcePart.lastIndexOf('/');
            String baseDir = slash >= 0 ? sourcePart.substring(0, slash) : "";
            combined = baseDir.isEmpty() ? decoded : baseDir + "/" + decoded;
        }
        Deque<String> stack = new ArrayDeque<>();
        for (String segment : combined.split("/")) {
            if (segment.isEmpty() || ".".equals(segment)) {
                continue;
            }
            if ("..".equals(segment)) {
                if (stack.isEmpty()) {
                    return null;
                }
                stack.removeLast();
            } else {
                stack.addLast(segment);
            }
        }
        if (stack.isEmpty()) {
            return null;
        }
        return String.join("/", stack);
    }

    private static String percentDecode(String raw) {
        if (raw.indexOf('%') < 0) {
            return raw;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '%') {
                if (i + 2 >= raw.length()) {
                    return null;
                }
                int hi = Character.digit(raw.charAt(i + 1), 16);
                int lo = Character.digit(raw.charAt(i + 2), 16);
                if (hi < 0 || lo < 0) {
                    return null;
                }
                out.write((hi << 4) | lo);
                i += 2;
            } else if (c < 0x80) {
                out.write(c);
            } else {
                byte[] bytes = String.valueOf(c).getBytes(StandardCharsets.UTF_8);
                out.write(bytes, 0, bytes.length);
            }
        }
        return out.toString(StandardCharsets.UTF_8);
    }
}
