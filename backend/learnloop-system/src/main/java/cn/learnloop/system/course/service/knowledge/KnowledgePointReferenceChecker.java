package cn.learnloop.system.course.service.knowledge;

import cn.learnloop.system.course.domain.entity.KnowledgePoint;

/**
 * 知识点/章节删除前引用保护扩展点（类似 {@code CourseDeletableChecker}）。
 * <p>后续 M2.3 任务草稿/已发布任务关联、M3 资料关联、学习记录关联均通过实现此接口接入；
 * 私人学习记录拦截时仅返回安全提示（如“存在关联学习记录”），严禁披露学生身份、内容或数量。</p>
 */
public interface KnowledgePointReferenceChecker {

    ReferenceCheckResult check(Long courseId, KnowledgePoint target);

    record ReferenceCheckResult(boolean blocked, String reasonCode, String safeMessage) {

        public static ReferenceCheckResult allowed() {
            return new ReferenceCheckResult(false, null, null);
        }

        public static ReferenceCheckResult blocked(String reasonCode, String safeMessage) {
            return new ReferenceCheckResult(true, reasonCode, safeMessage);
        }
    }
}
