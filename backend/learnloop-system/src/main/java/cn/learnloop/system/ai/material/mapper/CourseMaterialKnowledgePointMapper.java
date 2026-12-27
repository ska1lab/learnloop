package cn.learnloop.system.ai.material.mapper;

import cn.learnloop.system.ai.material.domain.vo.MaterialKnowledgePointRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

/**
 * 资料与同课知识点关联表 Mapper。
 */
@Mapper
public interface CourseMaterialKnowledgePointMapper {

    int insertBatch(@Param("courseId") Long courseId,
                    @Param("materialId") Long materialId,
                    @Param("knowledgePointIds") Collection<Long> knowledgePointIds);

    int deleteByMaterial(@Param("courseId") Long courseId,
                         @Param("materialId") Long materialId);

    List<Long> selectKnowledgePointIds(@Param("courseId") Long courseId,
                                       @Param("materialId") Long materialId);

    List<MaterialKnowledgePointRow> selectKnowledgePointRows(@Param("courseId") Long courseId,
                                                             @Param("materialId") Long materialId,
                                                             @Param("activeOnly") boolean activeOnly);

    long countReferencesByKnowledgePoint(@Param("courseId") Long courseId,
                                         @Param("knowledgePointId") Long knowledgePointId);
}
