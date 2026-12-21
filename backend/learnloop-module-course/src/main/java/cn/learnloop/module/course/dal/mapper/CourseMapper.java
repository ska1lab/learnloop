package cn.learnloop.module.course.dal.mapper;

import cn.learnloop.module.course.dal.dataobject.CourseDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;

public interface CourseMapper extends BaseMapper<CourseDO> {
    default CourseDO selectByCode(String code) {
        return selectOne(Wrappers.<CourseDO>lambdaQuery().eq(CourseDO::getCode, code));
    }
}
