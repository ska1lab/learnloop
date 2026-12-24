package cn.learnloop.system.system.service.auth;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TemporaryPasswordGeneratorTest {

    private static final String AMBIGUOUS = "0Oo1Il";

    @Test
    void generatesTwentyCharUnambiguousPasswordsWithMixedCategories() {
        TemporaryPasswordGenerator generator = new TemporaryPasswordGenerator();
        Set<String> seen = new HashSet<>();

        for (int i = 0; i < 200; i++) {
            String pwd = generator.generate();
            assertEquals(TemporaryPasswordGenerator.LENGTH, pwd.length());
            assertTrue(seen.add(pwd), "temporary passwords must be unique across samples");

            boolean hasUpper = false;
            boolean hasLower = false;
            boolean hasDigit = false;
            for (int j = 0; j < pwd.length(); j++) {
                char c = pwd.charAt(j);
                assertTrue(TemporaryPasswordGenerator.ALL.indexOf(c) >= 0,
                        "unexpected character outside unambiguous alphabet: " + c);
                assertFalse(AMBIGUOUS.indexOf(c) >= 0,
                        "ambiguous character must be excluded: " + c);
                if (TemporaryPasswordGenerator.UPPER.indexOf(c) >= 0) {
                    hasUpper = true;
                } else if (TemporaryPasswordGenerator.LOWER.indexOf(c) >= 0) {
                    hasLower = true;
                } else if (TemporaryPasswordGenerator.DIGITS.indexOf(c) >= 0) {
                    hasDigit = true;
                }
            }
            assertTrue(hasUpper, "must contain at least one uppercase letter");
            assertTrue(hasLower, "must contain at least one lowercase letter");
            assertTrue(hasDigit, "must contain at least one digit");
        }
    }
}
