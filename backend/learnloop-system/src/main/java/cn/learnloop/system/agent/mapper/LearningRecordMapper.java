package cn.learnloop.system.agent.mapper;

import cn.learnloop.system.agent.record.*;
import cn.learnloop.system.agent.domain.entity.LearningRecordEntity;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;

import org.apache.ibatis.annotations.*;
import java.util.List;

@Mapper
public interface LearningRecordMapper extends BaseMapper<LearningRecordEntity> {
    String OWN = " course_id=#{r.courseId} AND owner_id=#{r.actor.userId} AND NOT deleted ";
    String READ = "SELECT id,type,title,body,wrong_answer,analysis,point_id,version,create_time,update_time,accepted_draft_id FROM learning_record WHERE " + OWN;

    @Select("<script>SELECT id::text AS id,type,title,left(body,80) AS body FROM learning_record WHERE " + OWN
            + "<if test='pointId != null'> AND point_id=#{pointId}</if>"
            + " ORDER BY update_time DESC,id DESC</script>")
    List<ILearningRecordService.SummaryVO> list(@Param("r") RecordRequest request, @Param("pointId") Long pointId);

    @Select(READ + " AND id=#{id}")
    LearningRecord find(@Param("r") RecordRequest request, @Param("id") Long id);

    @Update("""
            UPDATE learning_record SET title=#{b.title},body=#{b.body},wrong_answer=#{b.wrongAnswer},
                analysis=#{b.analysis},point_id=#{b.pointId},accepted_draft_id=NULL,version=version+1,
                update_time=#{et.updateTime},updater=#{et.updater} WHERE
            """ + OWN + " AND id=#{id} AND type=#{b.type} AND version=#{b.version}")
    int edit(@Param("r") RecordRequest request, @Param("id") Long id, @Param("b") LearningRecordBO body,
             @Param("et") LearningRecordEntity audit);

    @Update("UPDATE learning_record SET deleted=TRUE,version=version+1,update_time=#{et.updateTime},updater=#{et.updater} WHERE "
            + OWN + " AND id=#{id} AND version=#{version}")
    int softDelete(@Param("r") RecordRequest request, @Param("id") Long id, @Param("version") int version,
                   @Param("et") LearningRecordEntity audit);
}
