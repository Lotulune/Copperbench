package dev.copperbench.generator;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class GradleFailureOutputTest {
    @Test void compilerErrorsKeepWhatJavacSaysIsMissing() {
        var output = new GradleFailureOutput();
        error(output, "/src/main/java/Foo.java", "42", "cannot find symbol",
                "        Missing value;", "        ^", "  symbol:   class Missing", "  location: class Foo");
        error(output, "/src/main/java/Bar.java", "7", "找不到符号",
                "        missing();", "        ^", "  符号:   方法 missing()", "  位置: 类 Bar");
        error(output, "/src/main/java/Baz.java", "1", "';' expected", "    int x", "         ^");
        explanation(output, "Execution failed for task ':compileJava'.", "> Compilation failed; see the compiler output below.");
        assertEquals("""
                src/main/java/Foo.java:42: cannot find symbol (symbol: class Missing; location: class Foo);
                src/main/java/Bar.java:7: 找不到符号 (符号: 方法 missing(); 位置: 类 Bar);
                src/main/java/Baz.java:1: ';' expected""", output.summary());
    }

    @Test void onlyTheFirstErrorsAreListedAndTheRestAreCounted() {
        var output = new GradleFailureOutput();
        for (int line = 1; line <= 5; line++)
            error(output, "/A.java", "" + line, "error " + line, "  x", "  ^", "  symbol: class X" + line);
        assertEquals("""
                A.java:1: error 1 (symbol: class X1);
                A.java:2: error 2 (symbol: class X2);
                A.java:3: error 3 (symbol: class X3)
                (+2 more compile errors)""", output.summary());
        assertEquals(output.summary(), output.summary(), "Reading the summary must not change it");
    }

    @Test void detailsMayEndWithTheOutput() {
        var output = new GradleFailureOutput();
        error(output, "/A.java", "1", "cannot find symbol", "  x", "  ^", "  symbol: class X");
        assertEquals("A.java:1: cannot find symbol (symbol: class X)", output.summary());
        assertEquals("A.java:1: cannot find symbol (symbol: class X)", output.summary());
    }

    @Test void withoutCompilerErrorsGradlesFirstExplanationIsKept() {
        var output = new GradleFailureOutput();
        output.line("> Task :compileJava FAILED");
        assertNull(output.summary());
        explanation(output, "A problem occurred configuring root project 'mod'.", "", "> Could not resolve all files for configuration ':classpath'.",
                "   > Could not resolve net.example:library:1.0.");
        explanation(output, "A later failure of the same run.");
        output.line("BUILD FAILED in 3s");
        assertEquals("""
                A problem occurred configuring root project 'mod'.
                Could not resolve all files for configuration ':classpath'.
                Could not resolve net.example:library:1.0.""", output.summary());
    }

    @Test void ordinaryOutputExplainsNothing() {
        var output = new GradleFailureOutput();
        for (String line : new String[] { "* Try:", "> Run with --info", "symbol: not from javac", "^", null, "" }) output.line(line);
        assertNull(output.summary());
    }

    private static void error(GradleFailureOutput output, String path, String line, String message, String... following) {
        output.line("C:\\mod" + path + ":" + line + ": error: " + message);
        output.compileError(path, line, message);
        for (String detail : following) output.line(detail);
    }

    private static void explanation(GradleFailureOutput output, String... lines) {
        output.line("FAILURE: Build failed with an exception.");
        output.line("");
        output.line("* What went wrong:");
        for (String line : lines) output.line(line);
        output.line("");
        output.line("* Try:");
        output.line("> Run with --stacktrace option to get the stack trace.");
    }
}
