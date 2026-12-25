package cn.learnloop.system.course.domain.entity;

import cn.learnloop.common.domain.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 课程主表 {@code course}。
 * <p>{@code lifecycleHistory} 列在 PostgreSQL 为 JSONB，读写须走显式 SQL 并带 {@code ::jsonb} / {@code ::text} 转换。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("course")
public class Course extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String courseNo;

    private String name;

    private String className;

    private Integer academicYear;

    /** FIRST / SECOND / SHORT */
    private String term;

    private String description;

    private String objective;

    private String coverKey;

    private LocalDate startDate;

    private LocalDate endDate;

    private Long ownerUserId;

    /** PREPARING / ONGOING / ARCHIVED */
    private String status;

    private LocalDateTime openedAt;

    private LocalDateTime archivedAt;

    /** JSONB 数组文本（[]） */
    private String lifecycleHistory;

    private Integer version;

    private String createIdempotencyKey;

    private String createRequestHash;
}
