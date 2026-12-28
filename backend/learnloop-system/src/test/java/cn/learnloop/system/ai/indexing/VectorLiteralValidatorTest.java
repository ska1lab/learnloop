package cn.learnloop.system.ai.indexing;

import cn.learnloop.system.ai.indexing.support.VectorLiteralValidator;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VectorLiteralValidatorTest {

    @Test
    void dimensionsMustBeWithinSupportedRange() {
        assertFalse(VectorLiteralValidator.validDimensions(null));
        assertFalse(VectorLiteralValidator.validDimensions(127));
        assertTrue(VectorLiteralValidator.validDimensions(128));
        assertTrue(VectorLiteralValidator.validDimensions(4096));
        assertFalse(VectorLiteralValidator.validDimensions(4097));
        assertFalse(VectorLiteralValidator.validDimensions(8192));
    }

    @Test
    void validateRejectsEmptyWrongLengthNonFiniteAndZeroVectors() {
        assertThrows(IllegalArgumentException.class,
                () -> VectorLiteralValidator.validate(new float[0], 128));
        assertThrows(IllegalArgumentException.class,
                () -> VectorLiteralValidator.validate(new float[127], 128));

        float[] lengthMismatch = vector(128);
        assertThrows(IllegalArgumentException.class,
                () -> VectorLiteralValidator.validate(lengthMismatch, 129));

        float[] nan = vector(128);
        nan[5] = Float.NaN;
        assertThrows(IllegalArgumentException.class,
                () -> VectorLiteralValidator.validate(nan, 128));

        float[] infinite = vector(128);
        infinite[7] = Float.POSITIVE_INFINITY;
        assertThrows(IllegalArgumentException.class,
                () -> VectorLiteralValidator.validate(infinite, 128));

        assertThrows(IllegalArgumentException.class,
                () -> VectorLiteralValidator.validate(new float[128], 128));
    }

    @Test
    void validVectorFormatsAsPgvectorLiteral() {
        float[] vector = vector(128);
        vector[0] = 0.5f;
        vector[1] = -1.25f;
        String literal = VectorLiteralValidator.validateAndFormat(vector, 128);
        assertTrue(literal.startsWith("[0.5,-1.25,"));
        assertTrue(literal.endsWith("]"));
        assertEquals(128, Arrays.stream(literal.substring(1, literal.length() - 1).split(",")).count());
    }

    private static float[] vector(int length) {
        float[] values = new float[length];
        values[0] = 1.0f;
        return values;
    }
}
