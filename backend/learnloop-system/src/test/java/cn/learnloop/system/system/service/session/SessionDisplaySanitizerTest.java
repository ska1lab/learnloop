package cn.learnloop.system.system.service.session;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SessionDisplaySanitizerTest {

    @Test
    void masksIpv4AndIpv6AddressesWithoutExposingHostSegments() {
        assertEquals("192.168.*.*", SessionDisplaySanitizer.maskIp("192.168.1.42"));
        assertEquals("127.0.*.*", SessionDisplaySanitizer.maskIp(" 127.0.0.1 "));
        assertEquals("10.20.*.*", SessionDisplaySanitizer.maskIp("10.20.30.40"));
        assertEquals("2001:db8:*:*", SessionDisplaySanitizer.maskIp("2001:db8::1"));
        assertEquals("2001:db8:*:*", SessionDisplaySanitizer.maskIp("2001:0db8:0000:0000:0000:ff00:0042:8329"));
        assertEquals("fe80:0:*:*", SessionDisplaySanitizer.maskIp("fe80::1%eth0"));
        assertEquals("::*", SessionDisplaySanitizer.maskIp("::1"));
        assertEquals("192.168.*.*", SessionDisplaySanitizer.maskIp("::ffff:192.168.1.99"));
    }

    @Test
    void returnsNullForEmptyOrMalformedIpAddresses() {
        assertNull(SessionDisplaySanitizer.maskIp(null));
        assertNull(SessionDisplaySanitizer.maskIp(""));
        assertNull(SessionDisplaySanitizer.maskIp("   "));
        assertNull(SessionDisplaySanitizer.maskIp("999.1.2.3"));
        assertNull(SessionDisplaySanitizer.maskIp("not-an-ip"));
        assertNull(SessionDisplaySanitizer.maskIp("2001:::1"));
        assertNull(SessionDisplaySanitizer.maskIp("12345"));
    }

    @Test
    void summarizesUserAgentIntoReadableBrowserAndOsPairs() {
        assertEquals("Chrome · Windows", SessionDisplaySanitizer.summarizeDevice(
                null,
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36"
        ));
        assertEquals("Edge · Windows", SessionDisplaySanitizer.summarizeDevice(
                null,
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0"
        ));
        assertEquals("Safari · iOS", SessionDisplaySanitizer.summarizeDevice(
                null,
                "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 Version/18.0 Mobile/15E148 Safari/604.1"
        ));
        assertEquals("Chrome · Android", SessionDisplaySanitizer.summarizeDevice(
                null,
                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36"
        ));
        assertEquals("Firefox · Linux", SessionDisplaySanitizer.summarizeDevice(
                null,
                "Mozilla/5.0 (X11; Linux x86_64; rv:132.0) Gecko/20100101 Firefox/132.0"
        ));
        assertEquals("Safari · macOS", SessionDisplaySanitizer.summarizeDevice(
                null,
                "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_7) AppleWebKit/605.1.15 Version/18.0 Safari/605.1.15"
        ));
        assertEquals("Java HttpClient", SessionDisplaySanitizer.summarizeDevice(null, "Java-http-client/21.0.5"));
    }

    @Test
    void fallsBackToSanitizedTruncatedDeviceInfoOrUnknownDevice() {
        String longDevice = "CustomDevice-" + "x".repeat(90);
        String summary = SessionDisplaySanitizer.summarizeDevice(longDevice, "UnrecognizedAgent/1.0");
        assertEquals(64, summary.length());
        assertEquals("未知设备", SessionDisplaySanitizer.summarizeDevice(null, null));
        assertEquals("未知设备", SessionDisplaySanitizer.summarizeDevice("   ", "   "));
        assertEquals("Office-PC", SessionDisplaySanitizer.summarizeDevice("Office-PC\u0007", ""));
    }
}
