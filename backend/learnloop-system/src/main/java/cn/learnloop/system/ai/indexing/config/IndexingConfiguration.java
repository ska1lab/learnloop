package cn.learnloop.system.ai.indexing.config;

import cn.learnloop.system.ai.indexing.parser.MaterialDocumentParser;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 索引执行装配：提供无状态解析入口，解析器本身不访问数据库或网络。
 */
@Configuration
public class IndexingConfiguration {

    @Bean
    public MaterialDocumentParser materialDocumentParser() {
        return new MaterialDocumentParser();
    }
}
