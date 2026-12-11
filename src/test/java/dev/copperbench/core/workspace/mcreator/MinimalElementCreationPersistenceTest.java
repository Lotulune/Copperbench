package dev.copperbench.core.workspace.mcreator;

import com.google.gson.JsonObject;
import dev.copperbench.core.application.InMemoryWorkspaceTaskGateway;
import dev.copperbench.core.contract.UiCore.Command;
import dev.copperbench.core.contract.UiCore.CommandResult;
import dev.copperbench.core.contract.UiCore.Operation;
import dev.copperbench.testing.McreatorTestRuntime;
import net.mcreator.element.types.KeyBinding;
import net.mcreator.element.types.Particle;
import net.mcreator.element.types.PotionEffect;
import net.mcreator.workspace.Workspace;
import net.mcreator.workspace.settings.WorkspaceSettings;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.awt.Color;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Element types whose definition has a null the generator cannot work with, created without any values. */
class MinimalElementCreationPersistenceTest {
	@TempDir Path root;

	@BeforeAll static void initialize() throws Exception {
		McreatorTestRuntime.ensureInitialized();
	}

	@ParameterizedTest @ValueSource(strings = {"fabric-1.21.1", "neoforge-1.21.1"})
	void elementsWithoutValuesStartFromTheDesktopDefaultsAndGenerate(String generator) throws Exception {
		var settings = new WorkspaceSettings("minimal_check");
		settings.setModName("Minimal Check");
		settings.setVersion("1.0.0");
		settings.setCurrentGenerator(generator);
		try (Workspace workspace = Workspace.createWorkspace(root.resolve("minimal_check.mcreator").toFile(), settings)) {
			assertTrue(workspace.getGenerator().generateBase());
			try (var session = MCreatorWorkspaceSession.attach(workspace,
					store -> new InMemoryWorkspaceTaskGateway(Clock.systemUTC(), UUID::randomUUID), Clock.systemUTC(),
					UUID::randomUUID)) {
				long revision = 0;
				for (String type : List.of("command", "keybind", "particle", "potioneffect")) {
					var payload = new JsonObject();
					payload.addProperty("elementType", type);
					payload.addProperty("name", "my_" + type);
					payload.add("initialValues", new JsonObject());
					CommandResult created = session.uiEntry().execute(Command.of(UUID.randomUUID(),
							session.workspaceId(), revision, Operation.CREATE_MOD_ELEMENT, payload)).result();
					assertEquals("committed", created.status(), type + " " + created.diagnostics());
					revision = created.newRevision();
					List<File> sources = workspace.getModElementByName("my_" + type).getAssociatedFiles().stream()
							.filter(file -> file.getName().endsWith(".java")).toList();
					for (File source : sources) assertTrue(Files.size(source.toPath()) > 0, source.toString());
					assertTrue(type.equals("keybind") || !sources.isEmpty(), type);
				}
				assertEquals("NONE", ((KeyBinding) element(workspace, "my_keybind")).triggerKey.getUnmappedValue());
				assertEquals(1.0, ((Particle) element(workspace, "my_particle")).scale.getFixedValue());
				assertEquals(Color.white, ((PotionEffect) element(workspace, "my_potioneffect")).color);
			}
		}
	}

	private static Object element(Workspace workspace, String name) {
		return workspace.getModElementByName(name).getGeneratableElement();
	}
}
