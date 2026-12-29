package cn.learnloop.system.ai.qa.mapper;

import cn.learnloop.system.ai.qa.domain.entity.RagQaFeedback;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface QaFeedbackMapper {

    RagQaFeedback selectByTurnId(@Param("turnId") Long turnId);

    RagQaFeedback selectByTurnIdForUpdate(@Param("turnId") Long turnId);

    List<RagQaFeedback> selectActiveByTurnIds(@Param("turnIds") List<Long> turnIds,
                                              @Param("userId") Long userId);

    int upsertFeedback(RagQaFeedback feedback);

    int withdrawFeedback(@Param("courseId") Long courseId,
                         @Param("conversationId") Long conversationId,
                         @Param("turnId") Long turnId,
                         @Param("userId") Long userId,
                         @Param("updater") String updater,
                         @Param("now") LocalDateTime now);
}
