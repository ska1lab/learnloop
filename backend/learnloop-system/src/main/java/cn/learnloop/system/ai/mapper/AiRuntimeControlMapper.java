package cn.learnloop.system.ai.mapper;

import cn.learnloop.system.ai.domain.entity.AiRuntimeControl;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

/**
 * 全局模型运行控制 Mapper。
 */
@Mapper
public interface AiRuntimeControlMapper extends BaseMapper<AiRuntimeControl> {

    @Select("""
            SELECT id, global_disabled, disabled_at, disabled_by, version, updated_at
            FROM ai_runtime_control WHERE id = 1
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    AiRuntimeControl selectControl();

    @Select("""
            SELECT id, global_disabled, disabled_at, disabled_by, version, updated_at
            FROM ai_runtime_control WHERE id = 1 FOR UPDATE
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    AiRuntimeControl selectControlForUpdate();

    @Update("""
            UPDATE ai_runtime_control
            SET global_disabled = TRUE, disabled_at = #{now}, disabled_by = #{disabledBy},
                version = version + 1, updated_at = #{now}
            WHERE id = 1 AND global_disabled = FALSE
            """)
    int enableGlobalDisable(@Param("disabledBy") Long disabledBy, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE ai_runtime_control
            SET global_disabled = FALSE, disabled_at = NULL, disabled_by = NULL,
                version = version + 1, updated_at = #{now}
            WHERE id = 1 AND global_disabled = TRUE AND version = #{expectedVersion}
            """)
    int restoreGlobal(@Param("expectedVersion") Integer expectedVersion, @Param("now") LocalDateTime now);
}
