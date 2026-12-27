package cn.learnloop.system.ai.material.mapper;

import cn.learnloop.system.ai.material.domain.entity.CourseMaterialAccessLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/**
 * 资料访问元数据表 Mapper。
 */
@Mapper
public interface CourseMaterialAccessLogMapper {

    int insertLog(CourseMaterialAccessLog log);

    int deleteOlderThan(@Param("cutoff") LocalDateTime cutoff,
                        @Param("limit") int limit);
}
