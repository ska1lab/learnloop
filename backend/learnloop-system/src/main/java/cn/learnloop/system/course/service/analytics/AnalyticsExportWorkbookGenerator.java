package cn.learnloop.system.course.service.analytics;

import cn.learnloop.system.course.domain.analytics.AnalyticsDataset;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * 受控导出工作簿生成器适配层：默认委托纯类 {@link AnalyticsExportWorkbook}，
 * 便于在集成测试中注入生成失败以验证“失败不交付文件”。
 */
@Component
public class AnalyticsExportWorkbookGenerator {

    public AnalyticsExportWorkbook.GeneratedWorkbook generate(Long courseId, AnalyticsDataset dataset)
            throws IOException {
        return AnalyticsExportWorkbook.generate(courseId, dataset);
    }
}
