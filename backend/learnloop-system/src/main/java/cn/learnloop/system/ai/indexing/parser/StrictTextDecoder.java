package cn.learnloop.system.ai.indexing.parser;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * 严格文本解码：识别 UTF-8/UTF-16 BOM 与无 BOM 的常见 UTF-16 模式，严格 UTF-8 失败后尝试 GB18030/GBK；
 * 仍无法可靠解码或包含控制字符/孤立代理项时明确失败，不静默生成乱码。
 */
final class StrictTextDecoder {

    record Decoded(String text, String charset) {
    }

    private static final Charset GB18030 = Charset.forName("GB18030");
    /**
     * 最小可疑单字符重复次数：字节分布只由单一非 GB2312 双字节编码重复组成时视为二进制伪文本；
     * 合法 GB2312 重复字符（如“哈哈哈哈”）任意长度均可解码，非 GB2312 扩展字符重复需转 UTF-8 上传。
     */
    private static final int MIN_SUSPICIOUS_SINGLE_CHAR_REPEAT = 4;

    private StrictTextDecoder() {
    }

    static Decoded decode(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            throw ParserSupport.failure(ParseFailureCode.EMPTY_INPUT, "文本内容为空");
        }
        Decoded decoded = decodeWithBom(bytes);
        if (decoded != null) {
            return new Decoded(ParserSupport.normalizeExtracted(decoded.text()), decoded.charset());
        }
        Decoded utf16 = decodeUtf16WithoutBom(bytes);
        if (utf16 != null) {
            return new Decoded(ParserSupport.normalizeExtracted(utf16.text()), utf16.charset());
        }
        // 编码歧义占位：GBK/GB18030 字节若恰好构成合法 UTF-8，会优先按 UTF-8 解码成功；
        // 解析接口不接收外部编码声明，此类文档需由调用方携带 BOM 或转换为 UTF-8 后上传。
        String utf8 = tryDecode(bytes, 0, StandardCharsets.UTF_8);
        if (utf8 != null) {
            return new Decoded(ParserSupport.normalizeExtracted(utf8), "UTF-8");
        }
        if (looksLikeTruncatedUtf8(bytes)) {
            throw ParserSupport.failure(ParseFailureCode.DECODE_FAILED, "UTF-8 编码内容不完整或已损坏");
        }
        String gb = tryDecode(bytes, 0, GB18030);
        if (gb != null && isPlausibleGb18030(bytes, gb)) {
            return new Decoded(ParserSupport.normalizeExtracted(gb), "GB18030");
        }
        throw ParserSupport.failure(ParseFailureCode.DECODE_FAILED, "无法可靠识别文本编码");
    }

    private static Decoded decodeWithBom(byte[] bytes) {
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB
                && (bytes[2] & 0xFF) == 0xBF) {
            String text = tryDecode(bytes, 3, StandardCharsets.UTF_8);
            if (text == null) {
                throw ParserSupport.failure(ParseFailureCode.DECODE_FAILED, "UTF-8 编码内容无效");
            }
            return new Decoded(text, "UTF-8");
        }
        if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xFE) {
            String text = tryDecode(bytes, 2, StandardCharsets.UTF_16LE);
            if (text == null) {
                throw ParserSupport.failure(ParseFailureCode.DECODE_FAILED, "UTF-16LE 编码内容无效");
            }
            return new Decoded(text, "UTF-16LE");
        }
        if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFE && (bytes[1] & 0xFF) == 0xFF) {
            String text = tryDecode(bytes, 2, StandardCharsets.UTF_16BE);
            if (text == null) {
                throw ParserSupport.failure(ParseFailureCode.DECODE_FAILED, "UTF-16BE 编码内容无效");
            }
            return new Decoded(text, "UTF-16BE");
        }
        return null;
    }

    private static Decoded decodeUtf16WithoutBom(byte[] bytes) {
        if (bytes.length < 4 || bytes.length % 2 != 0) {
            return null;
        }
        int evenNul = 0;
        int oddNul = 0;
        for (int i = 0; i < bytes.length; i += 2) {
            if (bytes[i] == 0) {
                evenNul++;
            }
            if (bytes[i + 1] == 0) {
                oddNul++;
            }
        }
        int pairs = bytes.length / 2;
        if (evenNul * 4 >= pairs && oddNul == 0) {
            String text = tryDecode(bytes, 0, StandardCharsets.UTF_16BE);
            if (text != null) {
                return new Decoded(text, "UTF-16BE");
            }
        }
        if (oddNul * 4 >= pairs && evenNul == 0) {
            String text = tryDecode(bytes, 0, StandardCharsets.UTF_16LE);
            if (text != null) {
                return new Decoded(text, "UTF-16LE");
            }
        }
        return null;
    }

    private static String tryDecode(byte[] bytes, int offset, Charset charset) {
        if (offset > bytes.length) {
            return null;
        }
        CharsetDecoder decoder = charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            CharBuffer buffer = decoder.decode(ByteBuffer.wrap(bytes, offset, bytes.length - offset));
            String text = buffer.toString();
            return isValidText(text) ? text : null;
        } catch (CharacterCodingException ex) {
            return null;
        }
    }

    private static boolean looksLikeTruncatedUtf8(byte[] bytes) {
        int index = 0;
        while (index < bytes.length) {
            int first = bytes[index] & 0xFF;
            if (first < 0x80) {
                index++;
                continue;
            }
            int needed;
            int minSecond = 0x80;
            int maxSecond = 0xBF;
            if (first >= 0xC2 && first <= 0xDF) {
                needed = 1;
            } else if (first >= 0xE0 && first <= 0xEF) {
                needed = 2;
                if (first == 0xE0) {
                    minSecond = 0xA0;
                } else if (first == 0xED) {
                    maxSecond = 0x9F;
                }
            } else if (first >= 0xF0 && first <= 0xF4) {
                needed = 3;
                if (first == 0xF0) {
                    minSecond = 0x90;
                } else if (first == 0xF4) {
                    maxSecond = 0x8F;
                }
            } else {
                return false;
            }
            for (int offset = 1; offset <= needed; offset++) {
                if (index + offset >= bytes.length) {
                    return true;
                }
                int next = bytes[index + offset] & 0xFF;
                if (offset == 1) {
                    if (next < minSecond || next > maxSecond) {
                        return false;
                    }
                } else if (next < 0x80 || next > 0xBF) {
                    return false;
                }
            }
            index += needed + 1;
        }
        return false;
    }

    private static boolean isPlausibleGb18030(byte[] bytes, String text) {
        int firstCodePoint = -1;
        boolean singleRepeated = true;
        int offset = 0;
        int codePointCount = 0;
        while (offset < text.length()) {
            int codePoint = text.codePointAt(offset);
            offset += Character.charCount(codePoint);
            codePointCount++;
            int type = Character.getType(codePoint);
            if (type == Character.PRIVATE_USE || type == Character.UNASSIGNED
                    || !Character.isDefined(codePoint)) {
                return false;
            }
            if ((codePoint >= 0xFDD0 && codePoint <= 0xFDEF)
                    || (codePoint & 0xFFFF) == 0xFFFE
                    || (codePoint & 0xFFFF) == 0xFFFF) {
                return false;
            }
            if (firstCodePoint < 0) {
                firstCodePoint = codePoint;
            } else if (codePoint != firstCodePoint) {
                singleRepeated = false;
            }
        }
        if (singleRepeated && firstCodePoint >= 0
                && codePointCount >= MIN_SUSPICIOUS_SINGLE_CHAR_REPEAT
                && !Character.isWhitespace(firstCodePoint)
                && !isRepeatedGb2312Pair(bytes, codePointCount)) {
            return false;
        }
        return true;
    }

    /**
     * 判断原始字节是否只是同一 GB2312 双字节字符的重复，用于区分合法重复字符（如“哈哈哈哈”）与边界字节伪文本。
     */
    private static boolean isRepeatedGb2312Pair(byte[] bytes, int codePointCount) {
        if (codePointCount <= 0 || bytes.length % codePointCount != 0) {
            return false;
        }
        if (bytes.length / codePointCount != 2) {
            return false;
        }
        int lead = bytes[0] & 0xFF;
        int trail = bytes[1] & 0xFF;
        if (!isGb2312Lead(lead) || trail < 0xA1 || trail > 0xFE) {
            return false;
        }
        for (int i = 2; i < bytes.length; i += 2) {
            if ((bytes[i] & 0xFF) != lead || (bytes[i + 1] & 0xFF) != trail) {
                return false;
            }
        }
        return true;
    }

    private static boolean isGb2312Lead(int lead) {
        return (lead >= 0xA1 && lead <= 0xA9) || (lead >= 0xB0 && lead <= 0xF7);
    }

    private static boolean isValidText(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\u0000') {
                return false;
            }
            if (c < 0x20 && c != '\t' && c != '\n' && c != '\r' && c != '\f') {
                return false;
            }
            if (c == 0x7F) {
                return false;
            }
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= text.length() || !Character.isLowSurrogate(text.charAt(i + 1))) {
                    return false;
                }
                i++;
            } else if (Character.isLowSurrogate(c)) {
                return false;
            }
            if (c == '\uFFFE' || c == '\uFFFF') {
                return false;
            }
        }
        return true;
    }
}
