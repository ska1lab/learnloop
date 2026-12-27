package cn.learnloop.system.course.service.analytics;

/**
 * XLSX 文本安全：用户输入文本一律按字符串写入，并对可能被表格软件解释为公式的前导字符
 * 前置单引号中和。原本的数值计数不经过本函数，仍写为数值单元格。
 */
public final class SpreadsheetTextSafety {

    private SpreadsheetTextSafety() {
    }

    public static String neutralize(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        char first = value.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@'
                || first == '\t' || first == '\r' || first == '\n') {
            return "'" + value;
        }
        return value;
    }
}
