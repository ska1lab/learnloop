package cn.learnloop.system.ai.indexing.domain.bo;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSetter;
import lombok.AccessLevel;
import lombok.Getter;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 教师触发索引重建请求体（POST /api/web/courses/{courseId}/rag-index/rebuild）。
 * <p>scope=COURSE 重建整课；scope=MATERIAL 必须提供 materialId。</p>
 */
@Getter
@JsonIgnoreProperties(ignoreUnknown = false)
public class RebuildIndexBO {

    private String scope;

    private Long materialId;

    @Getter(AccessLevel.NONE)
    private final Set<String> unknownFields = new LinkedHashSet<>();

    @JsonSetter("scope")
    public void setScope(String scope) {
        this.scope = scope;
    }

    @JsonSetter("materialId")
    public void setMaterialId(Object raw) {
        if (raw == null) {
            this.materialId = null;
            return;
        }
        if (raw instanceof Number number) {
            this.materialId = number.longValue();
            return;
        }
        if (raw instanceof String text && !text.isBlank()) {
            try {
                this.materialId = Long.parseLong(text.strip());
            } catch (NumberFormatException ex) {
                this.materialId = null;
            }
            return;
        }
        this.materialId = null;
    }

    @JsonAnySetter
    public void captureUnknownField(String name, Object value) {
        if (name != null) {
            this.unknownFields.add(name);
        }
    }

    @JsonIgnore
    public boolean hasUnknownFields() {
        return !unknownFields.isEmpty();
    }
}
