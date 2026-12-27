package cn.learnloop.system.ai.mapper;

import cn.learnloop.system.ai.domain.entity.AiModelConfig;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * AI 模型配置 Mapper。乐观锁/行锁重读统一 {@code flushCache = TRUE}。
 */
@Mapper
public interface AiModelConfigMapper extends BaseMapper<AiModelConfig> {

    String COLUMNS = """
            id, model_type, name, remark, active_version_id, version,
            creator, create_time, updater, update_time, deleted
            """;

    @Insert("""
            INSERT INTO ai_model_config
                (model_type, name, remark, version, creator, create_time, updater, update_time, deleted)
            VALUES
                (#{modelType}, #{name}, #{remark}, 1, #{creator}, #{createTime}, #{updater}, #{updateTime}, FALSE)
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id", keyColumn = "id")
    int insertConfig(AiModelConfig config);

    @Select("SELECT " + COLUMNS + " FROM ai_model_config WHERE id = #{id} AND deleted = FALSE")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    AiModelConfig selectActiveById(@Param("id") Long id);

    @Select("SELECT " + COLUMNS + " FROM ai_model_config WHERE id = #{id} AND deleted = FALSE FOR UPDATE")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    AiModelConfig selectActiveByIdForUpdate(@Param("id") Long id);

    @Select("""
            <script>
            SELECT id, model_type, name, remark, active_version_id, version,
                   creator, create_time, updater, update_time, deleted
            FROM ai_model_config
            WHERE deleted = FALSE
            <if test="modelType != null">AND model_type = #{modelType}</if>
            ORDER BY model_type ASC, id ASC
            </script>
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<AiModelConfig> selectActiveList(@Param("modelType") String modelType);

    /**
     * 锁定某一模型类型的全部未删除配置，串行化跨配置切换。
     */
    @Select("""
            SELECT id, model_type, name, remark, active_version_id, version,
                   creator, create_time, updater, update_time, deleted
            FROM ai_model_config
            WHERE deleted = FALSE AND model_type = #{modelType}
            ORDER BY id ASC
            FOR UPDATE
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<AiModelConfig> selectActiveByModelTypeForUpdate(@Param("modelType") String modelType);

    @Update("""
            UPDATE ai_model_config
            SET name = #{name}, remark = #{remark}, updater = #{updater},
                update_time = #{updateTime}, version = version + 1
            WHERE id = #{id} AND version = #{expectedVersion} AND deleted = FALSE
            """)
    int updateMeta(@Param("id") Long id,
                   @Param("expectedVersion") Integer expectedVersion,
                   @Param("name") String name,
                   @Param("remark") String remark,
                   @Param("updater") String updater,
                   @Param("updateTime") LocalDateTime updateTime);

    @Update("""
            UPDATE ai_model_config
            SET updater = #{updater}, update_time = #{updateTime}, version = version + 1
            WHERE id = #{id} AND version = #{expectedVersion} AND deleted = FALSE
            """)
    int bumpVersion(@Param("id") Long id,
                    @Param("expectedVersion") Integer expectedVersion,
                    @Param("updater") String updater,
                    @Param("updateTime") LocalDateTime updateTime);

    @Update("""
            UPDATE ai_model_config
            SET active_version_id = #{activeVersionId}, updater = #{updater},
                update_time = #{updateTime}, version = version + 1
            WHERE id = #{id} AND version = #{expectedVersion} AND deleted = FALSE
            """)
    int updateActiveVersion(@Param("id") Long id,
                            @Param("expectedVersion") Integer expectedVersion,
                            @Param("activeVersionId") Long activeVersionId,
                            @Param("updater") String updater,
                            @Param("updateTime") LocalDateTime updateTime);

    @Update("""
            UPDATE ai_model_config
            SET active_version_id = NULL, updater = #{updater},
                update_time = #{updateTime}, version = version + 1
            WHERE id = #{id} AND active_version_id = #{expectedActiveVersionId}
              AND version = #{expectedVersion} AND deleted = FALSE
            """)
    int clearActiveVersion(@Param("id") Long id,
                           @Param("expectedVersion") Integer expectedVersion,
                           @Param("expectedActiveVersionId") Long expectedActiveVersionId,
                           @Param("updater") String updater,
                           @Param("updateTime") LocalDateTime updateTime);

    @Update("""
            UPDATE ai_model_config
            SET active_version_id = NULL, updater = #{updater},
                update_time = #{updateTime}, version = version + 1
            WHERE id = #{id} AND active_version_id = #{expectedActiveVersionId}
              AND deleted = FALSE
            """)
    int clearActiveVersionUnconditional(@Param("id") Long id,
                                        @Param("expectedActiveVersionId") Long expectedActiveVersionId,
                                        @Param("updater") String updater,
                                        @Param("updateTime") LocalDateTime updateTime);

    @Update("""
            UPDATE ai_model_config
            SET deleted = TRUE, updater = #{updater}, update_time = #{updateTime}, version = version + 1
            WHERE id = #{id} AND version = #{expectedVersion} AND deleted = FALSE
              AND active_version_id IS NULL
            """)
    int softDelete(@Param("id") Long id,
                   @Param("expectedVersion") Integer expectedVersion,
                   @Param("updater") String updater,
                   @Param("updateTime") LocalDateTime updateTime);
}
