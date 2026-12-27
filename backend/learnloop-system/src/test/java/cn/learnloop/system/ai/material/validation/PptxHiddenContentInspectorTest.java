package cn.learnloop.system.ai.material.validation;

import cn.learnloop.system.ai.material.domain.enums.MaterialHiddenContentStatus;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PptxHiddenContentInspectorTest {

    private static final String P_NS = "http://schemas.openxmlformats.org/presentationml/2006/main";
    private static final String R_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String A_NS = "http://schemas.openxmlformats.org/drawingml/2006/main";
    private static final String REL_NS = "http://schemas.openxmlformats.org/package/2006/relationships";
    private static final String SLIDE_REL_TYPE = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide";
    private static final String NOTES_REL_TYPE = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/notesSlide";

    private final PptxHiddenContentInspector inspector = new PptxHiddenContentInspector();

    @TempDir
    Path tempDir;

    @Test
    void cleanPresentationReturnsClear() throws Exception {
        Path zip = baseZip("<p:sld xmlns:p=\"" + P_NS + "\"><p:cSld/></p:sld>", null, null, null);

        PptxHiddenContentInspector.InspectResult result = inspector.inspect(zip);

        assertEquals(MaterialHiddenContentStatus.CLEAR, result.status());
        assertFalse(result.hiddenSlides());
        assertFalse(result.speakerNotes());
    }

    @Test
    void hiddenSlideWithShowZeroReturnsHiddenDetected() throws Exception {
        Path zip = baseZip("<p:sld xmlns:p=\"" + P_NS + "\" show=\"0\"><p:cSld/></p:sld>", null, null, null);

        PptxHiddenContentInspector.InspectResult result = inspector.inspect(zip);

        assertEquals(MaterialHiddenContentStatus.HIDDEN_DETECTED, result.status());
        assertTrue(result.hiddenSlides());
        assertFalse(result.speakerNotes());
    }

    @Test
    void hiddenSlideWithShowFalseReturnsHiddenDetected() throws Exception {
        Path zip = baseZip("<p:sld xmlns:p=\"" + P_NS + "\" show=\" false \"><p:cSld/></p:sld>", null, null, null);

        PptxHiddenContentInspector.InspectResult result = inspector.inspect(zip);

        assertEquals(MaterialHiddenContentStatus.HIDDEN_DETECTED, result.status());
        assertTrue(result.hiddenSlides());
    }

    @Test
    void notesSlideWithBodyTextDetectedViaRelationship() throws Exception {
        String slideRels = relationships(notesRel("rId1", NOTES_REL_TYPE, "../notesSlides/notesSlide1.xml", null));
        String notes = notes(shape(null, "PRIVATE-NOTE-TEXT"));
        Path zip = baseZip("<p:sld xmlns:p=\"" + P_NS + "\"><p:cSld/></p:sld>", slideRels, notes, null);

        PptxHiddenContentInspector.InspectResult result = inspector.inspect(zip);

        assertEquals(MaterialHiddenContentStatus.HIDDEN_DETECTED, result.status());
        assertFalse(result.hiddenSlides());
        assertTrue(result.speakerNotes());
        assertEquals(3, PptxHiddenContentInspector.InspectResult.class.getRecordComponents().length);
    }

    @Test
    void notesSlideWithOnlyIgnoredPlaceholdersOrBlankTextReturnsClear() throws Exception {
        String notes = notes(
                shape("sldImg", "slide image placeholder"),
                shape("sldNum", "1"),
                shape("hdr", "header"),
                shape("ftr", "footer"),
                shape("dt", "2026-12-27"),
                shape("body", "   \n\t "),
                shape(null, ""));
        Path zip = baseZip("<p:sld xmlns:p=\"" + P_NS + "\"><p:cSld/></p:sld>", null, notes, null);

        PptxHiddenContentInspector.InspectResult result = inspector.inspect(zip);

        assertEquals(MaterialHiddenContentStatus.CLEAR, result.status());
        assertFalse(result.hiddenSlides());
        assertFalse(result.speakerNotes());
    }

    @Test
    void notesSlideWithoutRelationshipIsStillDiscoveredByPath() throws Exception {
        String notes = notes(shape("body", "orphan notes part text"));
        Path zip = baseZip("<p:sld xmlns:p=\"" + P_NS + "\"><p:cSld/></p:sld>", null, notes, null);

        PptxHiddenContentInspector.InspectResult result = inspector.inspect(zip);

        assertEquals(MaterialHiddenContentStatus.HIDDEN_DETECTED, result.status());
        assertTrue(result.speakerNotes());
    }

    @Test
    void nonPlaceholderShapeTextInNotesDetected() throws Exception {
        String notes = notes(shape("body", " "), shape(null, "free text box"));
        Path zip = baseZip("<p:sld xmlns:p=\"" + P_NS + "\"><p:cSld/></p:sld>", null, notes, null);

        PptxHiddenContentInspector.InspectResult result = inspector.inspect(zip);

        assertEquals(MaterialHiddenContentStatus.HIDDEN_DETECTED, result.status());
        assertTrue(result.speakerNotes());
    }

    @Test
    void missingSlideTargetReturnsIndeterminate() throws Exception {
        Map<String, String> entries = baseEntries("<p:sld xmlns:p=\"" + P_NS + "\"><p:cSld/></p:sld>", null, null, null);
        entries.remove("ppt/slides/slide1.xml");
        Path zip = writeZip(entries);

        assertIndeterminate(inspector.inspect(zip));
    }

    @Test
    void missingSlideRelationshipIdReturnsIndeterminate() throws Exception {
        Map<String, String> entries = baseEntries("<p:sld xmlns:p=\"" + P_NS + "\"><p:cSld/></p:sld>", null, null, null);
        entries.put("ppt/presentation.xml", presentation(1));
        entries.put("ppt/_rels/presentation.xml.rels", relationships(""));
        Path zip = writeZip(entries);

        assertIndeterminate(inspector.inspect(zip));
    }

    @Test
    void pathTraversalRelationshipTargetReturnsIndeterminate() throws Exception {
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("[Content_Types].xml", contentTypes());
        entries.put("ppt/presentation.xml", presentation(1));
        entries.put("ppt/_rels/presentation.xml.rels",
                relationships(rel("rId1", SLIDE_REL_TYPE, "../../outside.xml", null)));
        entries.put("outside.xml", "<p:sld xmlns:p=\"" + P_NS + "\"/>");
        Path zip = writeZip(entries);

        assertIndeterminate(inspector.inspect(zip));
    }

    @Test
    void externalNotesRelationshipReturnsIndeterminate() throws Exception {
        String slideRels = relationships(notesRel("rId1", NOTES_REL_TYPE, "https://example.test/notes.xml", "External"));
        Path zip = baseZip("<p:sld xmlns:p=\"" + P_NS + "\"><p:cSld/></p:sld>", slideRels,
                notes(shape("body", "text")), null);

        assertIndeterminate(inspector.inspect(zip));
    }

    @Test
    void missingNotesTargetReturnsIndeterminate() throws Exception {
        String slideRels = relationships(notesRel("rId1", NOTES_REL_TYPE, "../notesSlides/notesSlide1.xml", null));
        Path zip = baseZip("<p:sld xmlns:p=\"" + P_NS + "\"><p:cSld/></p:sld>", slideRels, null, null);

        assertIndeterminate(inspector.inspect(zip));
    }

    @Test
    void wrongRootElementsReturnIndeterminate() throws Exception {
        Path wrongSlide = baseZip("<p:notSld xmlns:p=\"" + P_NS + "\"/>", null, null, null);
        assertIndeterminate(inspector.inspect(wrongSlide));

        Map<String, String> entries = baseEntries("<p:sld xmlns:p=\"" + P_NS + "\"><p:cSld/></p:sld>", null, null, null);
        entries.put("ppt/presentation.xml", "<p:notPresentation xmlns:p=\"" + P_NS + "\"/>");
        assertIndeterminate(inspector.inspect(writeZip(entries)));

        Path wrongNotes = baseZip("<p:sld xmlns:p=\"" + P_NS + "\"><p:cSld/></p:sld>", null,
                "<p:notNotes xmlns:p=\"" + P_NS + "\"/>", null);
        assertIndeterminate(inspector.inspect(wrongNotes));
    }

    @Test
    void malformedXmlReturnsIndeterminate() throws Exception {
        Path notes = baseZip("<p:sld xmlns:p=\"" + P_NS + "\"><p:cSld/></p:sld>", null,
                "<p:notes xmlns:p=\"" + P_NS + "\"><unclosed>", null);
        assertIndeterminate(inspector.inspect(notes));

        Path slideRels = baseZip("<p:sld xmlns:p=\"" + P_NS + "\"><p:cSld/></p:sld>",
                "<Relationships><broken", null, null);
        assertIndeterminate(inspector.inspect(slideRels));
    }

    @Test
    void dtdIsDisabledAndExternalEntityIsNotResolved() throws Exception {
        String xml = "<?xml version=\"1.0\"?><!DOCTYPE presentation [<!ENTITY xxe SYSTEM \"file:///nonexistent-learnloop-xxe-probe\">]>"
                + "<p:presentation xmlns:p=\"" + P_NS + "\"><p:sldIdLst/></p:presentation>";
        Map<String, String> entries = baseEntries("<p:sld xmlns:p=\"" + P_NS + "\"/>", null, null, null);
        entries.put("ppt/presentation.xml", xml);
        PptxHiddenContentInspector.InspectResult result = inspector.inspect(writeZip(entries));
        assertEquals(MaterialHiddenContentStatus.CLEAR, result.status());
    }

    @Test
    void notAZipOrMissingFileReturnsIndeterminate() throws Exception {
        Path garbage = tempDir.resolve("garbage.pptx");
        Files.writeString(garbage, "not a zip archive", StandardCharsets.UTF_8);
        assertIndeterminate(inspector.inspect(garbage));
        assertIndeterminate(inspector.inspect(tempDir.resolve("missing.pptx")));
        assertIndeterminate(inspector.inspect(null));
    }

    @Test
    void emptySlideListWithValidPresentationReturnsClear() throws Exception {
        Map<String, String> entries = baseEntries("<p:sld xmlns:p=\"" + P_NS + "\"/>", null, null, null);
        entries.put("ppt/presentation.xml", presentation(0));
        entries.put("ppt/_rels/presentation.xml.rels", relationships(""));
        entries.remove("ppt/slides/slide1.xml");
        PptxHiddenContentInspector.InspectResult result = inspector.inspect(writeZip(entries));
        assertEquals(MaterialHiddenContentStatus.CLEAR, result.status());
    }

    private static void assertIndeterminate(PptxHiddenContentInspector.InspectResult result) {
        assertEquals(MaterialHiddenContentStatus.INDETERMINATE, result.status());
        assertFalse(result.hiddenSlides());
        assertFalse(result.speakerNotes());
    }

    private Path baseZip(String slideXml, String slideRels, String notesXml, String unused) throws IOException {
        Map<String, String> entries = baseEntries(slideXml, slideRels, notesXml, unused);
        return writeZip(entries);
    }

    private static Map<String, String> baseEntries(String slideXml, String slideRels, String notesXml, String unused) {
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("[Content_Types].xml", contentTypes());
        entries.put("ppt/presentation.xml", presentation(1));
        entries.put("ppt/_rels/presentation.xml.rels",
                relationships(rel("rId1", SLIDE_REL_TYPE, "slides/slide1.xml", null)));
        entries.put("ppt/slides/slide1.xml", slideXml);
        if (slideRels != null) {
            entries.put("ppt/slides/_rels/slide1.xml.rels", slideRels);
        }
        if (notesXml != null) {
            entries.put("ppt/notesSlides/notesSlide1.xml", notesXml);
        }
        return entries;
    }

    private Path writeZip(Map<String, String> entries) throws IOException {
        Path path = tempDir.resolve(UUID.randomUUID() + ".pptx");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(path))) {
            for (Map.Entry<String, String> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return path;
    }

    private static String contentTypes() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                + "</Types>";
    }

    private static String presentation(int slideCount) {
        StringBuilder ids = new StringBuilder();
        for (int i = 0; i < slideCount; i++) {
            ids.append("<p:sldId id=\"").append(256 + i).append("\" r:id=\"rId").append(i + 1).append("\"/>");
        }
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<p:presentation xmlns:p=\"" + P_NS + "\" xmlns:r=\"" + R_NS + "\">"
                + "<p:sldIdLst>" + ids + "</p:sldIdLst></p:presentation>";
    }

    private static String relationships(String relationships) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                + "<Relationships xmlns=\"" + REL_NS + "\">" + relationships + "</Relationships>";
    }

    private static String rel(String id, String type, String target, String targetMode) {
        return "<Relationship Id=\"" + id + "\" Type=\"" + type + "\" Target=\"" + target + "\""
                + (targetMode == null ? "" : " TargetMode=\"" + targetMode + "\"") + "/>";
    }

    private static String notesRel(String id, String type, String target, String targetMode) {
        return rel(id, type, target, targetMode);
    }

    private static String notes(String... shapes) {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
                .append("<p:notes xmlns:p=\"").append(P_NS).append("\" xmlns:a=\"").append(A_NS).append("\">")
                .append("<p:cSld><p:spTree>");
        for (String shape : shapes) {
            sb.append(shape);
        }
        sb.append("</p:spTree></p:cSld></p:notes>");
        return sb.toString();
    }

    private static String shape(String placeholderType, String text) {
        String ph = placeholderType == null
                ? "<p:nvPr/>"
                : "<p:nvPr><p:ph type=\"" + placeholderType + "\"/></p:nvPr>";
        return "<p:sp><p:nvSpPr>" + ph + "</p:nvSpPr>"
                + "<p:txBody><a:p><a:r><a:t>" + text + "</a:t></a:r></a:p></p:txBody></p:sp>";
    }
}
