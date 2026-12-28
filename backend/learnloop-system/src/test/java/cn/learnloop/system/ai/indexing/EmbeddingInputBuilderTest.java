package cn.learnloop.system.ai.indexing;

import cn.learnloop.system.ai.indexing.support.EmbeddingInputBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EmbeddingInputBuilderTest {

    @Test
    void prefixIsStrippedAndJoinedWithNewline() {
        assertEquals("课程一\n正文", EmbeddingInputBuilder.build("  课程一  ", "正文"));
        assertEquals("正文", EmbeddingInputBuilder.build("   ", "正文"));
        assertEquals("正文", EmbeddingInputBuilder.build(null, "正文"));
    }

    @Test
    void nullContentIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> EmbeddingInputBuilder.build("prefix", null));
    }

    @Test
    void fitsEnforcesModelMaxInputLength() {
        assertTrue(EmbeddingInputBuilder.fits("abc", 3));
        assertFalse(EmbeddingInputBuilder.fits("abcd", 3));
        assertFalse(EmbeddingInputBuilder.fits("abc", 0));
        assertFalse(EmbeddingInputBuilder.fits("abc", null));
        assertThrows(IllegalArgumentException.class, () -> EmbeddingInputBuilder.requireFits("abcd", 3));
        EmbeddingInputBuilder.requireFits("abc", 3);
    }

    @Test
    void inputVersionIsStable() {
        assertEquals("v1", EmbeddingInputBuilder.EMBEDDING_INPUT_VERSION);
    }

    @Test
    void longContextPrefixIsClippedWithinReservedBudgetForModel() {
        String prefix = "章节".repeat(75);
        String content = "正".repeat(400);
        String input = EmbeddingInputBuilder.buildForModel(prefix, content, 500);
        assertTrue(EmbeddingInputBuilder.fits(input, 500));
        assertEquals(500, input.length());
        assertTrue(input.endsWith("\n" + content));
        String usedPrefix = input.substring(0, input.length() - content.length() - 1);
        assertTrue(usedPrefix.codePointCount(0, usedPrefix.length())
                <= EmbeddingInputBuilder.MAX_CONTEXT_PREFIX_CHARS);
    }

    @Test
    void modelAwareBuilderReducesPrefixWhenContentUsesMostOfLimit() {
        String prefix = "a".repeat(150);
        String content = "b".repeat(150);
        String input = EmbeddingInputBuilder.buildForModel(prefix, content, 200);
        assertEquals(200, input.length());
        assertTrue(input.endsWith("\n" + content));
        assertEquals(49, input.length() - content.length() - 1);

        String fullLength = EmbeddingInputBuilder.buildForModel(prefix, "c".repeat(200), 200);
        assertEquals("c".repeat(200), fullLength);
        assertTrue(EmbeddingInputBuilder.fits(fullLength, 200));

        String tooLong = EmbeddingInputBuilder.buildForModel(prefix, "d".repeat(201), 200);
        assertFalse(EmbeddingInputBuilder.fits(tooLong, 200));
    }

    @Test
    void smallestSupportedChunkProfileFitsWithLongPrefix() {
        var resolved = cn.learnloop.system.ai.indexing.support.ChunkingProfileResolver.resolve(200);
        String prefix = "超长标题路径".repeat(40);
        String content = "e".repeat(resolved.limits().maxChars());
        String input = EmbeddingInputBuilder.buildForModel(prefix, content, 200);
        assertTrue(EmbeddingInputBuilder.fits(input, 200));
        assertTrue(input.endsWith("\n" + content));
    }

    @Test
    void modelAwareBuilderDoesNotSplitSurrogatePairWhenClipping() {
        String prefix = "x".repeat(98) + "😀";
        String content = "body";
        String input = EmbeddingInputBuilder.buildForModel(prefix, content, 200);
        assertTrue(EmbeddingInputBuilder.fits(input, 200));
        assertFalse(Character.isHighSurrogate(input.charAt(98)));
        assertTrue(input.startsWith("x".repeat(98) + "\n"));
    }
}
