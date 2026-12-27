package cn.learnloop.system.ai.indexing.parser;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * 程序化生成虚构测试样本，不提交真实资料或二进制夹具。
 */
final class MaterialFixtures {

    private MaterialFixtures() {
    }

    static byte[] pdfWithPages(String... pageTexts) throws IOException {
        try (PDDocument document = new PDDocument()) {
            for (String pageText : pageTexts) {
                PDPage page = new PDPage();
                document.addPage(page);
                if (pageText != null && !pageText.isEmpty()) {
                    String[] lines = pageText.split("\n", -1);
                    try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
                        stream.beginText();
                        stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                        stream.newLineAtOffset(50, 720);
                        for (int i = 0; i < lines.length; i++) {
                            if (i > 0) {
                                stream.newLineAtOffset(0, -16);
                            }
                            stream.showText(lines[i]);
                        }
                        stream.endText();
                    }
                }
            }
            return save(document);
        }
    }

    static byte[] encryptedPdf(String text) throws IOException {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
                stream.beginText();
                stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                stream.newLineAtOffset(50, 720);
                stream.showText(text);
                stream.endText();
            }
            AccessPermission permission = new AccessPermission();
            StandardProtectionPolicy policy = new StandardProtectionPolicy("owner-secret", "user-secret", permission);
            policy.setEncryptionKeyLength(128);
            document.protect(policy);
            return save(document);
        }
    }

    private static byte[] save(PDDocument document) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        document.save(out);
        return out.toByteArray();
    }

    static byte[] zipOf(String... nameAndContent) {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        for (int i = 0; i + 1 < nameAndContent.length; i += 2) {
            entries.put(nameAndContent[i], nameAndContent[i + 1].getBytes(StandardCharsets.UTF_8));
        }
        return zipOfBytes(entries);
    }

    static byte[] zipOfBytes(Map<String, byte[]> entries) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
                for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                    zip.putNextEntry(new ZipEntry(entry.getKey()));
                    zip.write(entry.getValue());
                    zip.closeEntry();
                }
            }
            return out.toByteArray();
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    static byte[] addZipEntry(byte[] zipBytes, String entryName, byte[] content) {
        Map<String, byte[]> entries = readZipEntries(zipBytes);
        entries.put(entryName, content);
        return zipOfBytes(entries);
    }

    static byte[] addPptxPrinterSettings(byte[] zipBytes, String entryName) {
        Map<String, byte[]> entries = readZipEntries(zipBytes);
        byte[] contentTypes = entries.get("[Content_Types].xml");
        if (contentTypes == null) {
            throw new IllegalStateException("missing [Content_Types].xml");
        }
        String xml = new String(contentTypes, StandardCharsets.UTF_8);
        String override = "<Override PartName=\"/" + entryName
                + "\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.printerSettings\"/>";
        if (!xml.contains(override)) {
            int end = xml.lastIndexOf("</Types>");
            if (end < 0) {
                throw new IllegalStateException("malformed [Content_Types].xml");
            }
            xml = xml.substring(0, end) + override + xml.substring(end);
        }
        entries.put("[Content_Types].xml", xml.getBytes(StandardCharsets.UTF_8));
        entries.put(entryName, new byte[]{1, 2, 3, 4});
        return zipOfBytes(entries);
    }

    static byte[] replaceZipEntry(byte[] zipBytes, String entryName, byte[] content) {
        Map<String, byte[]> entries = readZipEntries(zipBytes);
        if (!entries.containsKey(entryName)) {
            throw new IllegalStateException("missing zip entry: " + entryName);
        }
        entries.put(entryName, content);
        return zipOfBytes(entries);
    }

    private static Map<String, byte[]> readZipEntries(byte[] zipBytes) {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zipBytes), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                if (!entry.isDirectory()) {
                    entries.put(entry.getName(), in.readAllBytes());
                }
            }
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
        return entries;
    }

    static byte[] duplicateZipEntries(String name, String firstContent, String secondContent) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream zip =
                         new org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream(out)) {
                writeArchiveEntry(zip, name, firstContent);
                writeArchiveEntry(zip, name, secondContent);
            }
            return out.toByteArray();
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static void writeArchiveEntry(
            org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream zip, String name, String content)
            throws IOException {
        org.apache.commons.compress.archivers.zip.ZipArchiveEntry entry =
                new org.apache.commons.compress.archivers.zip.ZipArchiveEntry(name);
        zip.putArchiveEntry(entry);
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeArchiveEntry();
    }
}
