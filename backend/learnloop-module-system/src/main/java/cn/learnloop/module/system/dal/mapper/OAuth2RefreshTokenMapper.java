package cn.learnloop.module.system.dal.mapper;

import cn.learnloop.module.system.dal.dataobject.OAuth2RefreshTokenDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;

import java.util.List;

public interface OAuth2RefreshTokenMapper extends BaseMapper<OAuth2RefreshTokenDO> {

    default OAuth2RefreshTokenDO selectByRefreshToken(String refreshToken) {
        return selectOne(Wrappers.<OAuth2RefreshTokenDO>lambdaQuery()
                .eq(OAuth2RefreshTokenDO::getRefreshToken, refreshToken));
    }

    default List<OAuth2RefreshTokenDO> selectListByUserId(Long userId) {
        return selectList(Wrappers.<OAuth2RefreshTokenDO>lambdaQuery()
                .eq(OAuth2RefreshTokenDO::getUserId, userId));
    }

    default int deleteByRefreshToken(String refreshToken) {
        return delete(Wrappers.<OAuth2RefreshTokenDO>lambdaQuery()
                .eq(OAuth2RefreshTokenDO::getRefreshToken, refreshToken));
    }

    default int deleteByUserId(Long userId) {
        return delete(Wrappers.<OAuth2RefreshTokenDO>lambdaQuery()
                .eq(OAuth2RefreshTokenDO::getUserId, userId));
    }
}
