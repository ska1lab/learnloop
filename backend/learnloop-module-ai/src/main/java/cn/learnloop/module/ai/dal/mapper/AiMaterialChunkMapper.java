package cn.learnloop.module.ai.dal.mapper;

import cn.learnloop.module.ai.dal.dataobject.AiMaterialChunkDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 课程切片与 pgvector 检索 Mapper（严格禁止无 course_id 的全局查询）。
 */
public interface AiMaterialChunkMapper extends BaseMapper<AiMaterialChunkDO> {

    @Insert("""
            INSERT INTO ai_material_chunk
                (course_id, material_id, material_name, visibility, knowledge_point_id,
                 page_or_section, version, chunk_index, content, embedding, creator, updater, deleted)
            VALUES
                (#{courseId}, #{materialId}, #{materialName}, #{visibility}, #{knowledgePointId},
                 #{pageOrSection}, #{version}, #{chunkIndex}, #{content}, CAST(#{embeddingLiteral} AS vector),
                 #{creator}, #{updater}, FALSE)
            """)
    int insertWithVector(AiMaterialChunkDO chunk);

    /**
     * 按 course_id 与 visibility 过滤执行 pgvector 余弦相似度检索。
     */
    @Select("""
            SELECT id, course_id, material_id, material_name, visibility, knowledge_point_id,
                   page_or_section, version, chunk_index, content,
                   (1 - (embedding <=> CAST(#{queryVector} AS vector))) AS similarity_score
            FROM ai_material_chunk
            WHERE deleted = FALSE
              AND course_id = #{courseId}
              AND (#{includeTeacherOnly} = TRUE OR visibility = 'course')
            ORDER BY embedding <=> CAST(#{queryVector} AS vector) ASC
            LIMIT #{topK}
            """)
    List<ScoredChunkRow> searchByCourseVector(@Param("courseId") Long courseId,
                                              @Param("includeTeacherOnly") boolean includeTeacherOnly,
                                              @Param("queryVector") String queryVector,
                                              @Param("topK") int topK);

    default int deleteByMaterial(Long courseId, Long materialId) {
        return delete(Wrappers.<AiMaterialChunkDO>lambdaQuery()
                .eq(AiMaterialChunkDO::getCourseId, courseId)
                .eq(AiMaterialChunkDO::getMaterialId, materialId));
    }

    record ScoredChunkRow(
            Long id,
            Long courseId,
            Long materialId,
            String materialName,
            String visibility,
            Long knowledgePointId,
            String pageOrSection,
            Integer version,
            Integer chunkIndex,
            String content,
            Double similarityScore
    ) {
    }
}
