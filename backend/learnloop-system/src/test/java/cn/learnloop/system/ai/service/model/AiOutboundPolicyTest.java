package cn.learnloop.system.ai.service.model;

import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiOutboundPolicyTest {

    private static InetAddress ip(String literal) throws UnknownHostException {
        return InetAddress.getByName(literal);
    }

    @Test
    void normalizesValidTargetsAndRejectsUnsafeSyntax() {
        AiOutboundPolicy.NormalizedTarget normalized = AiOutboundPolicy.normalize(" HTTPS://API.Example.com:443/v1/ ");
        assertNotNull(normalized);
        assertEquals("https://api.example.com/v1", normalized.normalizedUrl());
        assertEquals("api.example.com", normalized.host());
        assertEquals(443, normalized.effectivePort());
        assertEquals("/v1", normalized.path());

        assertEquals("https://api.example.com", AiOutboundPolicy.normalize("https://api.example.com/").normalizedUrl());
        assertEquals("http://example.com:8080", AiOutboundPolicy.normalize("http://example.com:8080/").normalizedUrl());

        for (String bad : new String[]{
                null, "", "   ", "ftp://example.com", "https://user@example.com", "https://user:pass@example.com",
                "https://example.com/path?x=1", "https://example.com/#frag", "https://example.com/%2e%2e/",
                "https://example.com\\evil", "https://*.example.com", "https://example.com./",
                "https://example.com/a/../b", "https://example.com//a", "https://example.com:",
                "https://example.com:0", "https://example.com:70000", "https://example.com/a b",
                "https://example.com/a\u0001b", "http:///nohost", "https://exa mple.com",
                "https://example.com/" + "a".repeat(600)
        }) {
            assertNull(AiOutboundPolicy.normalize(bad), "should reject: " + bad);
        }
    }

    @Test
    void enforcesApprovedTargetsAndLocalRulesOnSave() {
        AiOutboundPolicy strict = new AiOutboundPolicy(
                List.of("https://api.example.com/v1", "http://local.example.com"), false);
        assertEquals("https://api.example.com/v1", strict.validateForSave("https://API.EXAMPLE.COM:443/v1/"));
        assertRejected(strict, "https://other.example.com/v1", AiTargetRejectedException.Reason.NOT_APPROVED);
        assertRejected(strict, "http://local.example.com", AiTargetRejectedException.Reason.NOT_APPROVED);
        assertRejected(strict, "https://api.example.com/v2", AiTargetRejectedException.Reason.NOT_APPROVED);
        assertRejected(strict, "https://127.0.0.1/v1", AiTargetRejectedException.Reason.NOT_APPROVED);
        assertRejected(strict, "https://169.254.169.254/latest/meta-data", AiTargetRejectedException.Reason.NOT_APPROVED);
        assertRejected(strict, "ftp://api.example.com", AiTargetRejectedException.Reason.INVALID_URL);
        assertRejected(strict, "not a url", AiTargetRejectedException.Reason.INVALID_URL);

        AiOutboundPolicy local = new AiOutboundPolicy(
                List.of("http://127.0.0.1:18080/v1", "http://10.1.2.3:9000", "https://api.example.com"),
                true);
        assertEquals("http://127.0.0.1:18080/v1", local.validateForSave("http://127.0.0.1:18080/v1/"));
        assertEquals("http://10.1.2.3:9000", local.validateForSave("http://10.1.2.3:9000"));
        assertEquals("https://api.example.com", local.validateForSave("https://api.example.com"));
        assertRejected(local, "http://169.254.169.254/latest", AiTargetRejectedException.Reason.NOT_APPROVED);
        assertThrows(AiTargetRejectedException.class, () -> local.validateForSave("http://192.168.1.10:8000"));

        // 即使 allowLocal=true，阻断地址也不能被配置成批准目标
        AiOutboundPolicy blocked = new AiOutboundPolicy(
                List.of("http://169.254.169.254", "http://0.0.0.0", "http://[fe80::1]"), true);
        assertTrue(blocked.getApprovedTargets().isEmpty());
    }

    @Test
    void keylessAllowedOnlyForApprovedLocalTargetWhenLocalEnabled() {
        AiOutboundPolicy local = new AiOutboundPolicy(
                List.of("http://127.0.0.1:18080/v1", "http://localhost:18080/v1", "https://api.example.com"), true);
        assertDoesNotThrow(() -> local.validateKeylessAllowed("http://127.0.0.1:18080/v1"));
        assertDoesNotThrow(() -> local.validateKeylessAllowed("http://localhost:18080/v1"));
        assertEquals(AiTargetRejectedException.Reason.KEYLESS_NOT_ALLOWED, assertThrows(AiTargetRejectedException.class,
                () -> local.validateKeylessAllowed("https://api.example.com")).getReason());
        assertEquals(AiTargetRejectedException.Reason.NOT_APPROVED, assertThrows(AiTargetRejectedException.class,
                () -> local.validateKeylessAllowed("http://127.0.0.1:18080/v2")).getReason());

        AiOutboundPolicy strict = new AiOutboundPolicy(List.of("http://127.0.0.1:18080/v1"), false);
        assertTrue(strict.getApprovedTargets().isEmpty());
        assertRejected(strict, "http://127.0.0.1:18080/v1", AiTargetRejectedException.Reason.NOT_APPROVED);
        assertThrows(AiTargetRejectedException.class, () -> strict.validateKeylessAllowed("http://127.0.0.1:18080/v1"));
    }

    @Test
    void runtimeRequestChecksBasePathBoundaryAndScheme() {
        AiOutboundPolicy strict = new AiOutboundPolicy(List.of("https://api.example.com/v1"), false);
        assertDoesNotThrow(() -> strict.assertRequestAllowed(
                "https://api.example.com/v1", "https://api.example.com/v1/chat/completions"));
        assertDoesNotThrow(() -> strict.assertRequestAllowed(
                "https://api.example.com/v1", "https://api.example.com/v1/embeddings"));

        assertThrows(AiOutboundBlockedException.class, () -> strict.assertRequestAllowed(
                "https://api.example.com/v1", "https://api.example.com/v10/chat"));
        assertThrows(AiOutboundBlockedException.class, () -> strict.assertRequestAllowed(
                "https://api.example.com/v1", "https://api.example.com/v2/chat"));
        assertThrows(AiOutboundBlockedException.class, () -> strict.assertRequestAllowed(
                "https://api.example.com/v1", "https://evil.example.com/v1/chat"));
        assertThrows(AiOutboundBlockedException.class, () -> strict.assertRequestAllowed(
                "https://api.example.com/v1", "http://api.example.com/v1/chat"));
        assertThrows(AiOutboundBlockedException.class, () -> strict.assertRequestAllowed(
                "https://api.example.com/v1", "https://api.example.com:8443/v1/chat"));

        AiOutboundPolicy local = new AiOutboundPolicy(List.of("http://127.0.0.1:18080/v1"), true);
        assertDoesNotThrow(() -> local.assertRequestAllowed(
                "http://127.0.0.1:18080/v1", "http://127.0.0.1:18080/v1/chat/completions"));
        assertThrows(AiOutboundBlockedException.class, () -> local.assertRequestAllowed(
                "http://127.0.0.1:18080/v1", "http://127.0.0.1:18081/v1/chat/completions"));
    }

    @Test
    void dnsResolutionValidatesAllAddressesToBlockRebinding() throws Exception {
        HostResolver publicResolver = host -> List.of(ip("93.184.216.34"), ip("2606:2800:220:1:248:1893:25c8:1946"));
        AiOutboundPolicy strict = new AiOutboundPolicy(List.of("https://api.example.com"), false, publicResolver);
        assertEquals(2, strict.resolveAndValidate("api.example.com").size());

        HostResolver mixedResolver = host -> List.of(ip("93.184.216.34"), ip("10.0.0.5"));
        AiOutboundPolicy rebinding = new AiOutboundPolicy(List.of("https://api.example.com"), false, mixedResolver);
        assertThrows(AiOutboundBlockedException.class, () -> rebinding.resolveAndValidate("api.example.com"));

        HostResolver metadataResolver = host -> List.of(ip("169.254.169.254"));
        AiOutboundPolicy meta = new AiOutboundPolicy(List.of("https://api.example.com"), true, metadataResolver);
        assertThrows(AiOutboundBlockedException.class, () -> meta.resolveAndValidate("api.example.com"));

        HostResolver privateResolver = host -> List.of(ip("10.0.0.5"));
        AiOutboundPolicy local = new AiOutboundPolicy(List.of("https://api.example.com"), true, privateResolver);
        assertEquals(1, local.resolveAndValidate("api.example.com").size());
        AiOutboundPolicy localDenied = new AiOutboundPolicy(List.of("https://api.example.com"), false, privateResolver);
        assertThrows(AiOutboundBlockedException.class, () -> localDenied.resolveAndValidate("api.example.com"));

        HostResolver emptyResolver = host -> List.of();
        AiOutboundPolicy empty = new AiOutboundPolicy(List.of("https://api.example.com"), false, emptyResolver);
        assertThrows(UnknownHostException.class, () -> empty.resolveAndValidate("api.example.com"));
    }

    @Test
    void ipv6LoopbackIsAllowedOnlyWhenLocalTargetsEnabled() throws Exception {
        assertEquals(AiAddressRules.Category.LOCAL_ONLY, AiAddressRules.classify(ip("::1")));
        assertEquals(AiAddressRules.Category.BLOCKED, AiAddressRules.classify(ip("::")));
        assertEquals(AiAddressRules.Category.BLOCKED, AiAddressRules.classify(ip("::2")));

        String target = "http://[::1]:18080/v1";
        AiOutboundPolicy local = new AiOutboundPolicy(List.of(target), true);
        assertEquals(1, local.getApprovedTargets().size());
        assertEquals(target, local.validateForSave(target + "/"));
        assertDoesNotThrow(() -> local.validateKeylessAllowed(target));
        assertDoesNotThrow(() -> local.assertRequestAllowed(target, target + "/chat/completions"));
        assertEquals(1, local.resolveAndValidate("[::1]").size());

        AiOutboundPolicy strict = new AiOutboundPolicy(List.of(target), false);
        assertTrue(strict.getApprovedTargets().isEmpty());
        assertRejected(strict, target, AiTargetRejectedException.Reason.NOT_APPROVED);
        assertThrows(AiTargetRejectedException.class, () -> strict.validateKeylessAllowed(target));
    }

    private static void assertRejected(AiOutboundPolicy policy, String url, AiTargetRejectedException.Reason reason) {
        AiTargetRejectedException ex = assertThrows(AiTargetRejectedException.class, () -> policy.validateForSave(url));
        assertEquals(reason, ex.getReason());
    }
}
