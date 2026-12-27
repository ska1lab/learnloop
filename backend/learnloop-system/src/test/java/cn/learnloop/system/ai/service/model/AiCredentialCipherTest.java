package cn.learnloop.system.ai.service.model;

import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiCredentialCipherTest {

    private static String randomKeyBase64() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    private static String ring(String version, String key) {
        return version + ":" + key;
    }

    @Test
    void encryptsAndDecryptsWithBoundAadAndMask() {
        String key = randomKeyBase64();
        AiCredentialCipher cipher = new AiCredentialCipher(ring("v1", key), "v1");
        assertTrue(cipher.isConfigured());

        EncryptedCredential encrypted = cipher.encrypt("CHAT", 12L, 3, "  sk-test-secret-value-9876  ");
        assertEquals("v1", encrypted.keyVersion());
        assertEquals("****9876", encrypted.mask());
        assertFalse(encrypted.ciphertext().contains("sk-test"));
        assertEquals("sk-test-secret-value-9876",
                cipher.decrypt("CHAT", 12L, 3, encrypted.ciphertext(), encrypted.nonce(), encrypted.keyVersion()));

        EncryptedCredential second = cipher.encrypt("CHAT", 12L, 3, "sk-test-secret-value-9876");
        assertNotEquals(encrypted.ciphertext(), second.ciphertext());
        assertNotEquals(encrypted.nonce(), second.nonce());
    }

    @Test
    void rejectsTamperedCiphertextAndMismatchedAad() {
        String key = randomKeyBase64();
        AiCredentialCipher cipher = new AiCredentialCipher(ring("v1", key), "v1");
        EncryptedCredential encrypted = cipher.encrypt("CHAT", 7L, 1, "sk-abcdefghij1234");

        char[] chars = encrypted.ciphertext().toCharArray();
        chars[0] = chars[0] == 'A' ? 'B' : 'A';
        String tampered = new String(chars);
        assertThrows(AiCredentialUnavailableException.class,
                () -> cipher.decrypt("CHAT", 7L, 1, tampered, encrypted.nonce(), encrypted.keyVersion()));

        assertThrows(AiCredentialUnavailableException.class,
                () -> cipher.decrypt("EMBEDDING", 7L, 1, encrypted.ciphertext(), encrypted.nonce(), encrypted.keyVersion()));
        assertThrows(AiCredentialUnavailableException.class,
                () -> cipher.decrypt("CHAT", 8L, 1, encrypted.ciphertext(), encrypted.nonce(), encrypted.keyVersion()));
        assertThrows(AiCredentialUnavailableException.class,
                () -> cipher.decrypt("CHAT", 7L, 2, encrypted.ciphertext(), encrypted.nonce(), encrypted.keyVersion()));

        EncryptedCredential reencrypted = cipher.reencrypt("CHAT", 7L, 1, 2,
                encrypted.ciphertext(), encrypted.nonce(), encrypted.keyVersion());
        assertNotEquals(encrypted.ciphertext(), reencrypted.ciphertext());
        assertNotEquals(encrypted.nonce(), reencrypted.nonce());
        assertEquals("sk-abcdefghij1234",
                cipher.decrypt("CHAT", 7L, 2, reencrypted.ciphertext(), reencrypted.nonce(), reencrypted.keyVersion()));
        assertThrows(AiCredentialUnavailableException.class,
                () -> cipher.decrypt("CHAT", 7L, 1, reencrypted.ciphertext(), reencrypted.nonce(), reencrypted.keyVersion()));
        assertThrows(AiCredentialUnavailableException.class,
                () -> cipher.reencrypt("CHAT", 7L, 3, 4, encrypted.ciphertext(), encrypted.nonce(), encrypted.keyVersion()));

        AiCredentialCipher otherCipher = new AiCredentialCipher(ring("v1", randomKeyBase64()), "v1");
        assertThrows(AiCredentialUnavailableException.class,
                () -> otherCipher.decrypt("CHAT", 7L, 1, encrypted.ciphertext(), encrypted.nonce(), encrypted.keyVersion()));
    }

    @Test
    void supportsKeyRingRotationAndUnknownVersionFailsClosed() {
        String v1Key = randomKeyBase64();
        String v2Key = randomKeyBase64();
        String masterKeys = "v2:" + v2Key + ",v1:" + v1Key;

        AiCredentialCipher oldCipher = new AiCredentialCipher(ring("v1", v1Key), "v1");
        EncryptedCredential legacy = oldCipher.encrypt("EMBEDDING", 5L, 2, "sk-legacy-key-0001");

        AiCredentialCipher rotated = new AiCredentialCipher(masterKeys, "v2");
        assertTrue(rotated.isConfigured());
        assertEquals("sk-legacy-key-0001", rotated.decrypt("EMBEDDING", 5L, 2,
                legacy.ciphertext(), legacy.nonce(), legacy.keyVersion()));

        EncryptedCredential fresh = rotated.encrypt("EMBEDDING", 5L, 2, "sk-fresh-key-0002");
        assertEquals("v2", fresh.keyVersion());
        assertEquals("sk-fresh-key-0002", rotated.decrypt("EMBEDDING", 5L, 2,
                fresh.ciphertext(), fresh.nonce(), fresh.keyVersion()));

        AiCredentialCipher v1Only = new AiCredentialCipher(ring("v1", v1Key), "v1");
        assertThrows(AiCredentialUnavailableException.class, () -> v1Only.decrypt("EMBEDDING", 5L, 2,
                fresh.ciphertext(), fresh.nonce(), fresh.keyVersion()));

        assertThrows(AiCredentialUnavailableException.class, () -> rotated.decrypt("EMBEDDING", 5L, 2,
                fresh.ciphertext(), fresh.nonce(), "v9"));
    }

    @Test
    void invalidOrMissingMasterKeyRingDisablesCapabilityWithoutLeakingSecrets() {
        String key = randomKeyBase64();
        for (String masterKeys : new String[]{
                null, "", "   ", "not-a-ring",
                "v1:" + Base64.getEncoder().encodeToString(new byte[16]),
                "v1:" + key + ",v1:" + key,
                "v1:not-base64!!",
                "v2:" + key
        }) {
            AiCredentialCipher cipher = new AiCredentialCipher(masterKeys, "v1");
            assertFalse(cipher.isConfigured());
            assertThrows(AiCredentialUnavailableException.class,
                    () -> cipher.encrypt("CHAT", 1L, 1, "sk-super-secret-value"));
            assertThrows(AiCredentialUnavailableException.class,
                    () -> cipher.decrypt("CHAT", 1L, 1, "cipher", "nonce", "v1"));
            try {
                cipher.requireConfigured();
            } catch (AiCredentialUnavailableException ex) {
                String message = ex.getMessage();
                assertTrue(message == null || !message.contains(key));
            }
        }
    }

    @Test
    void validatesPlaintextAndMasksShortSecrets() {
        AiCredentialCipher cipher = new AiCredentialCipher(ring("v1", randomKeyBase64()), "v1");
        assertThrows(AiCredentialUnavailableException.class, () -> cipher.encrypt("CHAT", 1L, 1, "   "));
        assertThrows(AiCredentialUnavailableException.class, () -> cipher.encrypt("CHAT", 1L, 1, "x".repeat(4097)));
        assertThrows(AiCredentialUnavailableException.class, () -> cipher.encrypt("OTHER", 1L, 1, "sk-12345678"));
        assertThrows(AiCredentialUnavailableException.class, () -> cipher.encrypt("CHAT", 0L, 1, "sk-12345678"));
        assertThrows(AiCredentialUnavailableException.class, () -> cipher.encrypt("CHAT", 1L, 0, "sk-12345678"));

        assertEquals("****", AiCredentialCipher.mask("short"));
        assertEquals("****1234", AiCredentialCipher.mask("key-1234"));
        assertEquals("****", AiCredentialCipher.mask(null));
    }
}
