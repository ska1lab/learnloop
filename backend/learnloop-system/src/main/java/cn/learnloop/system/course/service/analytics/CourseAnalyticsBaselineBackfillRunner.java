package cn.learnloop.system.course.service.analytics;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 启动补建存量归档课程基线快照；在演示账号/演示课程之后执行，不阻塞启动。
 */
@Slf4j
@Component
@Order(30)
@RequiredArgsConstructor
public class CourseAnalyticsBaselineBackfillRunner implements ApplicationRunner {

    private final CourseAnalyticsBaselineBackfillService backfillService;

    @Override
    public void run(ApplicationArguments args) {
        try {
            int created = backfillService.backfillMissing();
            if (created > 0) {
                log.info("[course-analytics][baseline backfill completed created={}]", created);
            }
        } catch (RuntimeException ex) {
            log.warn("[course-analytics][baseline backfill skipped err={}]", ex.getClass().getSimpleName());
        }
    }
}
