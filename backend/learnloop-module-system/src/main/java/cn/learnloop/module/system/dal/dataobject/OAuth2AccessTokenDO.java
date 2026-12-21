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
@TableName("system_oauth2_access_token")
public class OAuth2AccessTokenDO extends BaseDO {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String accessToken;
    private String refreshToken;
    private Long userId;
    private String userType;
    private LocalDateTime expiresTime;
}
