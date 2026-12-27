package cn.learnloop.system.ai.service.model;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 模型出站 IP 地址分类规则。
 * <p>{@link Category#BLOCKED} 始终拒绝（云元数据/链路本地、未指定、组播、保留与文档地址、嵌入式 IPv4 转换段）；
 * {@link Category#LOCAL_ONLY} 仅在显式开启 {@code allow-local-targets=true} 时允许（回环、RFC1918/ULA 私网、CGNAT）；
 * {@link Category#PUBLIC} 公网地址始终允许。</p>
 */
public final class AiAddressRules {

    private static final Pattern IPV4_LITERAL = Pattern.compile("^\\d{1,3}(\\.\\d{1,3}){3}$");

    private AiAddressRules() {
    }

    public enum Category {
        PUBLIC,
        LOCAL_ONLY,
        BLOCKED
    }

    public static Category classify(InetAddress address) {
        byte[] raw = address.getAddress();
        if (raw.length == 4) {
            return classifyV4(raw);
        }
        if (raw.length == 16) {
            if (isV4Mapped(raw)) {
                byte[] v4 = new byte[]{raw[12], raw[13], raw[14], raw[15]};
                return classifyV4(v4);
            }
            return classifyV6(raw);
        }
        return Category.BLOCKED;
    }

    private static Category classifyV4(byte[] b) {
        long v = ((b[0] & 0xFFL) << 24) | ((b[1] & 0xFFL) << 16) | ((b[2] & 0xFFL) << 8) | (b[3] & 0xFFL);
        // Always blocked
        if (in(v, 0x00000000L, 8)) return Category.BLOCKED;   // 0.0.0.0/8
        if (in(v, 0xA9FE0000L, 16)) return Category.BLOCKED;  // 169.254.0.0/16 link-local / cloud metadata
        if (in(v, 0xC0000000L, 24)) return Category.BLOCKED;  // 192.0.0.0/24 IETF protocol assignments
        if (in(v, 0xC0000200L, 24)) return Category.BLOCKED;  // 192.0.2.0/24 TEST-NET-1
        if (in(v, 0xC0586300L, 24)) return Category.BLOCKED;  // 192.88.99.0/24 6to4 relay
        if (in(v, 0xC6120000L, 15)) return Category.BLOCKED;  // 198.18.0.0/15 benchmark
        if (in(v, 0xC6336400L, 24)) return Category.BLOCKED;  // 198.51.100.0/24 TEST-NET-2
        if (in(v, 0xCB007100L, 24)) return Category.BLOCKED;  // 203.0.113.0/24 TEST-NET-3
        if (in(v, 0xE0000000L, 4)) return Category.BLOCKED;   // 224.0.0.0/4 multicast
        if (in(v, 0xF0000000L, 4)) return Category.BLOCKED;   // 240.0.0.0/4 reserved + broadcast
        // Local-only
        if (in(v, 0x7F000000L, 8)) return Category.LOCAL_ONLY;   // 127.0.0.0/8 loopback
        if (in(v, 0x0A000000L, 8)) return Category.LOCAL_ONLY;   // 10.0.0.0/8
        if (in(v, 0xAC100000L, 12)) return Category.LOCAL_ONLY;  // 172.16.0.0/12
        if (in(v, 0xC0A80000L, 16)) return Category.LOCAL_ONLY;  // 192.168.0.0/16
        if (in(v, 0x64400000L, 10)) return Category.LOCAL_ONLY;  // 100.64.0.0/10 CGNAT
        return Category.PUBLIC;
    }

    private static Category classifyV6(byte[] b) {
        // :: (unspecified) 与 ::/96 IPv4-compatible（已废弃）始终阻断；::1 回环仅在本地目标开启时允许
        if (allZeroRange(b, 0, 14)) {
            return b[15] == 1 ? Category.LOCAL_ONLY : Category.BLOCKED;
        }
        // ::/96 IPv4-compatible (deprecated) -> block
        if (allZeroRange(b, 0, 11)) return Category.BLOCKED;
        // 64:ff9b::/96 NAT64 -> block
        if ((b[0] & 0xFF) == 0x00 && (b[1] & 0xFF) == 0x64 && (b[2] & 0xFF) == 0xFF && (b[3] & 0xFF) == 0x9B
                && allZeroRange(b, 4, 11)) {
            return Category.BLOCKED;
        }
        // 2002::/16 6to4 -> block
        if ((b[0] & 0xFF) == 0x20 && (b[1] & 0xFF) == 0x02) return Category.BLOCKED;
        // 2001::/32 Teredo -> block
        if ((b[0] & 0xFF) == 0x20 && (b[1] & 0xFF) == 0x01 && b[2] == 0 && b[3] == 0) return Category.BLOCKED;
        // 2001:db8::/32 documentation -> block
        if ((b[0] & 0xFF) == 0x20 && (b[1] & 0xFF) == 0x01 && (b[2] & 0xFF) == 0x0D && (b[3] & 0xFF) == 0xB8) {
            return Category.BLOCKED;
        }
        // 2001:2::/48 benchmarking -> block
        if ((b[0] & 0xFF) == 0x20 && (b[1] & 0xFF) == 0x01 && b[2] == 0 && b[3] == 0x02) return Category.BLOCKED;
        // 2001:10::/28 ORCHID -> block
        if ((b[0] & 0xFF) == 0x20 && (b[1] & 0xFF) == 0x01 && b[2] == 0x00 && (b[3] & 0xF0) == 0x10) {
            return Category.BLOCKED;
        }
        // ff00::/8 multicast -> block
        if ((b[0] & 0xFF) == 0xFF) return Category.BLOCKED;
        // fe80::/10 link-local -> block
        if ((b[0] & 0xFF) == 0xFE && (b[1] & 0xC0) == 0x80) return Category.BLOCKED;
        // fc00::/7 unique local
        if ((b[0] & 0xFE) == 0xFC) return Category.LOCAL_ONLY;
        // fec0::/10 site-local (deprecated)
        if ((b[0] & 0xFF) == 0xFE && (b[1] & 0xC0) == 0xC0) return Category.LOCAL_ONLY;
        return Category.PUBLIC;
    }

    private static boolean in(long value, long base, int prefixBits) {
        long mask = prefixBits == 0 ? 0L : (0xFFFFFFFFL << (32 - prefixBits)) & 0xFFFFFFFFL;
        return (value & mask) == (base & mask);
    }

    private static boolean isV4Mapped(byte[] b) {
        if (!allZeroRange(b, 0, 9)) return false;
        return (b[10] & 0xFF) == 0xFF && (b[11] & 0xFF) == 0xFF;
    }

    private static boolean allZeroRange(byte[] b, int fromInclusive, int toInclusive) {
        for (int i = fromInclusive; i <= toInclusive; i++) {
            if (b[i] != 0) return false;
        }
        return true;
    }

    public static boolean isAllowed(InetAddress address, boolean allowLocalTargets) {
        Category category = classify(address);
        if (category == Category.BLOCKED) {
            return false;
        }
        if (category == Category.PUBLIC) {
            return true;
        }
        return allowLocalTargets;
    }

    public static boolean isLiteral(String host) {
        if (host == null || host.isEmpty()) {
            return false;
        }
        if (host.startsWith("[") && host.endsWith("]")) {
            return true;
        }
        if (!IPV4_LITERAL.matcher(host).matches()) {
            return false;
        }
        for (String part : host.split("\\.")) {
            if (Integer.parseInt(part) > 255) {
                return false;
            }
        }
        return true;
    }

    /**
     * 解析字面量 IP（IPv4 或方括号/非方括号 IPv6），不触发 DNS；非字面量返回 null。
     */
    public static InetAddress parseLiteral(String host) {
        if (!isLiteral(host)) {
            return null;
        }
        String raw = host;
        if (raw.startsWith("[") && raw.endsWith("]")) {
            raw = raw.substring(1, raw.length() - 1);
        }
        try {
            // IPv6 字面量不会触发 DNS；IPv4 已由正则与分段范围校验。
            InetAddress address = InetAddress.getByName(raw);
            if (raw.contains(":")) {
                return address instanceof Inet6Address ? address : null;
            }
            return address instanceof Inet4Address ? address : null;
        } catch (UnknownHostException ex) {
            return null;
        }
    }

    public static String normalizeHostKey(String host) {
        if (host == null) return "";
        String h = host.trim().toLowerCase(Locale.ROOT);
        if (h.startsWith("[") && h.endsWith("]")) {
            return h.substring(1, h.length() - 1);
        }
        return h;
    }
}
