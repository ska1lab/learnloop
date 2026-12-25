package cn.learnloop.system.system.service.session;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 会话展示信息脱敏与摘要工具（供个人设备列表与管理端在线会话列表共用）。
 * <p>IP 脱敏规则：IPv4 保留前两段（{@code a.b.*.*}），IPv6 保留前两组（{@code g0:g1:*:*}，回环 {@code ::1} 脱敏为 {@code ::*}）。</p>
 * <p>设备摘要规则：优先解析 User-Agent 为简明浏览器与操作系统组合，绝不透出完整原始 UA。</p>
 */
public final class SessionDisplaySanitizer {

    private static final int MAX_IP_LENGTH = 45;
    private static final int MAX_FALLBACK_DEVICE_LENGTH = 64;
    private static final String UNKNOWN_DEVICE = "未知设备";

    private SessionDisplaySanitizer() {
    }

    /**
     * 对 IPv4 / IPv6 地址进行脱敏；空值或非法格式返回 {@code null}。
     * <p>纯字符串解析，绝不触发 DNS 查询。</p>
     */
    public static String maskIp(String rawIp) {
        if (rawIp == null || rawIp.isBlank()) {
            return null;
        }
        String candidate = rawIp.strip();
        if (candidate.length() > MAX_IP_LENGTH) {
            return null;
        }
        int zoneIdx = candidate.indexOf('%');
        if (zoneIdx >= 0) {
            candidate = candidate.substring(0, zoneIdx);
        }
        if (candidate.isEmpty()) {
            return null;
        }

        if (candidate.indexOf(':') < 0) {
            int[] ipv4 = parseIpv4(candidate);
            if (ipv4 == null) {
                return null;
            }
            return ipv4[0] + "." + ipv4[1] + ".*.*";
        }

        int[] groups = parseIpv6(candidate);
        if (groups == null) {
            return null;
        }

        // IPv4-mapped IPv6 (::ffff:a.b.c.d)
        if (isIpv4MappedIpv6(groups)) {
            int a = (groups[6] >> 8) & 0xFF;
            int b = groups[6] & 0xFF;
            return a + "." + b + ".*.*";
        }

        // IPv6 loopback (::1)
        if (isIpv6Loopback(groups)) {
            return "::*";
        }

        return Integer.toHexString(groups[0]) + ":" + Integer.toHexString(groups[1]) + ":*:*";
    }

    /**
     * 生成简明可读的设备摘要（如 {@code Chrome · Windows}），避免暴露原始长 User-Agent。
     */
    public static String summarizeDevice(String deviceInfo, String userAgent) {
        String source = (userAgent != null && !userAgent.isBlank()) ? userAgent : deviceInfo;
        if (source != null && !source.isBlank()) {
            String browser = detectBrowser(source);
            String os = detectOs(source);
            if (browser != null && os != null) {
                return browser + " · " + os;
            }
            if (browser != null) {
                return browser;
            }
            if (os != null) {
                return os;
            }
        }

        if (deviceInfo != null && !deviceInfo.isBlank()) {
            String cleaned = stripControlChars(deviceInfo.strip());
            if (!cleaned.isEmpty()) {
                return cleaned.length() <= MAX_FALLBACK_DEVICE_LENGTH
                        ? cleaned
                        : cleaned.substring(0, MAX_FALLBACK_DEVICE_LENGTH);
            }
        }
        return UNKNOWN_DEVICE;
    }

    private static String detectBrowser(String ua) {
        String lower = ua.toLowerCase(Locale.ROOT);
        if (lower.contains("edg/") || lower.contains("edge/")) {
            return "Edge";
        }
        if (lower.contains("opr/") || lower.contains("opera/")) {
            return "Opera";
        }
        if (lower.contains("firefox/")) {
            return "Firefox";
        }
        if (lower.contains("chrome/") || lower.contains("crios/")) {
            return "Chrome";
        }
        if (lower.contains("safari/")) {
            return "Safari";
        }
        if (lower.contains("java-http-client")) {
            return "Java HttpClient";
        }
        if (lower.contains("curl/")) {
            return "curl";
        }
        return null;
    }

    private static String detectOs(String ua) {
        String lower = ua.toLowerCase(Locale.ROOT);
        if (lower.contains("iphone") || lower.contains("ipad") || lower.contains("ipod")) {
            return "iOS";
        }
        if (lower.contains("android")) {
            return "Android";
        }
        if (lower.contains("windows")) {
            return "Windows";
        }
        if (lower.contains("macintosh") || lower.contains("mac os x")) {
            return "macOS";
        }
        if (lower.contains("linux")) {
            return "Linux";
        }
        return null;
    }

    private static String stripControlChars(String value) {
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (!Character.isISOControl(ch)) {
                sb.append(ch);
            }
        }
        return sb.toString().strip();
    }

    private static int[] parseIpv4(String input) {
        String[] parts = input.split("\\.", -1);
        if (parts.length != 4) {
            return null;
        }
        int[] octets = new int[4];
        for (int i = 0; i < 4; i++) {
            String part = parts[i];
            if (part.isEmpty() || part.length() > 3) {
                return null;
            }
            int value = 0;
            for (int j = 0; j < part.length(); j++) {
                char c = part.charAt(j);
                if (c < '0' || c > '9') {
                    return null;
                }
                value = value * 10 + (c - '0');
            }
            if (value > 255) {
                return null;
            }
            octets[i] = value;
        }
        return octets;
    }

    private static int[] parseIpv6(String input) {
        int doubleColonIdx = input.indexOf("::");
        if (doubleColonIdx >= 0 && input.indexOf("::", doubleColonIdx + 2) >= 0) {
            return null;
        }

        List<Integer> head = new ArrayList<>(8);
        List<Integer> tail = new ArrayList<>(8);
        if (doubleColonIdx >= 0) {
            String left = input.substring(0, doubleColonIdx);
            String right = input.substring(doubleColonIdx + 2);
            if (!left.isEmpty() && !parseIpv6Side(left, head, false)) {
                return null;
            }
            if (!right.isEmpty() && !parseIpv6Side(right, tail, true)) {
                return null;
            }
            int missing = 8 - head.size() - tail.size();
            if (missing < 1) {
                return null;
            }
            int[] groups = new int[8];
            int idx = 0;
            for (int g : head) {
                groups[idx++] = g;
            }
            idx += missing;
            for (int g : tail) {
                groups[idx++] = g;
            }
            return groups;
        }

        if (!parseIpv6Side(input, head, true) || head.size() != 8) {
            return null;
        }
        int[] groups = new int[8];
        for (int i = 0; i < 8; i++) {
            groups[i] = head.get(i);
        }
        return groups;
    }

    private static boolean parseIpv6Side(String side, List<Integer> target, boolean allowIpv4Tail) {
        String[] parts = side.split(":", -1);
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (part.isEmpty()) {
                return false;
            }
            if (part.indexOf('.') >= 0) {
                if (!allowIpv4Tail || i != parts.length - 1) {
                    return false;
                }
                int[] ipv4 = parseIpv4(part);
                if (ipv4 == null) {
                    return false;
                }
                target.add((ipv4[0] << 8) | ipv4[1]);
                target.add((ipv4[2] << 8) | ipv4[3]);
                continue;
            }
            if (part.length() > 4) {
                return false;
            }
            int value = 0;
            for (int j = 0; j < part.length(); j++) {
                int digit = Character.digit(part.charAt(j), 16);
                if (digit < 0) {
                    return false;
                }
                value = (value << 4) | digit;
            }
            target.add(value);
        }
        return true;
    }

    private static boolean isIpv4MappedIpv6(int[] groups) {
        for (int i = 0; i < 5; i++) {
            if (groups[i] != 0) {
                return false;
            }
        }
        return groups[5] == 0xFFFF;
    }

    private static boolean isIpv6Loopback(int[] groups) {
        for (int i = 0; i < 7; i++) {
            if (groups[i] != 0) {
                return false;
            }
        }
        return groups[7] == 1;
    }
}
