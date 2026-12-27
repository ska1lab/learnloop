package cn.learnloop.system.course.service.analytics;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * M2.4 T11 P1 文本单元格公式注入中和工具测试。
 */
class SpreadsheetTextSafetyTest {

    @Test
    void prefixesSingleQuoteForSpreadsheetFormulaLeadingCharacters() {
        assertEquals("'=SUM(A1)", SpreadsheetTextSafety.neutralize("=SUM(A1)"));
        assertEquals("'+1+1", SpreadsheetTextSafety.neutralize("+1+1"));
        assertEquals("'-2", SpreadsheetTextSafety.neutralize("-2"));
        assertEquals("'@SUM(A1:A2)", SpreadsheetTextSafety.neutralize("@SUM(A1:A2)"));
        assertEquals("'\t=1", SpreadsheetTextSafety.neutralize("\t=1"));
        assertEquals("'\r=1", SpreadsheetTextSafety.neutralize("\r=1"));
        assertEquals("'\n=1", SpreadsheetTextSafety.neutralize("\n=1"));
        assertEquals("'=HYPERLINK(\"http://evil\")", SpreadsheetTextSafety.neutralize("=HYPERLINK(\"http://evil\")"));
    }

    @Test
    void preservesLeadingZerosChinesePlainValuesAndNull() {
        assertEquals("0020231001", SpreadsheetTextSafety.neutralize("0020231001"));
        assertEquals("2023001001", SpreadsheetTextSafety.neutralize("2023001001"));
        assertEquals("软件1班", SpreadsheetTextSafety.neutralize("软件1班"));
        assertEquals("普通文本", SpreadsheetTextSafety.neutralize("普通文本"));
        assertEquals(" =SUM(A1)", SpreadsheetTextSafety.neutralize(" =SUM(A1)"));
        assertEquals("", SpreadsheetTextSafety.neutralize(""));
        assertNull(SpreadsheetTextSafety.neutralize(null));
    }
}
