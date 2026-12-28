package cn.learnloop.system.ai.indexing;

import cn.learnloop.system.ai.indexing.domain.vo.RagIndexPreviewVO;
import cn.learnloop.system.ai.indexing.support.IndexPreviewCodec;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IndexPreviewCodecTest {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();
    private final IndexPreviewCodec codec = new IndexPreviewCodec(MAPPER);

    @Test
    void decodesWhitelistedPreviewStructure() {
        String json = """
                {"format":"TXT","units":[],"coverage":{"totalPages":null,"pagesWithText":null,"emptyPages":[]},"warnings":[]}
                """;
        RagIndexPreviewVO vo = codec.toVO(json, "42");
        assertEquals("42", vo.versionId());
        assertEquals("TXT", vo.format());
        assertEquals(List.of(), vo.units());
        assertEquals(0, vo.coverage().emptyPages().size());
        assertTrue(vo.warnings().isEmpty());
    }

    @Test
    void malformedOrMissingFormatIsRejectedAsUnavailable() {
        assertThrows(IllegalStateException.class, () -> codec.toVO("not-json", "1"));
        assertThrows(IllegalStateException.class, () -> codec.toVO("{}", "1"));
        assertThrows(IllegalStateException.class,
                () -> codec.toVO("{\"format\":\"TXT\",\"units\":[{\"unitIndex\":1}],"
                        + "\"coverage\":{\"emptyPages\":[]},\"warnings\":[]}", "1"));
    }
}
