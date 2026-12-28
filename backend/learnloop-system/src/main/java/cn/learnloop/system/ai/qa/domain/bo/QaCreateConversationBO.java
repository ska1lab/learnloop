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
public class QaCreateConversationBO {

    private String question;
    private QaScopeBO scope;

    @Getter(AccessLevel.NONE)
    private final Set<String> unknownFields = new LinkedHashSet<>();

    @JsonSetter("question")
    public void setQuestion(String question) {
        this.question = question;
    }

    @JsonSetter("scope")
    public void setScope(QaScopeBO scope) {
        this.scope = scope;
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
