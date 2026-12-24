package cn.learnloop.system.system.mapper;

import cn.learnloop.system.system.domain.entity.SysTeacherProfile;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;

/**
 * 教师扩展资料 Mapper。
 */
@Mapper
public interface SysTeacherProfileMapper extends BaseMapper<SysTeacherProfile> {

    @Select("SELECT * FROM sys_teacher_profile WHERE user_id = #{userId} AND deleted = FALSE")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    SysTeacherProfile selectActiveByUserId(@Param("userId") Long userId);

    int updateTeacherProfileByAdmin(@Param("userId") Long userId,
                                    @Param("professionalTitlePresent") boolean professionalTitlePresent,
                                    @Param("professionalTitle") String professionalTitle,
                                    @Param("updater") String updater,
                                    @Param("updatedAt") LocalDateTime updatedAt);
}
