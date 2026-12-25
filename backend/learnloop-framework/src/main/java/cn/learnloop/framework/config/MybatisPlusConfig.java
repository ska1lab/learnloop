package cn.learnloop.framework.config;

import cn.learnloop.framework.handler.CurrentUserIdSupplier;
import cn.learnloop.framework.handler.DefaultDBFieldHandler;
import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.util.Optional;

/**
 * MyBatis-Plus 配置（仅 PostgreSQL 方言）。
 */
@Configuration
@MapperScan("cn.learnloop.system.**.mapper")
public class MybatisPlusConfig {

    @Bean
    @ConditionalOnMissingBean
    public Clock learnLoopUtcClock() {
        return Clock.systemUTC();
    }

    @Bean
    @ConditionalOnMissingBean
    public MybatisPlusInterceptor mybatisPlusInterceptor() {
        MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.POSTGRE_SQL));
        return interceptor;
    }

    @Bean
    @ConditionalOnMissingBean
    public MetaObjectHandler defaultDBFieldHandler(ObjectProvider<CurrentUserIdSupplier> userIdSupplierProvider,
                                                   ObjectProvider<Clock> clockProvider) {
        CurrentUserIdSupplier supplier = userIdSupplierProvider.getIfAvailable(() -> Optional::empty);
        Clock clock = clockProvider.getIfAvailable(Clock::systemUTC);
        return new DefaultDBFieldHandler(supplier, clock);
    }
}
