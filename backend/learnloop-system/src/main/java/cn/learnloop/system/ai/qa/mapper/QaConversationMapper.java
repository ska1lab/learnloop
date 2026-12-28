package cn.learnloop.system.ai.qa.mapper;

import cn.learnloop.system.ai.qa.domain.entity.RagConversation;
import cn.learnloop.system.ai.qa.domain.vo.QaConversationRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface QaConversationMapper {

    int insertConversation(RagConversation conversation);

    RagConversation selectById(@Param("id") Long id);

    RagConversation selectByIdForUpdate(@Param("id") Long id);

    RagConversation selectOwnedActive(@Param("courseId") Long courseId,
                                      @Param("id") Long id,
                                      @Param("userId") Long userId);

    RagConversation selectOwnedActiveForUpdate(@Param("courseId") Long courseId,
                                               @Param("id") Long id,
                                               @Param("userId") Long userId);

    long countOwnedActive(@Param("courseId") Long courseId,
                          @Param("userId") Long userId,
                          @Param("keywordPattern") String keywordPattern);

    List<QaConversationRow> selectOwnedPage(@Param("courseId") Long courseId,
                                            @Param("userId") Long userId,
                                            @Param("keywordPattern") String keywordPattern,
                                            @Param("offset") long offset,
                                            @Param("limit") int limit);

    int insertConversationMaterial(@Param("courseId") Long courseId,
                                   @Param("conversationId") Long conversationId,
                                   @Param("materialId") Long materialId);

    List<Long> selectConversationMaterialIds(@Param("courseId") Long courseId,
                                             @Param("conversationId") Long conversationId);

    int updateTitle(@Param("courseId") Long courseId,
                    @Param("id") Long id,
                    @Param("userId") Long userId,
                    @Param("title") String title,
                    @Param("updater") String updater,
                    @Param("now") LocalDateTime now);

    int softDelete(@Param("courseId") Long courseId,
                   @Param("id") Long id,
                   @Param("userId") Long userId,
                   @Param("updater") String updater,
                   @Param("now") LocalDateTime now);

    List<Long> selectActiveTurnIdsByConversation(@Param("conversationId") Long conversationId);

    int cancelActiveTurnsByConversation(@Param("conversationId") Long conversationId,
                                        @Param("courseId") Long courseId,
                                        @Param("failureCode") String failureCode,
                                        @Param("updater") String updater,
                                        @Param("now") LocalDateTime now);

    List<Long> selectDeletedDueForPurge(@Param("cutoff") LocalDateTime cutoff,
                                        @Param("limit") int limit);

    int deleteTurnsByConversation(@Param("conversationId") Long conversationId);

    int deleteConversationMaterialsByConversation(@Param("conversationId") Long conversationId);

    int markPurged(@Param("id") Long id,
                   @Param("updater") String updater,
                   @Param("now") LocalDateTime now);

    long countKnowledgePointReferences(@Param("courseId") Long courseId,
                                       @Param("knowledgePointId") Long knowledgePointId);

    long countNonOwnerConversations(@Param("courseId") Long courseId,
                                    @Param("ownerUserId") Long ownerUserId);

    int deleteByCourse(@Param("courseId") Long courseId);
}
