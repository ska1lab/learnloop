package cn.learnloop.framework.mybatis.config;

import cn.learnloop.framework.mybatis.core.handler.CurrentUserIdSupplier;
import cn.learnloop.framework.mybatis.core.handler.DefaultDBFieldHandler;
import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

import java.util.Optional;

/**
 * MyBatis-Plus 自动装配（仅 PostgreSQL 方言）。
 */
@AutoConfiguration
public class LearnLoopMybatisAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.POSTGRE_SQL));
        return interceptor;
    }

    @Bean
    @ConditionalOnMissingBean
    public MetaObjectHandler defaultDBFieldHandler(ObjectProvider<CurrentUserIdSupplier> userIdSupplierProvider) {
        CurrentUserIdSupplier supplier = userIdSupplierProvider.getIfAvailable(() -> Optional::empty);
        return new DefaultDBFieldHandler(supplier);
    }
}
