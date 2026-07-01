package com.tinyclaw.tool;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests for EditFileTool's 4-level fuzzy matching strategy.
 */
class EditFileToolTest {

    // === Level 1: Exact match ===

    @Test
    @DisplayName("L1: exact match replaces unique occurrence")
    void exactMatch() {
        String content = "public class Hello {\n    public void run() {}\n}";
        String result = EditFileTool.fuzzyReplace(content, "public void run() {}", "public void execute() {}");
        assertEquals("public class Hello {\n    public void execute() {}\n}", result);
    }

    @Test
    @DisplayName("L1: multiple exact matches raises error")
    void exactMatchMultiple() {
        String content = "foo\nbar\nfoo";
        assertThrows(EditFileTool.EditFileException.class,
                () -> EditFileTool.fuzzyReplace(content, "foo", "baz"));
    }

    @Test
    @DisplayName("L1: no match falls through to L2")
    void exactMatchNotFound() {
        String content = "line1\nline2\nline3";
        assertThrows(EditFileTool.EditFileException.class,
                () -> EditFileTool.fuzzyReplace(content, "notfound", "replacement"));
    }

    // === Level 2: Newline normalization ===

    @Test
    @DisplayName("L2: match after \\r\\n normalization")
    void normalizeNewlines() {
        String content = "line1\r\nline2\r\nline3";
        String result = EditFileTool.fuzzyReplace(content, "line1\nline2", "start\nmiddle");
        assertEquals("start\nmiddle\nline3", result);
    }

    // === Level 3: Trim space ===

    @Test
    @DisplayName("L3: match with trimmed old_text")
    void trimSpaceMatch() {
        String content = "  hello world  \n  foo bar";
        String result = EditFileTool.fuzzyReplace(content, "hello world", "hi there");
        assertEquals("  hi there  \n  foo bar", result);
    }

    // === Level 4: Line-by-line trimmed matching ===

    @Test
    @DisplayName("L4: match with different indentation")
    void lineByLineIndentation() {
        String content = """
                public class Test {
                    public void method() {
                        System.out.println("hello");
                    }
                }
                """;
        String oldText = """
                public void method() {
                System.out.println("hello");
                }
                """;
        String newText = """
                public void method() {
                    System.out.println("world");
                }
                """;
        String result = EditFileTool.fuzzyReplace(content, oldText, newText);
        assertTrue(result.contains("System.out.println(\"world\")"), "Should replace content");
        assertTrue(result.contains("public class Test"), "Should preserve surrounding context");
    }

    @Test
    @DisplayName("L4: match multiple lines with varying indentation")
    void lineByLineMixedIndentation() {
        String content = """
                function test() {
                  const x = 1;
                    const y = 2;
                  return x + y;
                }
                """;
        String oldText = """
                  const x = 1;
                    const y = 2;
                """;
        String newText = "  const x = 10;\n    const y = 20;";
        String result = EditFileTool.fuzzyReplace(content, oldText, newText);
        assertTrue(result.contains("const x = 10"), "Should replace matched lines");
        assertTrue(result.contains("return x + y"), "Should preserve lines after match");
    }

    @Test
    @DisplayName("L4: no match when content too short")
    void lineByLineNoMatchShortContent() {
        String content = "short";
        String oldText = "very long text that doesn't fit";
        assertThrows(EditFileTool.EditFileException.class,
                () -> EditFileTool.fuzzyReplace(content, oldText, "new"));
    }

    @Test
    @DisplayName("L4: multiple fuzzy matches raises error")
    void lineByLineMultipleMatches() {
        String content = "a\nb\nc\na\nb\nc";
        String oldText = "a\nb";
        assertThrows(EditFileTool.EditFileException.class,
                () -> EditFileTool.fuzzyReplace(content, oldText, "x\ny"));
    }

    @Test
    @DisplayName("empty old_text falls through all levels")
    void emptyOldText() {
        String content = "some content";
        assertThrows(EditFileTool.EditFileException.class,
                () -> EditFileTool.fuzzyReplace(content, "", "new"));
    }

    @Test
    @DisplayName("replacement preserves non-matched lines")
    void preservesSurroundingContent() {
        String content = """
                first line
                second line
                third line
                fourth line
                """;
        String result = EditFileTool.fuzzyReplace(content, "second line\nthird line", "middle");
        assertEquals("first line\nmiddle\nfourth line\n", result);
    }
}
