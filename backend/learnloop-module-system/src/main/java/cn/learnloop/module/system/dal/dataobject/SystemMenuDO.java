package cn.learnloop.module.system.dal.dataobject;

import cn.learnloop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("system_menu")
public class SystemMenuDO extends BaseDO {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    private String permission;
    private Integer type;
    private Long parentId;
    private String path;
    private Integer sort;
    private Integer status;
}
