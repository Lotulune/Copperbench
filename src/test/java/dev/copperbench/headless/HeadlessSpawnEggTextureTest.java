package dev.copperbench.headless;

import com.google.gson.JsonObject;
import dev.copperbench.core.application.ElementFieldContract;
import dev.copperbench.core.application.InMemoryWorkspaceTaskGateway;
import dev.copperbench.core.contract.UiCore.Command;
import dev.copperbench.core.contract.UiCore.Operation;
import dev.copperbench.core.workspace.mcreator.MCreatorWorkspaceSession;
import dev.copperbench.testing.McreatorTestRuntime;
import net.mcreator.io.ResourcePointer;
import net.mcreator.ui.init.ImageMakerTexturesCache;
import net.mcreator.ui.workspace.resources.TextureType;
import net.mcreator.workspace.Workspace;
import net.mcreator.workspace.settings.WorkspaceSettings;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * On Minecraft 1.21.5+ generators a living entity with a spawn egg and no egg texture gets a generated egg texture,
 * drawn from the image maker templates. Only the desktop loaded those, so creating such an entity through the SDK,
 * MCP or headless commands failed with WORKSPACE_PERSISTENCE_FAILED (a NullPointerException in ImageUtils).
 */
class HeadlessSpawnEggTextureTest {

	@TempDir Path root;

	@BeforeAll static void initialize() throws Exception {
		McreatorTestRuntime.ensureInitialized();
	}

	@Test void headlessBootstrapLoadsTheSpawnEggTemplatesAndEntityCreationCommits() throws Exception {
		ImageMakerTexturesCache.CACHE.clear();
		HeadlessRuntimeBootstrap.ensureInitialized();
		assertTrue(ImageMakerTexturesCache.CACHE.containsKey(
				new ResourcePointer("templates/textures/texturemaker/egg_base.png")));
		assertTrue(ImageMakerTexturesCache.CACHE.containsKey(
				new ResourcePointer("templates/textures/texturemaker/egg_accent.png")));

		String generator = "neoforge-26.3";
		WorkspaceSettings settings = new WorkspaceSettings("egg_check");
		settings.setModName("Egg Check");
		settings.setVersion("1.0.0");
		settings.setCurrentGenerator(generator);
		try (Workspace workspace = Workspace.createWorkspace(root.resolve("egg_check.mcreator").toFile(), settings);
				var session = MCreatorWorkspaceSession.attach(workspace,
						store -> new InMemoryWorkspaceTaskGateway(Clock.systemUTC(), UUID::randomUUID),
						Clock.systemUTC(), UUID::randomUUID)) {
			assertTrue(workspace.getGenerator().generateBase());
			File texture = workspace.getFolderManager().getTextureFile("egg_entity", TextureType.ENTITY);
			Files.createDirectories(texture.getParentFile().toPath());
			ImageIO.write(new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB), "png", texture);
			JsonObject payload = ElementFieldContract.discover("livingentity", generator)
					.getAsJsonObject("minimalExample").deepCopy();
			JsonObject values = payload.getAsJsonObject("initialValues");
			values.addProperty("mobModelTexture", "egg_entity.png");
			values.addProperty("hasSpawnEgg", true);
			var result = session.uiEntry().execute(Command.of(UUID.randomUUID(), session.workspaceId(), 0,
					Operation.CREATE_MOD_ELEMENT, payload)).result();
			assertEquals("committed", result.status(), result.diagnostics().toString());
			assertTrue(workspace.getFolderManager()
					.getTextureFile("discovery_livingentity_spawn_egg_generated", TextureType.ITEM).isFile());
		}
	}
}
