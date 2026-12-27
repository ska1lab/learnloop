package cn.learnloop.system.ai.service.model;

import cn.learnloop.system.ai.config.AiProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 模型服务出站策略。
 * <p>保存、构建客户端与实际请求三阶段统一校验：目标必须匹配部署方批准的 {@code origin + 路径前缀}；
 * 默认只允许 HTTPS 公网目标；{@code allow-local-targets=true} 时仅允许白名单内显式本地/私网目标（仅非生产）；
 * 云元数据/链路本地与保留地址始终阻断。实际建连前对 DNS 解析出的全部地址逐一复核以防重绑定。</p>
 */
@Slf4j
@Component
public class AiOutboundPolicy {

    private final List<NormalizedTarget> approvedTargets;
    private final boolean allowLocalTargets;
    private final HostResolver hostResolver;

    @Autowired
    public AiOutboundPolicy(AiProperties properties) {
        this(
                properties.getOutbound() != null ? properties.getOutbound().getApprovedTargets() : List.of(),
                properties.getOutbound() != null && properties.getOutbound().isAllowLocalTargets(),
                AiOutboundPolicy::defaultResolve
        );
    }

    public AiOutboundPolicy(List<String> approvedTargets, boolean allowLocalTargets) {
        this(approvedTargets, allowLocalTargets, AiOutboundPolicy::defaultResolve);
    }

    public AiOutboundPolicy(List<String> approvedTargets, boolean allowLocalTargets, HostResolver hostResolver) {
        this.allowLocalTargets = allowLocalTargets;
        this.hostResolver = hostResolver == null ? AiOutboundPolicy::defaultResolve : hostResolver;
        Set<NormalizedTarget> parsed = new LinkedHashSet<>();
        if (approvedTargets != null) {
            for (String raw : approvedTargets) {
                NormalizedTarget target = normalize(raw);
                if (target == null) {
                    continue;
                }
                if (!allowLocalTargets && !"https".equals(target.scheme())) {
                    continue;
                }
                if (!hostRuntimeReachableByConfig(target.host(), allowLocalTargets)) {
                    continue;
                }
                parsed.add(target);
            }
        }
        this.approvedTargets = List.copyOf(new ArrayList<>(parsed));
        if (approvedTargets != null) {
            long configured = approvedTargets.stream().filter(s -> s != null && !s.isBlank()).count();
            if (configured > parsed.size()) {
                log.warn("[ai][outbound] ignored {} invalid or disallowed approved target entries", configured - parsed.size());
            }
        }
    }

    private static List<InetAddress> defaultResolve(String host) throws UnknownHostException {
        return List.of(InetAddress.getAllByName(host));
    }

    public boolean isAllowLocalTargets() {
        return allowLocalTargets;
    }

    public List<NormalizedTarget> getApprovedTargets() {
        return approvedTargets;
    }

    /**
     * 保存配置/版本时校验并返回规范化后的 base URL。
     */
    public String validateForSave(String rawBaseUrl) {
        NormalizedTarget target = normalize(rawBaseUrl);
        if (target == null) {
            throw new AiTargetRejectedException(AiTargetRejectedException.Reason.INVALID_URL);
        }
        if (!matchesApproved(target)) {
            throw new AiTargetRejectedException(AiTargetRejectedException.Reason.NOT_APPROVED);
        }
        if (!allowLocalTargets && ("localhost".equals(target.host()) || target.host().endsWith(".localhost"))) {
            throw new AiTargetRejectedException(AiTargetRejectedException.Reason.NOT_APPROVED);
        }
        if (AiAddressRules.isLiteral(target.host())) {
            InetAddress literal = AiAddressRules.parseLiteral(target.host());
            if (literal == null || AiAddressRules.classify(literal) == AiAddressRules.Category.BLOCKED) {
                throw new AiTargetRejectedException(AiTargetRejectedException.Reason.FORBIDDEN_ADDRESS);
            }
            if (!AiAddressRules.isAllowed(literal, allowLocalTargets)) {
                throw new AiTargetRejectedException(AiTargetRejectedException.Reason.NOT_APPROVED);
            }
        }
        return target.normalizedUrl();
    }

    /**
     * 免密目标仅允许在显式开启本地目标时用于获批的本地字面量/回环/私网地址或 localhost。
     */
    public void validateKeylessAllowed(String rawBaseUrl) {
        NormalizedTarget target = normalize(rawBaseUrl);
        if (target == null || !matchesApproved(target)) {
            throw new AiTargetRejectedException(AiTargetRejectedException.Reason.NOT_APPROVED);
        }
        if (!allowLocalTargets) {
            throw new AiTargetRejectedException(AiTargetRejectedException.Reason.KEYLESS_NOT_ALLOWED);
        }
        boolean localHostname = "localhost".equals(target.host());
        boolean localLiteral = false;
        if (AiAddressRules.isLiteral(target.host())) {
            InetAddress literal = AiAddressRules.parseLiteral(target.host());
            localLiteral = literal != null && AiAddressRules.classify(literal) == AiAddressRules.Category.LOCAL_ONLY;
        }
        if (!localHostname && !localLiteral) {
            throw new AiTargetRejectedException(AiTargetRejectedException.Reason.KEYLESS_NOT_ALLOWED);
        }
    }

    /**
     * 运行时校验实际请求 URL 必须仍在批准范围与该版本 base URL 之下。
     */
    public void assertRequestAllowed(String normalizedBaseUrl, String requestUrl) {
        NormalizedTarget base = normalize(normalizedBaseUrl);
        NormalizedTarget request = normalize(requestUrl);
        if (base == null || request == null || !matchesApproved(request)) {
            throw new AiOutboundBlockedException();
        }
        if (!allowLocalTargets && !"https".equals(request.scheme())) {
            throw new AiOutboundBlockedException();
        }
        if (!"https".equals(base.scheme()) && !"http".equals(base.scheme())) {
            throw new AiOutboundBlockedException();
        }
        if (!isUnderBase(base, request)) {
            throw new AiOutboundBlockedException();
        }
        if (!allowLocalTargets && ("localhost".equals(request.host()) || request.host().endsWith(".localhost"))) {
            throw new AiOutboundBlockedException();
        }
        if (AiAddressRules.isLiteral(request.host())) {
            InetAddress literal = AiAddressRules.parseLiteral(request.host());
            if (literal == null || !AiAddressRules.isAllowed(literal, allowLocalTargets)) {
                throw new AiOutboundBlockedException();
            }
        }
    }

    /**
     * 建连前解析主机全部地址并逐一校验；任一地址不合规即整体拒绝。
     */
    public List<InetAddress> resolveAndValidate(String host) throws UnknownHostException {
        String normalizedHost = AiAddressRules.normalizeHostKey(host);
        List<InetAddress> addresses = hostResolver.resolveAll(normalizedHost);
        if (addresses == null || addresses.isEmpty()) {
            throw new UnknownHostException(normalizedHost);
        }
        for (InetAddress address : addresses) {
            if (address == null || !AiAddressRules.isAllowed(address, allowLocalTargets)) {
                throw new AiOutboundBlockedException();
            }
        }
        return List.copyOf(addresses);
    }

    public boolean matchesApproved(NormalizedTarget target) {
        for (NormalizedTarget approved : approvedTargets) {
            if (isUnderBase(approved, target)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isUnderBase(NormalizedTarget base, NormalizedTarget request) {
        if (!base.scheme().equals(request.scheme())
                || !base.host().equals(request.host())
                || base.effectivePort() != request.effectivePort()) {
            return false;
        }
        if (base.path().isEmpty()) {
            return true;
        }
        return request.path().equals(base.path()) || request.path().startsWith(base.path() + "/");
    }

    private static boolean hostRuntimeReachableByConfig(String host, boolean allowLocalTargets) {
        if ("localhost".equals(host) || host.endsWith(".localhost")) {
            return allowLocalTargets;
        }
        if (AiAddressRules.isLiteral(host)) {
            InetAddress literal = AiAddressRules.parseLiteral(host);
            return literal != null && AiAddressRules.isAllowed(literal, allowLocalTargets);
        }
        return true;
    }

    /**
     * 规范化并校验 URL 结构；非法返回 null。规则：http/https、无 userinfo/query/fragment/百分号编码/反斜杠/空白/控制字符、
     * 无点段与双斜杠路径、无通配符，去掉默认端口与尾部斜杠。
     */
    public static NormalizedTarget normalize(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.strip();
        if (trimmed.isEmpty() || trimmed.length() > 512) {
            return null;
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c <= 0x20 || c == 0x7F || c == '\\' || c == '%' || c == '?' || c == '#') {
                return null;
            }
        }
        URI uri;
        try {
            uri = new URI(trimmed);
        } catch (URISyntaxException ex) {
            return null;
        }
        if (!uri.isAbsolute()) {
            return null;
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            return null;
        }
        String rawAuthority = uri.getRawAuthority();
        if (rawAuthority == null || rawAuthority.isEmpty() || rawAuthority.contains("@")) {
            return null;
        }
        if (uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null) {
            return null;
        }
        if (rawAuthority.endsWith(":")) {
            return null;
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            return null;
        }
        host = host.toLowerCase(Locale.ROOT);
        if (host.contains("*") || host.contains("/") || host.contains("@") || host.endsWith(".")) {
            return null;
        }
        int explicitPort = uri.getPort();
        int defaultPort = "https".equals(scheme) ? 443 : 80;
        if (explicitPort != -1 && (explicitPort < 1 || explicitPort > 65535)) {
            return null;
        }
        int effectivePort = explicitPort == -1 ? defaultPort : explicitPort;
        String rawPath = uri.getRawPath();
        String path = rawPath == null ? "" : rawPath;
        if (!path.isEmpty()) {
            if (!path.startsWith("/")) {
                return null;
            }
            if (path.endsWith("/")) {
                path = path.substring(0, path.length() - 1);
            }
            if (path.contains("//")) {
                return null;
            }
            for (String segment : path.split("/")) {
                if (".".equals(segment) || "..".equals(segment)) {
                    return null;
                }
            }
        }
        String authority = host + (explicitPort != -1 && explicitPort != defaultPort ? ":" + explicitPort : "");
        String normalizedUrl = scheme + "://" + authority + path;
        return new NormalizedTarget(scheme, host, effectivePort, path, normalizedUrl);
    }

    public record NormalizedTarget(String scheme, String host, int effectivePort, String path, String normalizedUrl) {
    }
}
