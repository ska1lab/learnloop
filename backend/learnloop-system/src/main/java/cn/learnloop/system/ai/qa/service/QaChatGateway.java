package cn.learnloop.system.ai.qa.service;

import cn.learnloop.system.ai.domain.enums.AiCallPurpose;
import cn.learnloop.system.ai.domain.enums.AiModelType;
import cn.learnloop.system.ai.qa.support.QaPromptBuilder;
import cn.learnloop.system.ai.service.model.AiCallControl;
import cn.learnloop.system.ai.service.model.AiCallExecutor;
import cn.learnloop.system.ai.service.model.AiCallOutput;
import cn.learnloop.system.ai.service.model.AiCallResult;
import cn.learnloop.system.ai.service.model.DynamicAiModelRegistry;
import cn.learnloop.system.ai.service.model.ModelLease;
import cn.learnloop.system.ai.service.monitoring.AiMalformedResponseException;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 问答对话模型调用封装：系统指令、可信历史消息与用户/证据消息分离，
 * 流式配置下收集完整输出后再统一校验，不在生成过程中向客户端吐出未校验正文。
 */
@Component
@RequiredArgsConstructor
public class QaChatGateway {

    private static final String TASK_REF = "qa-chat";

    private final DynamicAiModelRegistry modelRegistry;
    private final AiCallExecutor callExecutor;

    public AiCallResult<String> generate(QaPromptBuilder.PromptSpec spec,
                                         AiCallPurpose purpose,
                                         String turnRef,
                                         AiCallControl control) {
        List<Message> messages = buildMessages(spec);
        Prompt prompt = new Prompt(messages);
        return callExecutor.execute(
                AiModelType.CHAT,
                purpose,
                TASK_REF,
                turnRef,
                () -> modelRegistry.acquire(AiModelType.CHAT),
                lease -> invoke(lease, prompt),
                control
        );
    }

    private List<Message> buildMessages(QaPromptBuilder.PromptSpec spec) {
        List<Message> messages = new ArrayList<>();
        messages.add(new SystemMessage(spec.system()));
        if (spec.history() != null) {
            for (QaPromptBuilder.PromptMessage item : spec.history()) {
                if ("ASSISTANT".equals(item.role())) {
                    messages.add(new AssistantMessage(item.content()));
                } else {
                    messages.add(new UserMessage(item.content()));
                }
            }
        }
        messages.add(new UserMessage(spec.user()));
        return messages;
    }

    private AiCallOutput<String> invoke(ModelLease lease, Prompt prompt) {
        boolean streaming = lease.versionSnapshot() != null
                && Boolean.TRUE.equals(lease.versionSnapshot().getStreamEnabled());
        if (streaming) {
            List<ChatResponse> chunks = lease.chatModel().stream(prompt).collectList().block();
            if (chunks == null || chunks.isEmpty()) {
                throw new AiMalformedResponseException();
            }
            StringBuilder text = new StringBuilder();
            ChatResponse last = null;
            for (ChatResponse chunk : chunks) {
                if (chunk == null) {
                    continue;
                }
                last = chunk;
                if (chunk.getResult() != null && chunk.getResult().getOutput() != null
                        && chunk.getResult().getOutput().getText() != null) {
                    text.append(chunk.getResult().getOutput().getText());
                }
            }
            if (text.toString().isBlank()) {
                throw new AiMalformedResponseException();
            }
            return toOutput(text.toString(), last);
        }
        ChatResponse response = lease.chatModel().call(prompt);
        if (response == null || response.getResult() == null || response.getResult().getOutput() == null) {
            throw new AiMalformedResponseException();
        }
        String text = response.getResult().getOutput().getText();
        if (text == null || text.isBlank()) {
            throw new AiMalformedResponseException();
        }
        return toOutput(text, response);
    }

    private AiCallOutput<String> toOutput(String text, ChatResponse response) {
        Integer inputTokens = null;
        Integer outputTokens = null;
        Integer totalTokens = null;
        if (response != null && response.getMetadata() != null) {
            Usage usage = response.getMetadata().getUsage();
            if (usage != null) {
                inputTokens = tokenOrNull(usage.getPromptTokens());
                outputTokens = tokenOrNull(usage.getCompletionTokens());
                totalTokens = tokenOrNull(usage.getTotalTokens());
            }
        }
        return AiCallOutput.withUsage(text, inputTokens, outputTokens, totalTokens);
    }

    private static Integer tokenOrNull(Integer tokens) {
        return tokens == null || tokens < 0 ? null : tokens;
    }
}
