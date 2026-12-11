package dev.copperbench.generator.fabric;

import com.google.gson.JsonObject;
import dev.copperbench.core.application.WorkspaceApplicationService;
import dev.copperbench.core.application.WorkspaceTaskGateway.GenerationPreparation;
import dev.copperbench.core.application.WorkspaceTaskGateway.GenerationPreparationException;
import dev.copperbench.core.contract.UiCore.*;
import dev.copperbench.core.workspace.RevisionedWorkspaceStore;
import dev.copperbench.core.workspace.WorkspaceState;
import dev.copperbench.generator.ElementGenerationException;
import dev.copperbench.generator.GradleProcessRunner;
import net.mcreator.generator.template.TemplateGeneratorException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** What GET_TASK, and with it the SDKs, MCP and the UI, says about why a task failed. */
class TaskFailureCauseDiagnosticTest {
    private static final RequestContext UI = new RequestContext(Actor.UI, PermissionProfile.WORKSPACE);
    private static final String BLOCK_ID = "00000000-0000-4000-8000-000000000001";
    @TempDir Path root;
    private final WorkspaceState state = Fabric1211GoldenWorkspace.create();

    @Test void failedElementIsNamedLocatedAndLogged() throws Exception {
        var element = new ElementGenerationException("trail_lamp", "block",
                new TemplateGeneratorException("Cannot read " + root.resolve("elements/trail_lamp.mod.json")));
        JsonObject result = run(Operation.GENERATE_WORKSPACE, failing(new GenerationPreparationException(
                "GENERATOR_SOURCE_PREPARATION_FAILED", "Generator source preparation failed.", new IOException(element.getMessage(), element))), null);
        JsonObject diagnostic = only(result);
        assertEquals("GENERATOR_SOURCE_PREPARATION_FAILED", diagnostic.get("code").getAsString());
        assertEquals("diagnostic.element_generation_failed", diagnostic.getAsJsonObject("message").get("key").getAsString());
        // The recipe of the golden workspace has the same name as its block.
        assertEquals(BLOCK_ID, diagnostic.get("elementId").getAsString());
        assertEquals(List.of("locate_element", "open_logs"), actions(diagnostic));
        JsonObject args = args(diagnostic);
        assertEquals("trail_lamp", args.get("elementName").getAsString());
        assertEquals("block", args.get("elementType").getAsString());
        assertEquals("Cannot read elements/trail_lamp.mod.json", args.get("cause").getAsString().replace('\\', '/'));
        assertEquals("Generator source preparation failed.", args.get("reason").getAsString());
        assertFalse(args.has("template"));
        var logs = errors(result);
        assertEquals(3, logs.size(), logs.toString());
        assertEquals("GENERATOR_SOURCE_PREPARATION_FAILED: Generator source preparation failed.", logs.get(0));
        assertEquals("Cause: block \"trail_lamp\": Cannot read elements/trail_lamp.mod.json", logs.get(1).replace('\\', '/'));
        assertTrue(logs.get(2).startsWith("Task failed. Error ID: "));
        assertFalse(result.toString().contains(root.toString().replace("\\", "\\\\")), result.toString());
    }

    @Test void causeSurvivesReopeningTheWorkspace() throws Exception {
        UUID taskId;
        var store = new RevisionedWorkspaceStore(); store.register(state);
        try (var tasks = gateway(store, null)) {
            tasks.setGenerationPreparation(failing(new ElementGenerationException("trail_lamp", "block", new NullPointerException("no texture"))));
            taskId = UUID.fromString(finish(store, tasks, Operation.BUILD_WORKSPACE).getAsJsonObject("task").get("id").getAsString());
        }
        try (var reopened = gateway(store, null)) {
            JsonObject diagnostic = reopened.diagnostics(state.id(), taskId).getFirst();
            assertEquals("NullPointerException: no texture", args(diagnostic).get("cause").getAsString());
            assertEquals(BLOCK_ID, diagnostic.get("elementId").getAsString());
        }
    }

    @Test void unexpectedElementErrorKeepsTheBackendCode() throws Exception {
        JsonObject diagnostic = only(run(Operation.GENERATE_WORKSPACE,
                failing(new ElementGenerationException("gone", "item", new IllegalStateException("no model"))), null));
        assertEquals("FABRIC_GENERATE_FAILED", diagnostic.get("code").getAsString());
        assertEquals("diagnostic.element_generation_failed", diagnostic.getAsJsonObject("message").get("key").getAsString());
        assertEquals("no model", args(diagnostic).get("cause").getAsString());
        // An element the workspace does not list is named but cannot be opened.
        assertTrue(diagnostic.get("elementId").isJsonNull());
        assertEquals(List.of("open_logs"), actions(diagnostic));
    }

    @Test void preparationWithoutAnElementShowsTheRootError() throws Exception {
        JsonObject diagnostic = only(run(Operation.BUILD_WORKSPACE, failing(new GenerationPreparationException(
                "GENERATOR_DEPENDENCIES_UNAVAILABLE", "Generator dependencies could not be prepared.", new IOException(
                "GENERATOR_DEPENDENCIES_UNAVAILABLE: import index could not be loaded", new IllegalStateException("helper is missing")))), null));
        assertEquals("GENERATOR_DEPENDENCIES_UNAVAILABLE", diagnostic.get("code").getAsString());
        assertEquals("diagnostic.generator_preparation_failed_because", diagnostic.getAsJsonObject("message").get("key").getAsString());
        assertEquals("import index could not be loaded: helper is missing", args(diagnostic).get("cause").getAsString());
        assertEquals(List.of("open_logs"), actions(diagnostic));
    }

    @Test void preparationThatIsAlreadySpecificIsUnchanged() throws Exception {
        JsonObject result = run(Operation.BUILD_WORKSPACE, failing(new GenerationPreparationException(
                "FIELD_REFERENCE_INVALID", "Element trail_lamp /drop: unknown item", null)), null);
        JsonObject diagnostic = only(result);
        assertEquals("diagnostic.generator_preparation_failed", diagnostic.getAsJsonObject("message").get("key").getAsString());
        assertEquals("Element trail_lamp /drop: unknown item", args(diagnostic).get("reason").getAsString());
        assertFalse(args(diagnostic).has("cause"));
        assertEquals(2, errors(result).size());
    }

    @Test void failedDependencyDownloadShowsGradlesExplanation() throws Exception {
        JsonObject diagnostic = only(run(Operation.GENERATE_WORKSPACE, (snapshot, folder, operation, output) -> {
            explanation(output, "Could not resolve net.example:library:1.0.");
            throw new GenerationPreparationException("GENERATOR_DEPENDENCIES_UNAVAILABLE", "Generator dependencies could not be prepared.",
                    new IOException("GENERATOR_DEPENDENCIES_UNAVAILABLE: setup exited 1"));
        }, null));
        assertEquals("Could not resolve net.example:library:1.0.", args(diagnostic).get("cause").getAsString());
    }

    @Test void buildShowsTheFirstCompilerErrorsBesideTheirOwnDiagnostics() throws Exception {
        String source = "src/main/java/dev/coppertrails/Broken.java";
        JsonObject result = run(Operation.BUILD_WORKSPACE, ready(), (folder, arguments, timeout, output) -> {
            output.accept(folder.resolve(source) + ":42: error: cannot find symbol");
            output.accept("        Missing value;");
            output.accept("        ^");
            output.accept("  symbol:   class Missing");
            explanation(output, "Execution failed for task ':compileJava'.");
            return new GradleProcessRunner.ProcessResult(1, false);
        });
        assertEquals(List.of("JAVA_COMPILE_ERROR", "FABRIC_BUILD_FAILED"), codes(result));
        JsonObject diagnostic = result.getAsJsonArray("diagnostics").get(1).getAsJsonObject();
        assertEquals("diagnostic.workspace_task_failed_because", diagnostic.getAsJsonObject("message").get("key").getAsString());
        assertEquals(source + ":42: cannot find symbol (symbol: class Missing)", args(diagnostic).get("cause").getAsString());
        assertTrue(errors(result).contains("Cause: " + source + ":42: cannot find symbol (symbol: class Missing)"));
    }

    @Test void everyGradleTaskExplainsItsFailure() throws Exception {
        for (Operation operation : List.of(Operation.BUILD_WORKSPACE, Operation.RUN_CLIENT, Operation.RUN_DATAGEN)) {
            JsonObject result = run(operation, ready(), (folder, arguments, timeout, output) -> {
                explanation(output, "Process 'command '" + Path.of(System.getProperty("user.home"), "jdk", "java.exe") + "'' failed");
                return new GradleProcessRunner.ProcessResult(1, false);
            });
            JsonObject diagnostic = only(result);
            assertEquals("Process 'command '[path]/java.exe'' failed", args(diagnostic).get("cause").getAsString(), operation.toString());
            assertTrue(diagnostic.getAsJsonObject("message").get("key").getAsString().endsWith("_failed_because")
                    || diagnostic.getAsJsonObject("message").get("key").getAsString().equals("diagnostic.task_process_exited_because"));
        }
    }

    @Test void exitWithoutAnExplanationIsUnchanged() throws Exception {
        JsonObject client = only(run(Operation.RUN_CLIENT, ready(), (folder, arguments, timeout, output) -> new GradleProcessRunner.ProcessResult(7, false)));
        assertEquals("FABRIC_RUN_CLIENT_EXITED", client.get("code").getAsString());
        assertEquals("diagnostic.task_process_exited", client.getAsJsonObject("message").get("key").getAsString());
        assertFalse(args(client).has("cause"));
    }

    @Test void processThatCannotStartShowsWhy() throws Exception {
        JsonObject diagnostic = only(run(Operation.BUILD_WORKSPACE, ready(), (folder, arguments, timeout, output) -> {
            throw new GradleProcessRunner.ProcessStartException("./gradlew", folder, new IOException("error=2, No such file or directory"));
        }));
        assertEquals("FABRIC_BUILD_PROCESS_START_FAILED", diagnostic.get("code").getAsString());
        assertEquals("diagnostic.workspace_process_start_failed_because", diagnostic.getAsJsonObject("message").get("key").getAsString());
        assertEquals("error=2, No such file or directory", args(diagnostic).get("cause").getAsString());
    }

    private static GenerationPreparation ready() { return (snapshot, folder, operation, output) -> { }; }

    private static GenerationPreparation failing(Exception failure) {
        return (snapshot, folder, operation, output) -> { throw failure; };
    }

    private static void explanation(java.util.function.Consumer<String> output, String line) {
        for (String printed : List.of("FAILURE: Build failed with an exception.", "", "* What went wrong:", line, "", "* Try:", "> Run with --info"))
            output.accept(printed);
    }

    private JsonObject run(Operation operation, GenerationPreparation preparation, GradleProcessRunner process) throws Exception {
        var store = new RevisionedWorkspaceStore(); store.register(state);
        try (var tasks = gateway(store, process)) {
            tasks.setGenerationPreparation(preparation);
            return finish(store, tasks, operation);
        }
    }

    private Fabric1211WorkspaceTaskGateway gateway(RevisionedWorkspaceStore store, GradleProcessRunner process) {
        return new Fabric1211WorkspaceTaskGateway(store, ignored -> root, Path.of(".").toAbsolutePath().normalize(),
                Clock.systemUTC(), UUID::randomUUID, (folder, arguments, timeout, output) -> {
                    if (process == null) throw new AssertionError("The task must stop before Gradle runs");
                    var result = process.run(folder, arguments, timeout, output);
                    return new Fabric1211ProcessRunner.ProcessResult(result.exitCode(), result.readinessMarkerSeen());
                });
    }

    private JsonObject finish(RevisionedWorkspaceStore store, Fabric1211WorkspaceTaskGateway tasks, Operation operation) throws Exception {
        var service = new WorkspaceApplicationService(store, tasks, Clock.systemUTC(), UUID::randomUUID);
        JsonObject payload = new JsonObject();
        payload.addProperty("clientMutationId", UUID.randomUUID().toString());
        payload.addProperty("scope", "workspace");
        var accepted = service.execute(Command.of(UUID.randomUUID(), state.id(), state.revision(), operation, payload), UI).result();
        assertEquals("accepted", accepted.status(), accepted.diagnostics().toString());
        JsonObject query = new JsonObject(); query.add("taskId", accepted.task().getAsJsonObject().get("id"));
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(20);
        while (System.nanoTime() < deadline) {
            JsonObject result = service.query(Query.of(UUID.randomUUID(), state.id(), Operation.GET_TASK, query), UI).data().getAsJsonObject();
            String status = result.getAsJsonObject("task").get("state").getAsString();
            if (Set.of("failed", "succeeded", "cancelled").contains(status)) {
                assertEquals("failed", status, result.toString());
                return result;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("The task did not finish");
    }

    private static JsonObject only(JsonObject result) {
        assertEquals(1, result.getAsJsonArray("diagnostics").size(), result.toString());
        return result.getAsJsonArray("diagnostics").get(0).getAsJsonObject();
    }

    private static JsonObject args(JsonObject diagnostic) { return diagnostic.getAsJsonObject("message").getAsJsonObject("args"); }

    private static List<String> codes(JsonObject result) {
        return result.getAsJsonArray("diagnostics").asList().stream().map(entry -> entry.getAsJsonObject().get("code").getAsString()).toList();
    }

    private static List<String> actions(JsonObject diagnostic) {
        return diagnostic.getAsJsonArray("actions").asList().stream().map(entry -> entry.getAsJsonObject().get("id").getAsString()).toList();
    }

    private static List<String> errors(JsonObject result) {
        return result.getAsJsonArray("logs").asList().stream().map(entry -> entry.getAsJsonObject())
                .filter(entry -> entry.get("level").getAsString().equals("error")).map(entry -> entry.get("text").getAsString()).toList();
    }
}
