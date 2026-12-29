package cn.learnloop.system.agent.support;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentOutputParserTest {

    private final AgentOutputParser parser = new AgentOutputParser(JsonMapper.builder().build());

    @Test
    void parsesValidFinalAndDeduplicatesCitations() {
        AgentOutputParser.ParsedAction action = parser.parse("""
                {"action":"final","title":"预习任务","instructions":"阅读并总结核心步骤","citations":[1,1,2]}
                """, 3);
        assertEquals(AgentOutputParser.ActionType.FINAL, action.type());
        assertTrue(action.valid());
        assertNull(action.errorCode());
        assertEquals("预习任务", action.finalAction().title());
        assertEquals("阅读并总结核心步骤", action.finalAction().instructions());
        assertEquals(List.of(1, 2), action.finalAction().citations());
    }

    @Test
    void rejectsInvalidFinalShapeAndCitations() {
        assertEquals(AgentOutputParser.ERROR_CITATIONS_INVALID,
                parser.parse("{\"action\":\"final\",\"title\":\"t\",\"instructions\":\"i\",\"citations\":[2]}", 1).errorCode());
        assertEquals(AgentOutputParser.ERROR_CITATIONS_INVALID,
                parser.parse("{\"action\":\"final\",\"title\":\"t\",\"instructions\":\"i\",\"citations\":[]}", 1).errorCode());
        assertEquals(AgentOutputParser.ERROR_CITATIONS_INVALID,
                parser.parse("{\"action\":\"final\",\"title\":\"t\",\"instructions\":\"i\",\"citations\":[\"1\"]}", 1).errorCode());
        assertEquals(AgentOutputParser.ERROR_TITLE_INVALID,
                parser.parse("{\"action\":\"final\",\"title\":\"  \",\"instructions\":\"i\",\"citations\":[1]}", 1).errorCode());
        String tooLong = "{\"action\":\"final\",\"title\":\"t\",\"instructions\":\"" + "x".repeat(5001)
                + "\",\"citations\":[1]}";
        assertEquals(AgentOutputParser.ERROR_INSTRUCTIONS_INVALID,
                parser.parse(tooLong, 1).errorCode());
        assertEquals(AgentOutputParser.ERROR_FIELD_INVALID,
                parser.parse("{\"action\":\"final\",\"title\":\"t\",\"instructions\":\"i\",\"citations\":[1],\"taskId\":\"1\"}", 1).errorCode());
    }

    @Test
    void parsesToolStrictlyAndRejectsUnknownOrExtraArguments() {
        AgentOutputParser.ParsedAction ok = parser.parse("""
                {"action":"tool","tool":"course_evidence_search","arguments":{"query":"需求分析"}}
                """, 1);
        assertEquals(AgentOutputParser.ActionType.TOOL, ok.type());
        assertTrue(ok.tool().validArguments());
        assertEquals("course_evidence_search", ok.tool().toolName());
        assertEquals("需求分析", ok.tool().query());

        AgentOutputParser.ParsedAction extraArg = parser.parse("""
                {"action":"tool","tool":"course_evidence_search","arguments":{"query":"q","courseId":"999"}}
                """, 1);
        assertEquals(AgentOutputParser.ActionType.TOOL, extraArg.type());
        assertFalse(extraArg.tool().validArguments());
        assertEquals(AgentOutputParser.ERROR_TOOL_INVALID, extraArg.tool().errorCode());

        AgentOutputParser.ParsedAction blank = parser.parse("""
                {"action":"tool","tool":"course_evidence_search","arguments":{"query":"  "}}
                """, 1);
        assertFalse(blank.tool().validArguments());
        assertFalse(blank.tool().validArguments());
    }

    @Test
    void parsesFeedbackStrictlyAndRejectsScoreSuggestions() {
        AgentOutputParser.ParsedAction ok = parser.parseFeedback("""
                {"action":"final","feedback":"先说明需求范围，再补充异常流程。","citations":[1,1]}
                """, 2);
        assertEquals(AgentOutputParser.ActionType.FINAL, ok.type());
        assertTrue(ok.valid());
        assertEquals("先说明需求范围，再补充异常流程。", ok.feedbackAction().feedback());
        assertEquals(List.of(1), ok.feedbackAction().citations());

        AgentOutputParser.ParsedAction tool = parser.parseFeedback("""
                {"action":"tool","tool":"course_evidence_search","arguments":{"query":"需求分析"}}
                """, 1);
        assertEquals(AgentOutputParser.ActionType.TOOL, tool.type());
        assertTrue(tool.tool().validArguments());

        assertEquals(AgentOutputParser.ActionType.INSUFFICIENT_EVIDENCE,
                parser.parseFeedback("{\"action\":\"insufficient_evidence\"}", 1).type());

        assertEquals(AgentOutputParser.ERROR_FIELD_INVALID,
                parser.parseFeedback("{\"action\":\"final\",\"feedback\":\"建议改进\",\"citations\":[1],\"score\":90}", 1).errorCode());
        assertEquals(AgentOutputParser.ERROR_FEEDBACK_INVALID,
                parser.parseFeedback("{\"action\":\"final\",\"feedback\":\"建议给 85 分\",\"citations\":[1]}", 1).errorCode());
        assertEquals(AgentOutputParser.ERROR_FEEDBACK_INVALID,
                parser.parseFeedback("{\"action\":\"final\",\"feedback\":\"得分：90\",\"citations\":[1]}", 1).errorCode());
        assertEquals(AgentOutputParser.ERROR_FEEDBACK_INVALID,
                parser.parseFeedback("{\"action\":\"final\",\"feedback\":\"  \",\"citations\":[1]}", 1).errorCode());
        assertEquals(AgentOutputParser.ERROR_CITATIONS_INVALID,
                parser.parseFeedback("{\"action\":\"final\",\"feedback\":\"建议改进\",\"citations\":[]}", 1).errorCode());

        for (String banned : new String[]{
                "建议评为 90/100，完成较好",
                "Your score is 90",
                "建议给 A 等级",
                "grade: A",
                "满分 100，继续保持",
                "建议给85分"}) {
            AgentOutputParser.ParsedAction rejected = parser.parseFeedback(
                    "{\"action\":\"final\",\"feedback\":\"" + banned + "\",\"citations\":[1]}", 1);
            assertEquals(AgentOutputParser.ERROR_FEEDBACK_INVALID, rejected.errorCode(), banned);
        }
        AgentOutputParser.ParsedAction safe = parser.parseFeedback(
                "{\"action\":\"final\",\"feedback\":\"建议在 5 分钟内完成补充说明，并检查边界条件。\",\"citations\":[1]}", 1);
        assertEquals(AgentOutputParser.ActionType.FINAL, safe.type());
    }

    @Test
    void parsesInsufficientAndRejectsMalformedOutput() {
        assertEquals(AgentOutputParser.ActionType.INSUFFICIENT_EVIDENCE,
                parser.parse("{\"action\":\"insufficient_evidence\"}", 1).type());
        assertEquals(AgentOutputParser.ERROR_UNPARSEABLE, parser.parse("not-json", 1).errorCode());
        assertEquals(AgentOutputParser.ERROR_ACTION_INVALID,
                parser.parse("{\"action\":\"publish_task\"}", 1).errorCode());
        assertEquals(AgentOutputParser.ERROR_FIELD_INVALID,
                parser.parse("{\"action\":\"insufficient_evidence\",\"extra\":1}", 1).errorCode());
    }
}
