package dev.copperbench.core.workspace.mcreator;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.copperbench.core.contract.UiCore.*;
import dev.copperbench.generator.fabric.Fabric1211WorkspaceTaskGateway;
import dev.copperbench.testing.McreatorTestRuntime;
import net.mcreator.workspace.Workspace;
import net.mcreator.workspace.settings.WorkspaceSettings;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** A real Fabric 1.21.1 generation that fails in a template; without a build.gradle no Gradle process is needed. */
class GenerationFailureCauseTest {
    @TempDir Path root;

    @BeforeAll static void initialize() throws Exception { McreatorTestRuntime.ensureInitialized(); }

    @Test void failedTemplateReachesEveryReaderOfTheTask() throws Exception {
        var settings = new WorkspaceSettings("failure_cause"); settings.setCurrentGenerator("fabric-1.21.1");
        settings.setModName("Failure cause"); settings.setVersion("1.0.0");
        try (Workspace workspace = Workspace.createWorkspace(root.resolve("failure_cause.mcreator").toFile(), settings);
             var session = MCreatorWorkspaceSession.attach(workspace,
                     store -> new Fabric1211WorkspaceTaskGateway(store, ignored -> root, Path.of(".").toAbsolutePath(), Clock.systemUTC(),
                             UUID::randomUUID, (folder, arguments, timeout, output) -> { throw new AssertionError("Generation must fail before Gradle"); }),
                     Clock.systemUTC(), UUID::randomUUID)) {
            create(session, 0, "sound_block"); create(session, 1, "broken_block");
            Path definition = root.resolve("elements/broken_block.mod.json");
            JsonObject document = JsonParser.parseString(Files.readString(definition)).getAsJsonObject();
            document.getAsJsonObject("definition").add("soundOnStep", JsonNull.INSTANCE);
            Files.writeString(definition, document.toString());
            workspace.getModElementManager().invalidateCache();
            byte[] before = Files.readAllBytes(root.resolve("failure_cause.mcreator"));

            JsonObject payload = new JsonObject(); payload.addProperty("scope", "workspace");
            payload.addProperty("clientMutationId", UUID.randomUUID().toString());
            var accepted = session.uiEntry().execute(Command.of(UUID.randomUUID(), session.workspaceId(), 2, Operation.GENERATE_WORKSPACE, payload)).result();
            assertEquals("accepted", accepted.status(), accepted.diagnostics().toString());
            JsonObject query = new JsonObject(); query.add("taskId", accepted.task().getAsJsonObject().get("id"));
            Query task = Query.of(UUID.randomUUID(), session.workspaceId(), Operation.GET_TASK, query);
            long deadline = System.nanoTime() + java.time.Duration.ofSeconds(60).toNanos();
            JsonObject result;
            do {
                result = session.uiEntry().query(task).data().getAsJsonObject();
                if (Set.of("failed", "succeeded", "cancelled").contains(result.getAsJsonObject("task").get("state").getAsString())) break;
                Thread.sleep(25);
            } while (System.nanoTime() < deadline);
            assertEquals("failed", result.getAsJsonObject("task").get("state").getAsString(), result.toString());
            JsonObject diagnostic = result.getAsJsonArray("diagnostics").get(0).getAsJsonObject();
            assertEquals("GENERATOR_SOURCE_PREPARATION_FAILED", diagnostic.get("code").getAsString(), result.toString());
            JsonObject args = diagnostic.getAsJsonObject("message").getAsJsonObject("args");
            assertEquals("diagnostic.element_template_failed", diagnostic.getAsJsonObject("message").get("key").getAsString(), result.toString());
            assertEquals("broken_block", args.get("elementName").getAsString());
            assertEquals("block", args.get("elementType").getAsString());
            assertTrue(args.get("template").getAsString().endsWith(".ftl"), args.toString());
            assertTrue(args.get("templateLine").getAsInt() > 0);
            assertTrue(args.get("cause").getAsString().contains("soundOnStep"), args.toString());
            assertNotNull(diagnostic.get("elementId").getAsString());
            assertTrue(result.getAsJsonArray("logs").toString().contains("Cause: block \\\"broken_block\\\", template "), result.toString());

            assertEquals(result, session.mcpEntry(PermissionProfile.READ_ONLY).query(task).data());
            assertEquals(result, session.headlessEntry(PermissionProfile.READ_ONLY).query(task).data());
            assertArrayEquals(before, Files.readAllBytes(root.resolve("failure_cause.mcreator")), "A failed generation is rolled back");
        }
    }

    private static void create(MCreatorWorkspaceSession session, long revision, String name) {
        JsonObject payload = new JsonObject(); payload.addProperty("elementType", "block"); payload.addProperty("name", name);
        payload.add("initialValues", new JsonObject());
        var result = session.uiEntry().execute(Command.of(UUID.randomUUID(), session.workspaceId(), revision, Operation.CREATE_MOD_ELEMENT, payload)).result();
        assertEquals("committed", result.status(), result.diagnostics().toString());
    }
}
