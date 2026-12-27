package cn.learnloop.system.ai.mapper;

import cn.learnloop.system.ai.domain.entity.AiModelConfigVersion;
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
 * AI 模型配置版本 Mapper。
 */
@Mapper
public interface AiModelConfigVersionMapper extends BaseMapper<AiModelConfigVersion> {

    String COLUMNS = """
            id, config_id, model_type, version_no, status, provider, base_url, model_name,
            credential_ciphertext, credential_nonce, credential_key_version, credential_mask,
            credential_present, timeout_ms, max_retries, temperature, max_output_tokens,
            context_window, stream_enabled, reasoning_compat, dimensions, max_input_length,
            max_batch_size, output_dimensions_enabled, input_processing_version, embedding_space_id,
            test_status, tested_at, test_duration_ms, observed_dimensions, observed_model,
            test_failure_category, creator, create_time, updater, update_time
            """;

    @Insert("""
            INSERT INTO ai_model_config_version
                (config_id, model_type, version_no, status, provider, base_url, model_name,
                 credential_ciphertext, credential_nonce, credential_key_version, credential_mask,
                 credential_present, timeout_ms, max_retries, temperature, max_output_tokens,
                 context_window, stream_enabled, reasoning_compat, dimensions, max_input_length,
                 max_batch_size, output_dimensions_enabled, input_processing_version,
                 test_status, creator, create_time, updater, update_time)
            VALUES
                (#{configId}, #{modelType}, #{versionNo}, #{status}, #{provider}, #{baseUrl}, #{modelName},
                 #{credentialCiphertext}, #{credentialNonce}, #{credentialKeyVersion}, #{credentialMask},
                 #{credentialPresent}, #{timeoutMs}, #{maxRetries}, #{temperature}, #{maxOutputTokens},
                 #{contextWindow}, #{streamEnabled}, #{reasoningCompat}, #{dimensions}, #{maxInputLength},
                 #{maxBatchSize}, #{outputDimensionsEnabled}, #{inputProcessingVersion},
                 'NOT_TESTED', #{creator}, #{createTime}, #{updater}, #{updateTime})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id", keyColumn = "id")
    int insertVersion(AiModelConfigVersion version);

    @Select("SELECT " + COLUMNS + " FROM ai_model_config_version WHERE id = #{id}")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    AiModelConfigVersion selectVersionById(@Param("id") Long id);

    @Select("""
            SELECT v.id, v.config_id, v.model_type, v.version_no, v.status, v.provider,
                   v.base_url, v.model_name, v.credential_ciphertext, v.credential_nonce,
                   v.credential_key_version, v.credential_mask, v.credential_present,
                   v.timeout_ms, v.max_retries, v.temperature, v.max_output_tokens,
                   v.context_window, v.stream_enabled, v.reasoning_compat, v.dimensions,
                   v.max_input_length, v.max_batch_size, v.output_dimensions_enabled,
                   v.input_processing_version, v.embedding_space_id, v.test_status, v.tested_at,
                   v.test_duration_ms, v.observed_dimensions, v.observed_model,
                   v.test_failure_category, v.creator, v.create_time, v.updater, v.update_time
            FROM ai_model_config_version v
            WHERE v.config_id = #{configId} AND v.version_no = #{versionNo}
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    AiModelConfigVersion selectByConfigAndVersionNo(@Param("configId") Long configId,
                                                    @Param("versionNo") Integer versionNo);

    @Select("SELECT " + COLUMNS + " FROM ai_model_config_version WHERE config_id = #{configId} ORDER BY version_no DESC")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<AiModelConfigVersion> selectByConfigId(@Param("configId") Long configId);

    @Select("""
            SELECT id, config_id, model_type, version_no, status, provider, base_url, model_name,
                   credential_ciphertext, credential_nonce, credential_key_version, credential_mask,
                   credential_present, timeout_ms, max_retries, temperature, max_output_tokens,
                   context_window, stream_enabled, reasoning_compat, dimensions, max_input_length,
                   max_batch_size, output_dimensions_enabled, input_processing_version, embedding_space_id,
                   test_status, tested_at, test_duration_ms, observed_dimensions, observed_model,
                   test_failure_category, creator, create_time, updater, update_time
            FROM ai_model_config_version
            WHERE config_id = #{configId}
            ORDER BY version_no DESC
            LIMIT 1
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    AiModelConfigVersion selectLatestByConfigId(@Param("configId") Long configId);

    @Select("""
            SELECT id, config_id, model_type, version_no, status, provider, base_url, model_name,
                   credential_ciphertext, credential_nonce, credential_key_version, credential_mask,
                   credential_present, timeout_ms, max_retries, temperature, max_output_tokens,
                   context_window, stream_enabled, reasoning_compat, dimensions, max_input_length,
                   max_batch_size, output_dimensions_enabled, input_processing_version, embedding_space_id,
                   test_status, tested_at, test_duration_ms, observed_dimensions, observed_model,
                   test_failure_category, creator, create_time, updater, update_time
            FROM ai_model_config_version
            WHERE config_id = #{configId} AND status = 'DRAFT'
            LIMIT 1
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    AiModelConfigVersion selectDraftByConfigId(@Param("configId") Long configId);

    @Select("""
            SELECT v.id, v.config_id, v.model_type, v.version_no, v.status, v.provider,
                   v.base_url, v.model_name, v.credential_ciphertext, v.credential_nonce,
                   v.credential_key_version, v.credential_mask, v.credential_present,
                   v.timeout_ms, v.max_retries, v.temperature, v.max_output_tokens,
                   v.context_window, v.stream_enabled, v.reasoning_compat, v.dimensions,
                   v.max_input_length, v.max_batch_size, v.output_dimensions_enabled,
                   v.input_processing_version, v.embedding_space_id, v.test_status, v.tested_at,
                   v.test_duration_ms, v.observed_dimensions, v.observed_model,
                   v.test_failure_category, v.creator, v.create_time, v.updater, v.update_time
            FROM ai_model_config_version v
            JOIN ai_model_config c ON c.active_version_id = v.id AND c.deleted = FALSE
            WHERE c.model_type = #{modelType}
            LIMIT 1
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    AiModelConfigVersion selectActiveByModelType(@Param("modelType") String modelType);

    @Update("""
            UPDATE ai_model_config_version
            SET status = 'DISCARDED', updater = #{updater}, update_time = #{updateTime}
            WHERE config_id = #{configId} AND status = 'DRAFT'
            """)
    int discardDrafts(@Param("configId") Long configId,
                      @Param("updater") String updater,
                      @Param("updateTime") LocalDateTime updateTime);

    @Update("""
            UPDATE ai_model_config_version
            SET test_status = #{testStatus}, tested_at = #{testedAt}, test_duration_ms = #{testDurationMs},
                observed_dimensions = #{observedDimensions}, observed_model = #{observedModel},
                test_failure_category = #{failureCategory},
                updater = #{updater}, update_time = #{updateTime}
            WHERE id = #{id} AND status = 'DRAFT'
            """)
    int updateTestResult(@Param("id") Long id,
                         @Param("testStatus") String testStatus,
                         @Param("testedAt") LocalDateTime testedAt,
                         @Param("testDurationMs") Integer testDurationMs,
                         @Param("observedDimensions") Integer observedDimensions,
                         @Param("observedModel") String observedModel,
                         @Param("failureCategory") String failureCategory,
                         @Param("updater") String updater,
                         @Param("updateTime") LocalDateTime updateTime);

    @Update("""
            UPDATE ai_model_config_version
            SET status = 'SUPERSEDED', updater = #{updater}, update_time = #{updateTime}
            WHERE id = #{id} AND status = 'ACTIVE'
            """)
    int markSuperseded(@Param("id") Long id,
                       @Param("updater") String updater,
                       @Param("updateTime") LocalDateTime updateTime);

    @Update("""
            UPDATE ai_model_config_version
            SET status = 'ACTIVE', embedding_space_id = #{embeddingSpaceId},
                updater = #{updater}, update_time = #{updateTime}
            WHERE id = #{id} AND status = 'DRAFT'
            """)
    int markActive(@Param("id") Long id,
                   @Param("embeddingSpaceId") Long embeddingSpaceId,
                   @Param("updater") String updater,
                   @Param("updateTime") LocalDateTime updateTime);
}
