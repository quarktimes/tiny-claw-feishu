package com.tinyclaw;

import com.tinyclaw.eval.BenchmarkSuite;
import com.tinyclaw.eval.TestCase;

import java.util.List;

/**
 * Benchmark runner entry point.
 */
public class BenchmarkRunner {

    public static void main(String[] args) {
        String apiKey = System.getenv("ZHIPU_API_KEY");
        if (apiKey == null || apiKey.isBlank()) {
            System.err.println("请先导出 ZHIPU_API_KEY 环境变量进行跑分测试");
            System.exit(1);
        }

        
        List<TestCase> testCases = List.of(
                new TestCase(
                        "test_001_edit",
                        "测试模糊替换工具的准确性",
                        "echo '{\"name\": \"tiny-claw\", \"version\": \"v1.0.0\"}' > config.json",
                        "当前目录下有一个 config.json。请你使用 edit_file 工具，将其中的 version 从 v1.0.0 改为 v2.0.0。不要做其他多余操作。",
                        "grep '\"version\": \"v2.0.0\"' config.json",
                        15
                ),
                new TestCase(
                        "test_002_code_gen",
                        "测试代码阅读与创建新文件的综合能力",
                        "cat > MathUtils.java << 'JAVA'\npackage math;\n\npublic class MathUtils {\n    public static int multiply(int a, int b) {\n        return a * b;\n    }\n}\nJAVA",
                        "当前目录下有一个 MathUtils.java。请你仔细阅读它，然后在同级目录下，帮我写一个规范的单元测试文件 MathUtilsTest.java，用来测试 multiply 方法。请务必包含正常的测试用例。",
                        "javac MathUtils.java MathUtilsTest.java && java -ea org.junit.platform.console.ConsoleLauncher --select-class=MathUtilsTest 2>&1 || java MathUtilsTest 2>&1 || true",
                        10
                )
        );

        BenchmarkSuite suite = new BenchmarkSuite(apiKey, "glm-4.5-air");
        suite.runSuite(testCases);
    }
}
