package cn.learnloop.system.ai.indexing;

import cn.learnloop.system.ai.indexing.parser.ParseLimits;
import cn.learnloop.system.ai.indexing.support.ChunkingProfileResolver;
import cn.learnloop.system.ai.indexing.support.ChunkingProfileResolver.ResolvedChunking;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChunkingProfileResolverTest {

    @Test
    void nullOrLargeModelUsesDefaultProfileForReuse() {
        ResolvedChunking noModel = ChunkingProfileResolver.resolve(null);
        ResolvedChunking large = ChunkingProfileResolver.resolve(10_000);
        ParseLimits.ChunkLimits defaults = ParseLimits.ChunkLimits.defaults();
        assertEquals(defaults, noModel.limits());
        assertEquals(noModel, large);
        assertEquals(ChunkingProfileResolver.signature(defaults), noModel.profile());
    }

    @Test
    void smallModelDeterministicallyShrinksChunkProfile() {
        ResolvedChunking first = ChunkingProfileResolver.resolve(500);
        ResolvedChunking second = ChunkingProfileResolver.resolve(500);
        assertEquals(first, second);
        assertTrue(first.limits().maxChars() <= 400);
        assertTrue(first.limits().minChars() <= first.limits().targetChars());
        assertTrue(first.limits().overlapChars() < first.limits().targetChars());
        assertTrue(first.profile().startsWith("v1:"));
    }

    @Test
    void tooSmallModelInputIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> ChunkingProfileResolver.resolve(150));
    }
}
