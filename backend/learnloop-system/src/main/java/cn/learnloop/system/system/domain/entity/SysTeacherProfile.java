package cn.learnloop.system.system.domain.entity;

import cn.learnloop.common.domain.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 教师扩展资料表 {@code sys_teacher_profile}（共享 sys_user.id 主键）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_teacher_profile")
public class SysTeacherProfile extends BaseEntity {

    @TableId(value = "user_id", type = IdType.INPUT)
    private Long userId;

    private String professionalTitle;
}
