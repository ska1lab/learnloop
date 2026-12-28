package cn.learnloop.system.ai.indexing.domain.enums;

/**
 * 课程问答索引状态：READY 可检索；REBUILD_REQUIRED 因向量空间切换暂停，须教师逐资料/整课重建或排除后恢复。
 */
public enum IndexCourseState {
    READY,
    REBUILD_REQUIRED
}
