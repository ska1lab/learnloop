package cn.learnloop.system.system.service.bootstrap;

import java.util.ArrayList;
import java.util.List;

/**
 * 开发与测试环境虚构演示账号清单（全部为虚构数据，密码仅由运行时 {@code LEARNLOOP_DEMO_PASSWORD} 注入）。
 */
public final class DemoDataAccounts {

    public static final String DEMO_CREATOR = "demo-seed";

    private DemoDataAccounts() {
    }

    public record StudentAccount(String username,
                                 String realName,
                                 String major,
                                 String grade,
                                 String className,
                                 boolean enabled) {
    }

    public static final List<StudentAccount> STUDENTS = buildStudents();

    public static List<StudentAccount> c1ExtraStudentAccounts() {
        return STUDENTS.stream()
                .filter(account -> isC1Extra(account.username()))
                .toList();
    }

    public static boolean isC1Extra(String username) {
        return username.startsWith("20230011")
                || username.startsWith("00202311")
                || username.startsWith("202300119");
    }

    private static List<StudentAccount> buildStudents() {
        List<StudentAccount> accounts = new ArrayList<>();
        accounts.add(new StudentAccount("2023001001", "演示学生甲", "软件工程", "2023", "一班", true));
        accounts.add(new StudentAccount("2023001002", "演示学生乙", "软件工程", "2023", "一班", true));
        accounts.add(new StudentAccount("2023001003", "演示禁用学生", "软件工程", "2023", "二班", false));
        accounts.add(new StudentAccount("0020231001", "演示前导零学生", "软件工程", "2023", "一班", true));
        accounts.add(new StudentAccount("2023001004", "演示未入课学生", "计算机科学", "2023", "三班", true));

        for (int index = 1; index <= 28; index++) {
            int suffix = 1100 + index;
            accounts.add(new StudentAccount(
                    "202300" + suffix,
                    String.format("演示学生%02d", index),
                    "软件工程",
                    "2023",
                    index <= 14 ? "一班" : "二班",
                    true));
        }
        accounts.add(new StudentAccount("0020231101", "演示前导零学生甲", "软件工程", "2023", "一班", true));
        accounts.add(new StudentAccount("0020231102", "演示前导零学生乙", "软件工程", "2023", "一班", true));
        accounts.add(new StudentAccount("2023001198", "演示禁用学生甲", "软件工程", "2023", "二班", false));
        accounts.add(new StudentAccount("2023001199", "演示禁用学生乙", "软件工程", "2023", "二班", false));
        accounts.add(new StudentAccount("2023001190", "演示退课重入学生", "软件工程", "2023", "一班", true));
        accounts.add(new StudentAccount("2023001191", "演示已退课学生", "软件工程", "2023", "二班", true));
        accounts.add(new StudentAccount("2023001192", "演示新入课学生", "软件工程", "2023", "一班", true));
        return List.copyOf(accounts);
    }
}
