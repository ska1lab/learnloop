package cn.learnloop.system.ai.qa.domain.bo;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSetter;
import lombok.AccessLevel;
import lombok.Getter;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 会话创建/检索诊断的检索范围请求体。仅允许 type / materialIds / knowledgePointId。
 */
@Getter
@JsonIgnoreProperties(ignoreUnknown = false)
public class QaScopeBO {

    private String type;
    private List<Long> materialIds;
    private Long knowledgePointId;

    @Getter(AccessLevel.NONE)
    private final Set<String> unknownFields = new LinkedHashSet<>();

    @JsonSetter("type")
    public void setType(String type) {
        this.type = type;
    }

    @JsonSetter("materialIds")
    public void setMaterialIds(Object raw) {
        if (raw == null) {
            this.materialIds = null;
            return;
        }
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException("materialIds 必须为数组");
        }
        List<Long> parsed = new ArrayList<>();
        for (Object item : list) {
            Long id = parseLong(item);
            if (id == null) {
                throw new IllegalArgumentException("materialIds 必须为正整数");
            }
            parsed.add(id);
        }
        this.materialIds = parsed;
    }

    @JsonSetter("knowledgePointId")
    public void setKnowledgePointId(Object raw) {
        this.knowledgePointId = parseLong(raw);
    }

    @JsonAnySetter
    public void captureUnknownField(String name, Object value) {
        if (name != null) {
            unknownFields.add(name);
        }
    }

    @JsonIgnore
    public boolean hasUnknownFields() {
        return !unknownFields.isEmpty();
    }

    private static Long parseLong(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof Integer || raw instanceof Short || raw instanceof Byte || raw instanceof Long) {
            return ((Number) raw).longValue();
        }
        if (raw instanceof BigInteger integer) {
            try {
                return integer.longValueExact();
            } catch (ArithmeticException ex) {
                throw new IllegalArgumentException("ID 超出有效整数范围");
            }
        }
        if (raw instanceof BigDecimal decimal) {
            try {
                return decimal.longValueExact();
            } catch (ArithmeticException ex) {
                throw new IllegalArgumentException("ID 必须为正整数");
            }
        }
        if (raw instanceof Number number) {
            double value = number.doubleValue();
            if (!Double.isFinite(value) || value != Math.rint(value)
                    || value < Long.MIN_VALUE || value > Long.MAX_VALUE) {
                throw new IllegalArgumentException("ID 必须为正整数");
            }
            return (long) value;
        }
        if (raw instanceof String text) {
            String trimmed = text.strip();
            if (trimmed.isEmpty()) {
                throw new IllegalArgumentException("ID 必须为正整数");
            }
            try {
                return Long.parseLong(trimmed);
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("ID 必须为正整数");
            }
        }
        throw new IllegalArgumentException("ID 必须为正整数");
    }
}
