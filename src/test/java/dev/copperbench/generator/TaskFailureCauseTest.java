package dev.copperbench.generator;

import dev.copperbench.core.application.WorkspaceTaskGateway.GenerationPreparationException;
import dev.copperbench.testing.McreatorTestRuntime;
import freemarker.template.Template;
import freemarker.template.TemplateException;
import net.mcreator.element.ModElementType;
import net.mcreator.element.types.Armor;
import net.mcreator.generator.template.TemplateGeneratorException;
import net.mcreator.generator.template.base.DefaultFreemarkerConfiguration;
import net.mcreator.workspace.Workspace;
import net.mcreator.workspace.elements.ModElement;
import net.mcreator.workspace.settings.WorkspaceSettings;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class TaskFailureCauseTest {
    @TempDir Path root;

    @BeforeAll static void initialize() throws Exception { McreatorTestRuntime.ensureInitialized(); }

    @Test void sharedTemplateErrorNamesTheElementWhoseTurnItWas() throws Exception {
        var settings = new WorkspaceSettings("failure_cause"); settings.setCurrentGenerator("fabric-1.21.1");
        settings.setModName("Failure cause"); settings.setVersion("1.0.0");
        try (Workspace workspace = Workspace.createWorkspace(root.resolve("failure_cause.mcreator").toFile(), settings)) {
            Armor complete = armor(workspace, "copper_armor"), broken = armor(workspace, "ruby_armor");
            complete.armorTextureFile = "copper"; broken.armorTextureFile = null;
            // Shared templates loop over every element of a type, as armor/piglinai_mixin.java.ftl does.
            TemplateException error = failing("armor/shared.java.ftl",
                    "<#list armors as armor>\n<#if armor.armorTextureFile.toString()?has_content></#if></#list>",
                    Map.of("armors", List.of(complete, broken)));
            var cause = TaskFailureCause.of(preparation(new IOException("Base generation failed", new TemplateGeneratorException(error))), null, root);
            assertEquals("ruby_armor", cause.elementName());
            assertEquals("armor", cause.elementType());
            assertEquals("armor/shared.java.ftl", cause.template());
            assertEquals(2, cause.templateLine());
            assertTrue(cause.text().startsWith("The following has evaluated to null or missing: ==> armor.armorTextureFile"), cause.text());
            assertFalse(cause.text().contains("Tip:"), cause.text());
            assertFalse(cause.text().contains("stack trace"), cause.text());
            assertTrue(cause.logLine().startsWith("Cause: armor \"ruby_armor\", template armor/shared.java.ftl line 2: The following"), cause.logLine());

            // An error outside the loop belongs to no element, even though the template can see two.
            TemplateException unrelated = failing("armor/shared.java.ftl", "<#list armors as armor></#list>${missing}",
                    Map.of("armors", List.of(complete, broken)));
            var base = TaskFailureCause.of(unrelated, null, root);
            assertNull(base.elementName());
            assertNull(base.elementType());
            assertEquals("armor/shared.java.ftl", base.template());
            assertFalse(base.args().has("elementName"));
        }
    }

    @Test void elementErrorsKeepTheirElementWithAndWithoutATemplate() throws Exception {
        var generator = new TemplateGeneratorException("Block state format 9 is not supported");
        var wrapped = new ElementGenerationException("ruby_block", "block", generator);
        var cause = TaskFailureCause.of(preparation(new IOException(wrapped.getMessage(), wrapped)), null, root);
        assertEquals("ruby_block", cause.elementName());
        assertEquals("block", cause.elementType());
        assertNull(cause.template());
        assertEquals("Block state format 9 is not supported", cause.text());
        assertEquals("Cause: block \"ruby_block\": Block state format 9 is not supported", cause.logLine());

        var unexpected = TaskFailureCause.of(new ElementGenerationException("ruby_block", "block",
                new IndexOutOfBoundsException("Index 3 out of bounds for length 0")), null, root);
        assertEquals("IndexOutOfBoundsException: Index 3 out of bounds for length 0", unexpected.text());
    }

    @Test void wrappersGiveWayToTheErrorTheyWrap() {
        var missing = new IOException("Bundled daemon startup helper is missing: "
                + root.resolveSibling("elsewhere").resolve("agent.jar"));
        var cause = TaskFailureCause.of(preparation(new IOException(
                "GENERATOR_DEPENDENCIES_UNAVAILABLE: import index could not be loaded", new UncheckedIOException(missing))), null, root);
        assertEquals("import index could not be loaded: Bundled daemon startup helper is missing: [path]/agent.jar", cause.text());
        assertEquals("NullPointerException", TaskFailureCause.of(new NullPointerException(), null, root).text());
        assertNull(TaskFailureCause.of(new GenerationPreparationException("FIELD_REFERENCE_INVALID", "Already specific", null), null, root));
        var circular = new IllegalStateException("outer");
        circular.initCause(new IllegalStateException("inner", circular));
        assertEquals("outer: inner", TaskFailureCause.of(circular, null, root).text());
    }

    @Test void processOutputWinsOverTheExitCode() {
        assertEquals("Could not resolve net.example:library:1.0", TaskFailureCause.of(
                new IllegalStateException("Fabric 1.21.1 build exited 1"), "Could not resolve net.example:library:1.0", root).text());
        assertEquals("Fabric 1.21.1 build exited 1",
                TaskFailureCause.of(new IllegalStateException("Fabric 1.21.1 build exited 1"), " ", root).text());
        // A Gradle run before the generation may have left output behind.
        assertEquals("no texture", TaskFailureCause.of(new ElementGenerationException("ruby_block", "block",
                new IllegalStateException("no texture")), "Could not resolve net.example:library:1.0", root).text());
        assertNull(TaskFailureCause.ofText(null, root));
        assertNull(TaskFailureCause.ofText("\n \n", root));
    }

    @Test void pathsStayInsideTheWorkspace() {
        Path task = root.resolve(".copperbench/task-runs/1/source");
        assertEquals("src/main/java/Foo.java:3", forward(TaskFailureCause.sanitize(
                task.resolve("src/main/java/Foo.java") + ":3", root, task)));
        assertEquals("src/main/java/Foo.java:3", TaskFailureCause.sanitize(
                root.toString().replace('\\', '/').toUpperCase() + "/src/main/java/Foo.java:3", root));
        // A folder that only starts like the workspace is not part of it.
        assertEquals("[path]/Foo.java", TaskFailureCause.sanitize("C:\\trial_other\\Foo.java", Path.of("C:\\trial")));
        String home = System.getProperty("user.home");
        for (String separator : List.of("\\", "/")) {
            String visible = TaskFailureCause.sanitize("Could not read " + home.replace("\\", separator) + separator
                    + ".gradle" + separator + "caches" + separator + "x.jar (denied)", root);
            assertEquals("Could not read [path]/x.jar (denied)", visible);
        }
        assertEquals("Process 'command '[path]/java.exe'' finished with non-zero exit value 1",
                TaskFailureCause.sanitize("Process 'command 'C:\\Program Files\\Java\\jdk 21\\bin\\java.exe'' finished with non-zero exit value 1", root));
        assertEquals("[path]/a.jar and [path]/b.jar", TaskFailureCause.sanitize("C:\\one two\\a.jar and D:/three/b.jar", root));
        assertEquals("at [path]/Foo.java:12: error, see [path]/cache",
                TaskFailureCause.sanitize("at /home/player/mod/Foo.java:12: error, see /tmp/cache", root));
        assertEquals("[path]/x", TaskFailureCause.sanitize("file:///C:/Users/player/x", root));
        assertEquals("[path]/share.txt", TaskFailureCause.sanitize("\\\\server\\private\\share.txt", root));
        // A workspace at the top of a drive, or one that holds the user's home, must not let the home through.
        Path homeFolder = Path.of(home);
        for (Path outer : List.of(homeFolder.getRoot(), homeFolder.getParent()))
            assertEquals("[path]/x.jar", TaskFailureCause.sanitize(homeFolder.resolve(".gradle").resolve("x.jar").toString(), outer));
        assertEquals("mods/trial/x.jar", forward(TaskFailureCause.sanitize(homeFolder.resolve("mods/trial/x.jar").toString(), homeFolder)));
        // Relative names, template names and URLs are not paths outside the workspace.
        for (String kept : List.of("armor/piglinai_mixin.java.ftl", "src/main/java/Foo.java:42: cannot find symbol",
                "https://maven.example/repo/library-1.0.pom", "elements/ruby.mod.json and a/b"))
            assertEquals(kept, TaskFailureCause.sanitize(kept, root));
    }

    @Test void secretsAndControlCharactersAreRemovedAndLengthIsBounded() {
        assertEquals("https://[REDACTED]@maven.example/repo", TaskFailureCause.sanitize("https://user:hunter2@maven.example/repo", root));
        String visible = TaskFailureCause.sanitize("token=abc123\nAuthorization: Basic Zm9v\nplain", root);
        assertFalse(visible.contains("abc123"), visible);
        assertFalse(visible.contains("Zm9v"), visible);
        assertTrue(visible.endsWith(" plain"), "A redacted line must not swallow the next one: " + visible);
        assertEquals("a b c", TaskFailureCause.sanitize("a\u0000b\u202e\t\r\n  c", root));
        String bounded = TaskFailureCause.sanitize("x".repeat(5000), root);
        assertTrue(bounded.endsWith("…"));
        assertTrue(bounded.length() <= 601);
        // The root error is what a caller cannot guess, so a long outer message must leave room for it.
        assertTrue(TaskFailureCause.of(new IllegalStateException("y".repeat(5000), new IOException("the reason")), null, root)
                .text().endsWith(": the reason"));
    }

    private static GenerationPreparationException preparation(Throwable cause) {
        return new GenerationPreparationException("GENERATOR_SOURCE_PREPARATION_FAILED", "Generator source preparation failed.", cause);
    }

    private static Armor armor(Workspace workspace, String name) {
        ModElement element = new ModElement(workspace, name, ModElementType.ARMOR);
        return new Armor(element);
    }

    private static TemplateException failing(String name, String source, Map<String, Object> model) throws IOException {
        var configuration = new DefaultFreemarkerConfiguration();
        Template template = new Template(name, source, configuration);
        return assertThrows(TemplateException.class,
                () -> template.process(model, new StringWriter(), configuration.getObjectWrapper()));
    }

    private static String forward(String path) { return path.replace('\\', '/'); }
}
