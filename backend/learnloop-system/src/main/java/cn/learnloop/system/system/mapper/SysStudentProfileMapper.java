package cn.learnloop.system.system.mapper;

import cn.learnloop.system.system.domain.entity.SysStudentProfile;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;

/**
 * 学生扩展资料 Mapper。
 */
@Mapper
public interface SysStudentProfileMapper extends BaseMapper<SysStudentProfile> {

    @Select("SELECT * FROM sys_student_profile WHERE user_id = #{userId} AND deleted = FALSE")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    SysStudentProfile selectActiveByUserId(@Param("userId") Long userId);

    int updateStudentProfileByAdmin(@Param("userId") Long userId,
                                    @Param("majorPresent") boolean majorPresent,
                                    @Param("major") String major,
                                    @Param("gradePresent") boolean gradePresent,
                                    @Param("grade") String grade,
                                    @Param("classNamePresent") boolean classNamePresent,
                                    @Param("className") String className,
                                    @Param("updater") String updater,
                                    @Param("updatedAt") LocalDateTime updatedAt);
}
