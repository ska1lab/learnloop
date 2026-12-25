package cn.learnloop.system.course.invitation;

import cn.learnloop.system.course.service.invitation.CourseInvitationCodeCodec;
import cn.learnloop.system.course.service.invitation.CourseInvitationProperties;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CourseInvitationCodeCodecTest {

    private static final Set<Character> AMBIGUOUS = Set.of('0', 'O', '1', 'I', 'L');

    private CourseInvitationCodeCodec codecWithSecret(String secret) {
        CourseInvitationProperties props = new CourseInvitationProperties();
        props.setVerifierSecret(secret);
        return new CourseInvitationCodeCodec(props);
    }

    @Test
    void generatesEightCharUnambiguousUppercaseCodes() {
        CourseInvitationCodeCodec codec = codecWithSecret("unit-test-invitation-secret-at-least-32-bytes!");
        for (int i = 0; i < 200; i++) {
            String code = codec.generateCode();
            assertEquals(8, code.length());
            assertTrue(codec.isValidFormat(code));
            for (char c : code.toCharArray()) {
                assertFalse(AMBIGUOUS.contains(c), "Must exclude ambiguous character: " + c);
            }
        }
    }

    @Test
    void normalizesCaseAndWhitespaceAndValidatesFormat() {
        CourseInvitationCodeCodec codec = codecWithSecret("unit-test-invitation-secret-at-least-32-bytes!");
        assertEquals("ABCD2345", codec.normalize("  abcd2345  "));
        assertTrue(codec.isValidFormat("ABCD2345"));
        assertFalse(codec.isValidFormat("ABCD234"));
        assertFalse(codec.isValidFormat("ABCD23456"));
        assertFalse(codec.isValidFormat("ABCD2340"));
        assertFalse(codec.isValidFormat("ABCD234O"));
        assertFalse(codec.isValidFormat("ABCD2341"));
        assertFalse(codec.isValidFormat("ABCD234I"));
        assertFalse(codec.isValidFormat("ABCD234L"));
        assertFalse(codec.isValidFormat("ABCD-345"));
    }

    @Test
    void computesDeterministicSecretKeyedHmacHexAndMasksMiddle() {
        CourseInvitationCodeCodec codec1 = codecWithSecret("unit-test-invitation-secret-alpha-32-bytes!");
        CourseInvitationCodeCodec codec2 = codecWithSecret("unit-test-invitation-secret-beta--32-bytes!");

        String v1 = codec1.computeVerifier("AB23CD89");
        assertEquals(64, v1.length());
        assertTrue(v1.matches("[0-9a-f]{64}"));
        assertEquals(v1, codec1.computeVerifier("AB23CD89"));
        assertNotEquals(v1, codec2.computeVerifier("AB23CD89"));
        assertNotEquals(v1, codec1.computeVerifier("AB23CD88"));

        assertEquals("AB****89", codec1.mask("AB23CD89"));
    }

    @Test
    void failsClosedWhenSecretIsBlank() {
        CourseInvitationCodeCodec codec = codecWithSecret("   ");
        assertThrows(IllegalStateException.class, () -> codec.computeVerifier("AB23CD89"));
    }
}
