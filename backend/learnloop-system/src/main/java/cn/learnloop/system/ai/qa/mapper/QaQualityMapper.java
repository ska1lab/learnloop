package cn.learnloop.system.ai.qa.mapper;

import cn.learnloop.system.ai.qa.domain.vo.QaQualityAggregateRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

@Mapper
public interface QaQualityMapper {

    QaQualityAggregateRow aggregateStudentQuality(@Param("courseId") Long courseId,
                                                  @Param("fromUtc") LocalDateTime fromUtc,
                                                  @Param("toUtcExclusive") LocalDateTime toUtcExclusive);
}
