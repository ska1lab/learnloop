package cn.learnloop.module.system.dal.dataobject;

import cn.learnloop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("system_oauth2_refresh_token")
public class OAuth2RefreshTokenDO extends BaseDO {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String refreshToken;
    private Long userId;
    private String userType;
    private LocalDateTime expiresTime;
}
