package cn.learnloop.system.ai.qa.domain.bo;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSetter;
import lombok.AccessLevel;
import lombok.Getter;

import java.util.LinkedHashSet;
import java.util.Set;

@Getter
@JsonIgnoreProperties(ignoreUnknown = false)
public class QaFeedbackSubmitBO {

    private String rating;
    private String reasonCode;
    private String comment;

    @Getter(AccessLevel.NONE)
    private final Set<String> unknownFields = new LinkedHashSet<>();

    @JsonSetter("rating")
    public void setRating(String rating) {
        this.rating = rating;
    }

    @JsonSetter("reasonCode")
    public void setReasonCode(String reasonCode) {
        this.reasonCode = reasonCode;
    }

    @JsonSetter("comment")
    public void setComment(String comment) {
        this.comment = comment;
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
}
