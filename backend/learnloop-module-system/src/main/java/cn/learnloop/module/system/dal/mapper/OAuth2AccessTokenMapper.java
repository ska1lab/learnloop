package cn.learnloop.module.system.dal.mapper;

import cn.learnloop.module.system.dal.dataobject.OAuth2AccessTokenDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;

import java.util.List;

public interface OAuth2AccessTokenMapper extends BaseMapper<OAuth2AccessTokenDO> {

    default OAuth2AccessTokenDO selectByAccessToken(String accessToken) {
        return selectOne(Wrappers.<OAuth2AccessTokenDO>lambdaQuery()
                .eq(OAuth2AccessTokenDO::getAccessToken, accessToken));
    }

    default List<OAuth2AccessTokenDO> selectListByRefreshToken(String refreshToken) {
        return selectList(Wrappers.<OAuth2AccessTokenDO>lambdaQuery()
                .eq(OAuth2AccessTokenDO::getRefreshToken, refreshToken));
    }

    default List<OAuth2AccessTokenDO> selectListByUserId(Long userId) {
        return selectList(Wrappers.<OAuth2AccessTokenDO>lambdaQuery()
                .eq(OAuth2AccessTokenDO::getUserId, userId));
    }

    default int deleteByAccessToken(String accessToken) {
        return delete(Wrappers.<OAuth2AccessTokenDO>lambdaQuery()
                .eq(OAuth2AccessTokenDO::getAccessToken, accessToken));
    }

    default int deleteByRefreshToken(String refreshToken) {
        return delete(Wrappers.<OAuth2AccessTokenDO>lambdaQuery()
                .eq(OAuth2AccessTokenDO::getRefreshToken, refreshToken));
    }

    default int deleteByUserId(Long userId) {
        return delete(Wrappers.<OAuth2AccessTokenDO>lambdaQuery()
                .eq(OAuth2AccessTokenDO::getUserId, userId));
    }
}
