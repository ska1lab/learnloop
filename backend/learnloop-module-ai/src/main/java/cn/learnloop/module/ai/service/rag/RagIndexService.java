package cn.learnloop.module.ai.service.rag;

import cn.learnloop.framework.common.exception.ServiceException;
import cn.learnloop.module.ai.dal.dataobject.AiMaterialChunkDO;
import cn.learnloop.module.ai.dal.mapper.AiMaterialChunkMapper;
import cn.learnloop.module.ai.enums.AiErrorCodeConstants;
import cn.learnloop.module.course.dal.dataobject.CourseMaterialDO;
import cn.learnloop.module.course.dal.mapper.CourseMaterialMapper;
import cn.learnloop.module.course.enums.CourseErrorCodeConstants;
import cn.learnloop.module.course.service.member.CourseMembershipService;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 课程资料离线索引服务：
 * - 校验授课教师权限；
 * - 清理旧版本切片；
 * - 写入携带完整元数据的 pgvector 切片；
 * - 失败时标记 FAILED，绝不错误标记 READY。
 */
public class RagIndexService {

    private final CourseMembershipService membershipService;
    private final CourseMaterialMapper materialMapper;
    private final AiMaterialChunkMapper chunkMapper;
    private final EmbeddingProvider embeddingProvider;
    private final RagProperties properties;

    public RagIndexService(CourseMembershipService membershipService,
                           CourseMaterialMapper materialMapper,
                           AiMaterialChunkMapper chunkMapper,
                           EmbeddingProvider embeddingProvider,
                           RagProperties properties) {
        this.membershipService = membershipService;
        this.materialMapper = materialMapper;
        this.chunkMapper = chunkMapper;
        this.embeddingProvider = embeddingProvider;
        this.properties = properties;
    }

    @Transactional(rollbackFor = Exception.class)
    public int indexMaterial(Long courseId, Long materialId, Long userId) {
        membershipService.requireTeacher(courseId, userId, "/api/ai/courses/" + courseId + "/rag/index");
        CourseMaterialDO material = materialMapper.selectById(materialId);
        if (material == null || !courseId.equals(material.getCourseId())) {
            throw new ServiceException(CourseErrorCodeConstants.MATERIAL_NOT_EXISTS);
        }
        List<DocumentChunker.TextChunk> chunks = DocumentChunker.split(
                material.getContentText(), properties.getChunkSize(), properties.getChunkOverlap());
        if (chunks.isEmpty()) {
            material.setIndexStatus("FAILED");
            materialMapper.updateById(material);
            throw new ServiceException(AiErrorCodeConstants.RAG_MATERIAL_EMPTY);
        }

        material.setIndexStatus("INDEXING");
        materialMapper.updateById(material);
        try {
            chunkMapper.deleteByMaterial(courseId, materialId);
            String actor = String.valueOf(userId);
            for (DocumentChunker.TextChunk tc : chunks) {
                float[] vec = embeddingProvider.embed(tc.content());
                AiMaterialChunkDO chunkDO = new AiMaterialChunkDO();
                chunkDO.setCourseId(courseId);
                chunkDO.setMaterialId(materialId);
                chunkDO.setMaterialName(material.getTitle());
                chunkDO.setVisibility(material.getVisibility());
                chunkDO.setKnowledgePointId(material.getKnowledgePointId());
                chunkDO.setPageOrSection(tc.location());
                chunkDO.setVersion(material.getVersion());
                chunkDO.setChunkIndex(tc.index());
                chunkDO.setContent(tc.content());
                chunkDO.setEmbeddingLiteral(EmbeddingProvider.toPgVectorLiteral(vec));
                chunkDO.setCreator(actor);
                chunkDO.setUpdater(actor);
                chunkMapper.insertWithVector(chunkDO);
            }
            material.setIndexStatus("READY");
            materialMapper.updateById(material);
            return chunks.size();
        } catch (Exception ex) {
            material.setIndexStatus("FAILED");
            materialMapper.updateById(material);
            throw new ServiceException(AiErrorCodeConstants.RAG_INDEX_FAILED, "索引构建失败: " + ex.getClass().getSimpleName());
        }
    }
}
