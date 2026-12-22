package cn.learnloop.system.system.mapper;

import cn.learnloop.system.system.domain.entity.SysStudentProfile;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 学生扩展资料 Mapper。
 */
@Mapper
public interface SysStudentProfileMapper extends BaseMapper<SysStudentProfile> {
}
