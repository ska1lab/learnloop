package cn.learnloop.system.ai.material.mapper;

import cn.learnloop.system.ai.material.domain.entity.CourseMaterialIdempotency;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/**
 * 上传/替换强制幂等记录表 Mapper。
 */
@Mapper
public interface CourseMaterialIdempotencyMapper {

    int insertIdempotency(CourseMaterialIdempotency record);

    CourseMaterialIdempotency selectByKey(@Param("actorUserId") Long actorUserId,
                                          @Param("courseId") Long courseId,
                                          @Param("operation") String operation,
                                          @Param("targetScope") String targetScope,
                                          @Param("idempotencyKey") String idempotencyKey);

    int deleteById(@Param("id") Long id);

    int deleteExpired(@Param("now") LocalDateTime now,
                      @Param("limit") int limit);
}
