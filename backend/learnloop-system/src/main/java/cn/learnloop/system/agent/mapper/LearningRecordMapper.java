package cn.learnloop.system.agent.mapper;

import cn.learnloop.system.agent.record.*;

import org.apache.ibatis.annotations.*;
import java.util.List;

@Mapper
public interface LearningRecordMapper {
    String OWN = " course_id=#{r.courseId} AND owner_id=#{r.actor.userId} AND NOT deleted ";
    String READ = "SELECT id,type,title,body,wrong_answer,analysis,point_id,version,create_time,update_time,accepted_draft_id FROM learning_record WHERE " + OWN;

    @Select(READ + " ORDER BY update_time DESC,id DESC")
    List<LearningRecord> list(@Param("r") RecordRequest request);

    @Select(READ + " AND id=#{id}")
    LearningRecord find(@Param("r") RecordRequest request, @Param("id") Long id);

    @Select(value = """
            INSERT INTO learning_record(course_id,owner_id,type,title,body,wrong_answer,analysis,point_id)
            VALUES(#{r.courseId},#{r.actor.userId},#{b.type},#{b.title},#{b.body},#{b.wrongAnswer},#{b.analysis},#{b.pointId})
            RETURNING id
            """, affectData = true)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Long create(@Param("r") RecordRequest request, @Param("b") LearningRecordBO body);

    @Update("""
            UPDATE learning_record SET title=#{b.title},body=#{b.body},wrong_answer=#{b.wrongAnswer},
                analysis=#{b.analysis},point_id=#{b.pointId},accepted_draft_id=NULL,version=version+1,
                update_time=CURRENT_TIMESTAMP AT TIME ZONE 'UTC' WHERE
            """ + OWN + " AND id=#{id} AND type=#{b.type} AND version=#{b.version}")
    int edit(@Param("r") RecordRequest request, @Param("id") Long id, @Param("b") LearningRecordBO body);

    @Update("UPDATE learning_record SET deleted=TRUE,version=version+1 WHERE " + OWN + " AND id=#{id} AND version=#{version}")
    int delete(@Param("r") RecordRequest request, @Param("id") Long id, @Param("version") int version);
}
