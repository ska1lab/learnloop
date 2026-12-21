package cn.learnloop.framework.mybatis.core.dataobject;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableLogic;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 基础数据对象（PostgreSQL 审计字段与逻辑删除约定）。
 */
@Data
public abstract class BaseDO implements Serializable {

    /** 创建时间 */
    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    /** 最后更新时间 */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;

    /** 创建者用户 ID（未登录场景为空字符串） */
    @TableField(fill = FieldFill.INSERT)
    private String creator;

    /** 更新者用户 ID（未登录场景为空字符串） */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private String updater;

    /** 是否逻辑删除（PostgreSQL BOOLEAN） */
    @TableLogic
    private Boolean deleted;
}
