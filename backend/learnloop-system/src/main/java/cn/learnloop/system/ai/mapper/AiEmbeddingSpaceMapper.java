package cn.learnloop.system.ai.mapper;

import cn.learnloop.system.ai.domain.entity.AiEmbeddingSpace;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

/**
 * 向量空间身份 Mapper。
 */
@Mapper
public interface AiEmbeddingSpaceMapper extends BaseMapper<AiEmbeddingSpace> {

    String COLUMNS = """
            id, space_key, provider, model_name, observed_model_revision, dimensions,
            input_processing_version, created_from_version_id, created_at, retired_at
            """;

    @Insert("""
            INSERT INTO ai_embedding_space
                (space_key, provider, model_name, observed_model_revision, dimensions,
                 input_processing_version, created_from_version_id, created_at)
            VALUES
                (#{spaceKey}, #{provider}, #{modelName}, #{observedModelRevision}, #{dimensions},
                 #{inputProcessingVersion}, #{createdFromVersionId}, #{createdAt})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id", keyColumn = "id")
    int insertSpace(AiEmbeddingSpace space);

    @Select("SELECT " + COLUMNS + " FROM ai_embedding_space WHERE space_key = #{spaceKey}")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    AiEmbeddingSpace selectBySpaceKey(@Param("spaceKey") String spaceKey);

    @Select("SELECT " + COLUMNS + " FROM ai_embedding_space WHERE id = #{id}")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    AiEmbeddingSpace selectSpaceById(@Param("id") Long id);

    @Update("UPDATE ai_embedding_space SET retired_at = #{retiredAt} WHERE id = #{id} AND retired_at IS NULL")
    int retire(@Param("id") Long id, @Param("retiredAt") LocalDateTime retiredAt);

    @Update("UPDATE ai_embedding_space SET retired_at = NULL WHERE id = #{id} AND retired_at IS NOT NULL")
    int reactivate(@Param("id") Long id);
}
