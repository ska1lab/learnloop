package cn.learnloop.system.ai.material.service;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.common.exception.enums.MaterialErrorCodeConstants;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterial;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterialFile;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterialVersion;
import cn.learnloop.system.ai.material.domain.enums.MaterialHiddenContentStatus;
import cn.learnloop.system.ai.material.domain.enums.MaterialVersionState;
import cn.learnloop.system.ai.material.domain.enums.MaterialVisibility;
import cn.learnloop.system.ai.material.mapper.CourseMaterialFileMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialVersionMapper;
import cn.learnloop.system.ai.material.storage.MaterialFileStorage;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.mapper.CourseMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 资料版本发布/切换守卫：供 E06 在同一事务内（先锁课程行再调用）复核候选版本可发布条件。
 * <p>锁顺序：调用方已持有 {@code course} 行锁；本守卫再锁 {@code course_material} 与版本行。</p>
 */
@Component
@RequiredArgsConstructor
public class MaterialVersionGuard {

    private final CourseMapper courseMapper;
    private final CourseMaterialMapper materialMapper;
    private final CourseMaterialVersionMapper versionMapper;
    private final CourseMaterialFileMapper fileMapper;
    private final MaterialFileStorage storage;

    public record GuardedMaterialVersion(Course course,
                                         CourseMaterial material,
                                         CourseMaterialVersion version,
                                         CourseMaterialFile file) {
    }

    /**
     * 发布/切换前复核：课程未归档、资料未删除/清理、版本为有效候选、原件存在且未请求清理，
     * 且资料为全课可见时版本可向学生开放（CLEAR 或 HIDDEN_DETECTED 且已确认，INDETERMINATE 永不允许）。
     */
    public GuardedMaterialVersion requirePublishableInTx(Long courseId, Long materialId, Long versionId) {
        if (courseId == null || materialId == null || versionId == null) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_VERSION_NOT_FOUND);
        }
        Course course = courseMapper.selectActiveById(courseId);
        if (course == null) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_NOT_AVAILABLE);
        }
        CourseStatus courseStatus = CourseStatus.fromCode(course.getStatus());
        if (courseStatus != CourseStatus.PREPARING && courseStatus != CourseStatus.ONGOING) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_STATUS_NOT_ALLOWED);
        }
        CourseMaterial material = materialMapper.selectByIdForUpdate(materialId);
        if (material == null
                || !courseId.equals(material.getCourseId())
                || Boolean.TRUE.equals(material.getDeleted())
                || material.getPurgedAt() != null) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_NOT_AVAILABLE);
        }
        CourseMaterialVersion version = versionMapper.selectInMaterialForUpdate(courseId, materialId, versionId);
        if (version == null) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_VERSION_NOT_FOUND);
        }
        if (!MaterialVersionState.CANDIDATE.name().equals(version.getState())) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_VERSION_NOT_PUBLISHABLE);
        }
        CourseMaterialFile file = fileMapper.selectById(version.getFileId());
        if (file == null || file.getPurgedAt() != null || file.getPurgeRequestedAt() != null
                || !storage.exists(file.getStorageKey())) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_ORIGINAL_MISSING);
        }
        if (MaterialVisibility.ALL_COURSE.name().equals(material.getVisibility()) && !isOpenableForStudents(version)) {
            if (MaterialHiddenContentStatus.INDETERMINATE.name().equals(version.getHiddenContentStatus())) {
                throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_HIDDEN_CONTENT_INDETERMINATE);
            }
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_HIDDEN_CONTENT_UNCONFIRMED);
        }
        return new GuardedMaterialVersion(course, material, version, file);
    }

    /**
     * 版本是否可向学生开放：CLEAR 永远可；HIDDEN_DETECTED 须教师按版本确认；INDETERMINATE 永不可。
     */
    public static boolean isOpenableForStudents(CourseMaterialVersion version) {
        if (version == null) {
            return false;
        }
        String status = version.getHiddenContentStatus();
        if (MaterialHiddenContentStatus.CLEAR.name().equals(status)) {
            return true;
        }
        if (MaterialHiddenContentStatus.HIDDEN_DETECTED.name().equals(status)) {
            return version.getHiddenConfirmedBy() != null && version.getHiddenConfirmedAt() != null;
        }
        return false;
    }
}
