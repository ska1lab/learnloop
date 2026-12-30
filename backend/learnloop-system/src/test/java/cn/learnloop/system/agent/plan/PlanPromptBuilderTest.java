package cn.learnloop.system.agent.plan;

import cn.learnloop.system.agent.domain.enums.AgentScene;
import cn.learnloop.system.agent.support.AgentProfileRegistry;
import cn.learnloop.system.agent.support.AgentPromptBuilder.PromptSpec;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class PlanPromptBuilderTest {

    @Test
    void buildExplicitlyForbidsExtraAndNullFieldsInPlanItems() {
        AgentProfileRegistry registry = new AgentProfileRegistry();
        AgentProfileRegistry.AgentProfile profile = registry.resolve("STUDENT", AgentScene.PLAN_ADJUSTMENT);
        PlanPromptBuilder builder = new PlanPromptBuilder();

        PromptSpec spec = builder.build(
                profile,
                true,
                "复习数据库索引",
                60,
                LocalDate.of(2026, 12, 30),
                LocalDate.of(2026, 12, 30),
                LocalDate.of(2027, 1, 5),
                "{\"items\":[{\"id\":1,\"completed\":true}]}",
                "[]",
                "[]",
                "[]",
                List.of(),
                List.of(),
                0,
                3
        );

        String system = spec.system();
        assertTrue(system.contains("completed"), "system prompt must explicitly mention forbidding completed field");
        assertTrue(system.contains("version"), "system prompt must explicitly mention forbidding version field");
        assertTrue(system.contains("null"), "system prompt must explicitly forbid null-valued fields");
        assertTrue(system.contains("省略 pointId") && system.contains("省略 taskId"),
                "system prompt must instruct omitting unused taskId/pointId keys");
    }
}
