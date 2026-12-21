package cn.learnloop.module.ai.service.rag;

import cn.learnloop.framework.common.exception.ServiceException;
import cn.learnloop.module.ai.dal.dataobject.AiRagQaLogDO;
import cn.learnloop.module.ai.dal.mapper.AiMaterialChunkMapper;
import cn.learnloop.module.ai.dal.mapper.AiRagQaLogMapper;
import cn.learnloop.module.ai.enums.AiErrorCodeConstants;
import cn.learnloop.module.course.dal.dataobject.CourseMaterialDO;
import cn.learnloop.module.course.dal.mapper.CourseMaterialMapper;
import cn.learnloop.module.course.service.member.CourseMembershipService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RagPipelineTest {

    @Mock
    private CourseMembershipService membershipService;
    @Mock
    private CourseMaterialMapper materialMapper;
    @Mock
    private AiMaterialChunkMapper chunkMapper;
    @Mock
    private AiRagQaLogMapper qaLogMapper;
    @Mock
    private LlmClient llmClient;

    private RagProperties properties;
    private RagIndexService indexService;
    private RagQaService qaService;

    @BeforeEach
    void setUp() {
        properties = new RagProperties();
        properties.setSimilarityThreshold(0.5);
        properties.setTopK(5);
        EmbeddingProvider embedding = new DeterministicHashEmbeddingProvider(64);
        indexService = new RagIndexService(membershipService, materialMapper, chunkMapper, embedding, properties);
        qaService = new RagQaService(membershipService, chunkMapper, qaLogMapper, embedding, llmClient, properties);
    }

    @Test
    void nonMemberCannotQueryCourseRag() {
        doThrow(new AccessDeniedException("denied"))
                .when(membershipService).requireMember(eq(1L), eq(99L), anyString());

        assertThrows(AccessDeniedException.class, () -> qaService.ask(1L, 99L, "什么是二叉树"));
        verifyNoInteractions(chunkMapper, llmClient);
    }

    @Test
    void refusesWhenNoChunkMeetsThresholdWithoutCallingLlm() {
        when(membershipService.isTeacher(1L, 20L)).thenReturn(false);
        when(chunkMapper.searchByCourseVector(eq(1L), eq(false), anyString(), eq(5)))
                .thenReturn(List.of(new AiMaterialChunkMapper.ScoredChunkRow(
                        11L, 1L, 2L, "讲义1", "course", null, "chunk-1", 1, 0, "无关内容", 0.2)));
        when(membershipService.canAccessVisibility(1L, 20L, "course")).thenReturn(true);

        RagQaService.RagAnswerResp resp = qaService.ask(1L, 20L, "量子力学");
        assertTrue(resp.refused());
        assertEquals(RagQaService.REFUSAL_MESSAGE, resp.answer());
        assertTrue(resp.citations().isEmpty());
        verifyNoInteractions(llmClient);
        verify(qaLogMapper).insert(any(AiRagQaLogDO.class));
    }

    @Test
    void filtersOutTeacherOnlyAndCrossCourseChunksOnPostCheck() {
        when(membershipService.isTeacher(1L, 20L)).thenReturn(false);
        when(chunkMapper.searchByCourseVector(eq(1L), eq(false), anyString(), eq(5)))
                .thenReturn(List.of(
                        new AiMaterialChunkMapper.ScoredChunkRow(1L, 2L, 9L, "他课资料", "course", null, "chunk-1", 1, 0, "secret", 0.99),
                        new AiMaterialChunkMapper.ScoredChunkRow(2L, 1L, 8L, "教师答案", "teacher_only", null, "chunk-1", 1, 0, "answer", 0.95),
                        new AiMaterialChunkMapper.ScoredChunkRow(3L, 1L, 7L, "数据结构讲义", "course", 10L, "chunk-2", 1, 1, "二叉树是一种树形结构", 0.88)
                ));
        when(membershipService.canAccessVisibility(1L, 20L, "teacher_only")).thenReturn(false);
        when(membershipService.canAccessVisibility(1L, 20L, "course")).thenReturn(true);
        when(llmClient.generateGroundedAnswer(anyString(), anyList())).thenReturn("根据[1]，二叉树是一种树形结构。");

        RagQaService.RagAnswerResp resp = qaService.ask(1L, 20L, "什么是二叉树");
        assertFalse(resp.refused());
        assertEquals(1, resp.citations().size());
        assertEquals(3L, resp.citations().get(0).chunkId());
        assertEquals(7L, resp.citations().get(0).materialId());
        assertEquals("数据结构讲义", resp.citations().get(0).materialName());
    }

    @Test
    void indexFailureMarksMaterialFailedNotReady() {
        CourseMaterialDO material = new CourseMaterialDO();
        material.setId(5L);
        material.setCourseId(1L);
        material.setTitle("测试讲义");
        material.setVisibility("course");
        material.setVersion(2);
        material.setContentText("这是一个用于测试向量索引失败回滚状态的正文内容。");
        when(materialMapper.selectById(5L)).thenReturn(material);
        doThrow(new RuntimeException("vector db down")).when(chunkMapper).insertWithVector(any());

        ServiceException ex = assertThrows(ServiceException.class, () -> indexService.indexMaterial(1L, 5L, 10L));
        assertEquals(AiErrorCodeConstants.RAG_INDEX_FAILED.code(), ex.getCode());
        assertEquals("FAILED", material.getIndexStatus());
    }
}
