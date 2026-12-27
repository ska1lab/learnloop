package cn.learnloop.system.ai.indexing.parser;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ZipPackageGuardTest {

    private static final List<String> REQUIRED = List.of("[content_types].xml", "word/document.xml");
    private static final String CONTENT_TYPES = "<?xml version=\"1.0\"?><Types/>";
    private static final String DOCUMENT_XML = "<?xml version=\"1.0\"?><document/>";

    @Test
    void acceptsCleanPackageContainingRequiredParts() {
        byte[] zip = MaterialFixtures.zipOf(
                "[Content_Types].xml", CONTENT_TYPES,
                "word/document.xml", DOCUMENT_XML);

        assertDoesNotThrow(() -> ZipPackageGuard.validate(zip, REQUIRED, context(ParseLimits.defaults())));
    }

    @Test
    void rejectsOleCompoundFileAsEncrypted() {
        byte[] ole = new byte[]{(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0,
                (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1, 0, 0, 0, 0};

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> ZipPackageGuard.validate(ole, REQUIRED, context(ParseLimits.defaults())));

        assertEquals(ParseFailureCode.ENCRYPTED, ex.failureCode());
    }

    @Test
    void rejectsNonZipMagicAndShortInput() {
        MaterialParseException mismatch = assertThrows(MaterialParseException.class,
                () -> ZipPackageGuard.validate("not a zip".getBytes(StandardCharsets.UTF_8), REQUIRED,
                        context(ParseLimits.defaults())));
        assertEquals(ParseFailureCode.FORMAT_MISMATCH, mismatch.failureCode());

        MaterialParseException tooShort = assertThrows(MaterialParseException.class,
                () -> ZipPackageGuard.validate(new byte[]{'P', 'K'}, REQUIRED, context(ParseLimits.defaults())));
        assertEquals(ParseFailureCode.FORMAT_MISMATCH, tooShort.failureCode());
    }

    @Test
    void rejectsCorruptZipAfterValidMagic() {
        byte[] corrupt = new byte[]{'P', 'K', 3, 4, 1, 2, 3, 4, 5, 6, 7};

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> ZipPackageGuard.validate(corrupt, REQUIRED, context(ParseLimits.defaults())));

        assertEquals(ParseFailureCode.CORRUPTED, ex.failureCode());
    }

    @Test
    void rejectsMissingRequiredPart() {
        byte[] zip = MaterialFixtures.zipOf("[Content_Types].xml", CONTENT_TYPES);

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> ZipPackageGuard.validate(zip, REQUIRED, context(ParseLimits.defaults())));

        assertEquals(ParseFailureCode.CORRUPTED, ex.failureCode());
    }

    @Test
    void rejectsPathTraversalAbsoluteAndBackslashEntries() {
        byte[] traversal = MaterialFixtures.zipOf(
                "[Content_Types].xml", CONTENT_TYPES,
                "word/document.xml", DOCUMENT_XML,
                "../evil.txt", "x");
        assertEquals(ParseFailureCode.MALICIOUS_PACKAGE, assertThrows(MaterialParseException.class,
                () -> ZipPackageGuard.validate(traversal, REQUIRED, context(ParseLimits.defaults()))).failureCode());

        byte[] absolute = MaterialFixtures.zipOf(
                "[Content_Types].xml", CONTENT_TYPES,
                "word/document.xml", DOCUMENT_XML,
                "/evil.txt", "x");
        assertEquals(ParseFailureCode.MALICIOUS_PACKAGE, assertThrows(MaterialParseException.class,
                () -> ZipPackageGuard.validate(absolute, REQUIRED, context(ParseLimits.defaults()))).failureCode());

        byte[] drive = MaterialFixtures.zipOf(
                "[Content_Types].xml", CONTENT_TYPES,
                "word/document.xml", DOCUMENT_XML,
                "C:/evil.txt", "x");
        assertEquals(ParseFailureCode.MALICIOUS_PACKAGE, assertThrows(MaterialParseException.class,
                () -> ZipPackageGuard.validate(drive, REQUIRED, context(ParseLimits.defaults()))).failureCode());
    }

    @Test
    void rejectsDuplicateEntryNamesIgnoringCase() {
        byte[] zip = MaterialFixtures.duplicateZipEntries("word/document.xml", DOCUMENT_XML, "<other/>");

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> ZipPackageGuard.validate(zip, REQUIRED, context(ParseLimits.defaults())));

        assertEquals(ParseFailureCode.MALICIOUS_PACKAGE, ex.failureCode());
    }

    @Test
    void rejectsMacroEmbeddedAndActiveContentEntries() {
        for (String forbidden : List.of("word/vbaProject.bin", "word/activeX/activeX1.xml",
                "word/embeddings/oleObject1.bin", "word/externalLinks/externalLink1.xml",
                "customXml/item1.bin")) {
            byte[] zip = MaterialFixtures.zipOf(
                    "[Content_Types].xml", CONTENT_TYPES,
                    "word/document.xml", DOCUMENT_XML,
                    forbidden, "x");
            MaterialParseException ex = assertThrows(MaterialParseException.class,
                    () -> ZipPackageGuard.validate(zip, REQUIRED, context(ParseLimits.defaults())),
                    "应拒绝条目: " + forbidden);
            assertEquals(ParseFailureCode.MALICIOUS_PACKAGE, ex.failureCode());
        }
    }

    @Test
    void rejectsMacroEnabledContentTypes() {
        String macroTypes = "<Types><Override ContentType=\"application/vnd.ms-word.document.macroEnabled.main+xml\"/></Types>";
        byte[] zip = MaterialFixtures.zipOf(
                "[Content_Types].xml", macroTypes,
                "word/document.xml", DOCUMENT_XML);

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> ZipPackageGuard.validate(zip, REQUIRED, context(ParseLimits.defaults())));

        assertEquals(ParseFailureCode.MALICIOUS_PACKAGE, ex.failureCode());
    }

    @Test
    void rejectsExternalRelationshipTargets() {
        String rels = "<Relationships><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink\" "
                + "Target=\"https://evil.example/a\" TargetMode=\"External\"/></Relationships>";
        byte[] zip = MaterialFixtures.zipOf(
                "[Content_Types].xml", CONTENT_TYPES,
                "word/document.xml", DOCUMENT_XML,
                "_rels/.rels", rels);

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> ZipPackageGuard.validate(zip, REQUIRED, context(ParseLimits.defaults())));

        assertEquals(ParseFailureCode.MALICIOUS_PACKAGE, ex.failureCode());
    }

    @Test
    void rejectsTooManyEntries() {
        byte[] zip = MaterialFixtures.zipOf(
                "[Content_Types].xml", CONTENT_TYPES,
                "word/document.xml", DOCUMENT_XML);
        ParseLimits limits = ParseLimits.builder().maxOfficeEntries(1).build();

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> ZipPackageGuard.validate(zip, REQUIRED, context(limits)));

        assertEquals(ParseFailureCode.LIMIT_EXCEEDED, ex.failureCode());
    }

    @Test
    void rejectsCumulativeUncompressedBytesOverLimit() {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("[Content_Types].xml", CONTENT_TYPES.getBytes(StandardCharsets.UTF_8));
        entries.put("word/document.xml", DOCUMENT_XML.getBytes(StandardCharsets.UTF_8));
        entries.put("word/large.txt", "A".repeat(5000).getBytes(StandardCharsets.UTF_8));
        byte[] zip = MaterialFixtures.zipOfBytes(entries);
        ParseLimits limits = ParseLimits.builder().maxOfficeUncompressedBytes(1000).build();

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> ZipPackageGuard.validate(zip, REQUIRED, context(limits)));

        assertEquals(ParseFailureCode.LIMIT_EXCEEDED, ex.failureCode());
    }

    @Test
    void acceptsPrinterSettingsPartsForWordPptAndXl() {
        byte[] zip = MaterialFixtures.zipOfBytes(new LinkedHashMap<>(java.util.Map.of(
                "[Content_Types].xml", CONTENT_TYPES.getBytes(StandardCharsets.UTF_8),
                "word/document.xml", DOCUMENT_XML.getBytes(StandardCharsets.UTF_8),
                "word/printerSettings/printerSettings1.bin", new byte[]{1, 2, 3},
                "ppt/printerSettings/printerSettings1.bin", new byte[]{1, 2, 3},
                "xl/printerSettings/printerSettings1.bin", new byte[]{1, 2, 3})));

        assertDoesNotThrow(() -> ZipPackageGuard.validate(zip, REQUIRED, context(ParseLimits.defaults())));
    }

    @Test
    void rejectsMaliciousOrNonExactPrinterSettingsBinNames() {
        for (String forbidden : List.of(
                "word/printerSettings/vbaProject.bin",
                "ppt/printerSettings/oleObject1.bin",
                "word/printerSettings/embeddings/evil.bin",
                "xl/printerSettings/evil.bin",
                "word/printerSettings/sub/printerSettings1.bin",
                "word/printerSettings/printerSettings.bin",
                "word/printerSettings/printerSettings1.bin.bak",
                "word/printerSettings/printerSettings1.bin/x",
                "word/printerSettings/evil.xml")) {
            byte[] zip = MaterialFixtures.zipOf(
                    "[Content_Types].xml", CONTENT_TYPES,
                    "word/document.xml", DOCUMENT_XML,
                    forbidden, "x");
            MaterialParseException ex = assertThrows(MaterialParseException.class,
                    () -> ZipPackageGuard.validate(zip, REQUIRED, context(ParseLimits.defaults())),
                    "应拒绝非白名单 .bin 条目: " + forbidden);
            assertEquals(ParseFailureCode.MALICIOUS_PACKAGE, ex.failureCode());
        }
    }

    @Test
    void rejectsUtf16ManifestExternalRelationshipsMacrosAndDoctype() {
        String externalRels = "<Relationships><Relationship Id=\"rId1\" "
                + "Target=\"https://evil.example/a\" TargetMode=\"External\"/></Relationships>";
        Map<String, byte[]> utf16LeBom = new LinkedHashMap<>();
        utf16LeBom.put("[Content_Types].xml", CONTENT_TYPES.getBytes(StandardCharsets.UTF_8));
        utf16LeBom.put("word/document.xml", DOCUMENT_XML.getBytes(StandardCharsets.UTF_8));
        utf16LeBom.put("_rels/.rels", concat(new byte[]{(byte) 0xFF, (byte) 0xFE},
                externalRels.getBytes(StandardCharsets.UTF_16LE)));
        MaterialParseException leEx = assertThrows(MaterialParseException.class,
                () -> ZipPackageGuard.validate(MaterialFixtures.zipOfBytes(utf16LeBom), REQUIRED,
                        context(ParseLimits.defaults())));
        assertEquals(ParseFailureCode.MALICIOUS_PACKAGE, leEx.failureCode());

        Map<String, byte[]> utf16BeNoBom = new LinkedHashMap<>();
        utf16BeNoBom.put("[Content_Types].xml", CONTENT_TYPES.getBytes(StandardCharsets.UTF_8));
        utf16BeNoBom.put("word/document.xml", DOCUMENT_XML.getBytes(StandardCharsets.UTF_8));
        utf16BeNoBom.put("_rels/.rels", externalRels.getBytes(StandardCharsets.UTF_16BE));
        MaterialParseException beEx = assertThrows(MaterialParseException.class,
                () -> ZipPackageGuard.validate(MaterialFixtures.zipOfBytes(utf16BeNoBom), REQUIRED,
                        context(ParseLimits.defaults())));
        assertEquals(ParseFailureCode.MALICIOUS_PACKAGE, beEx.failureCode());

        String macroTypes = "<Types><Override ContentType=\"application/vnd.ms-word.document.macroEnabled.main+xml\"/></Types>";
        Map<String, byte[]> utf16Macro = new LinkedHashMap<>();
        utf16Macro.put("[Content_Types].xml", concat(new byte[]{(byte) 0xFF, (byte) 0xFE},
                macroTypes.getBytes(StandardCharsets.UTF_16LE)));
        utf16Macro.put("word/document.xml", DOCUMENT_XML.getBytes(StandardCharsets.UTF_8));
        MaterialParseException macroEx = assertThrows(MaterialParseException.class,
                () -> ZipPackageGuard.validate(MaterialFixtures.zipOfBytes(utf16Macro), REQUIRED,
                        context(ParseLimits.defaults())));
        assertEquals(ParseFailureCode.MALICIOUS_PACKAGE, macroEx.failureCode());

        String doctype = "<?xml version=\"1.0\"?><!DOCTYPE Relationships [<!ENTITY x \"y\">]><Relationships/>";
        byte[] doctypeZip = MaterialFixtures.zipOf(
                "[Content_Types].xml", CONTENT_TYPES,
                "word/document.xml", DOCUMENT_XML,
                "_rels/.rels", doctype);
        MaterialParseException doctypeEx = assertThrows(MaterialParseException.class,
                () -> ZipPackageGuard.validate(doctypeZip, REQUIRED, context(ParseLimits.defaults())));
        assertEquals(ParseFailureCode.MALICIOUS_PACKAGE, doctypeEx.failureCode());
    }

    @Test
    void rejectsCharacterReferenceEncodedExternalRelationshipAndMacroContentType() {
        String externalRels = "<Relationships><Relationship Id=\"rId1\" "
                + "Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink\" "
                + "Target=\"https://evil.example/a\" TargetMode=\"Extern&#97;l\"/></Relationships>";
        byte[] externalZip = MaterialFixtures.zipOf(
                "[Content_Types].xml", CONTENT_TYPES,
                "word/document.xml", DOCUMENT_XML,
                "_rels/.rels", externalRels);
        MaterialParseException externalEx = assertThrows(MaterialParseException.class,
                () -> ZipPackageGuard.validate(externalZip, REQUIRED, context(ParseLimits.defaults())));
        assertEquals(ParseFailureCode.MALICIOUS_PACKAGE, externalEx.failureCode());

        String macroTypes = "<Types><Override PartName=\"/word/document.xml\" "
                + "ContentType=\"application/vnd.ms-word.document.macro&#69;nabled.main+xml\"/></Types>";
        byte[] macroZip = MaterialFixtures.zipOf(
                "[Content_Types].xml", macroTypes,
                "word/document.xml", DOCUMENT_XML);
        MaterialParseException macroEx = assertThrows(MaterialParseException.class,
                () -> ZipPackageGuard.validate(macroZip, REQUIRED, context(ParseLimits.defaults())));
        assertEquals(ParseFailureCode.MALICIOUS_PACKAGE, macroEx.failureCode());
    }

    @Test
    void rejectsUtf16WithoutBomManifestsWithMostlyNonAsciiContent() {
        String padding = "中".repeat(1200);
        String externalRels = "<?xml version=\"1.0\" encoding=\"UTF-16\"?><!--" + padding
                + "--><Relationships><Relationship Id=\"rId1\" "
                + "Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink\" "
                + "Target=\"https://evil.example/a\" TargetMode=\"External\"/></Relationships>";
        for (byte[] rels : List.of(externalRels.getBytes(StandardCharsets.UTF_16LE),
                externalRels.getBytes(StandardCharsets.UTF_16BE))) {
            Map<String, byte[]> entries = new LinkedHashMap<>();
            entries.put("[Content_Types].xml", CONTENT_TYPES.getBytes(StandardCharsets.UTF_8));
            entries.put("word/document.xml", DOCUMENT_XML.getBytes(StandardCharsets.UTF_8));
            entries.put("_rels/.rels", rels);
            MaterialParseException ex = assertThrows(MaterialParseException.class,
                    () -> ZipPackageGuard.validate(MaterialFixtures.zipOfBytes(entries), REQUIRED,
                            context(ParseLimits.defaults())));
            assertEquals(ParseFailureCode.MALICIOUS_PACKAGE, ex.failureCode());
        }

        String macroTypes = "<?xml version=\"1.0\" encoding=\"UTF-16\"?><!--" + padding
                + "--><Types><Override PartName=\"/word/document.xml\" "
                + "ContentType=\"application/vnd.ms-word.document.macroEnabled.main+xml\"/></Types>";
        for (byte[] types : List.of(macroTypes.getBytes(StandardCharsets.UTF_16LE),
                macroTypes.getBytes(StandardCharsets.UTF_16BE))) {
            Map<String, byte[]> entries = new LinkedHashMap<>();
            entries.put("[Content_Types].xml", types);
            entries.put("word/document.xml", DOCUMENT_XML.getBytes(StandardCharsets.UTF_8));
            MaterialParseException ex = assertThrows(MaterialParseException.class,
                    () -> ZipPackageGuard.validate(MaterialFixtures.zipOfBytes(entries), REQUIRED,
                            context(ParseLimits.defaults())));
            assertEquals(ParseFailureCode.MALICIOUS_PACKAGE, ex.failureCode());
        }

        String cleanTypes = "<?xml version=\"1.0\" encoding=\"UTF-16\"?><!--" + padding + "--><Types/>";
        Map<String, byte[]> clean = new LinkedHashMap<>();
        clean.put("[Content_Types].xml", cleanTypes.getBytes(StandardCharsets.UTF_16LE));
        clean.put("word/document.xml", DOCUMENT_XML.getBytes(StandardCharsets.UTF_8));
        assertDoesNotThrow(() -> ZipPackageGuard.validate(MaterialFixtures.zipOfBytes(clean), REQUIRED,
                context(ParseLimits.defaults())));
    }

    private static byte[] concat(byte[] first, byte[] second) {
        byte[] result = java.util.Arrays.copyOf(first, first.length + second.length);
        System.arraycopy(second, 0, result, first.length, second.length);
        return result;
    }

    private static ParseContext context(ParseLimits limits) {
        return new ParseContext(limits, System::nanoTime);
    }
}
