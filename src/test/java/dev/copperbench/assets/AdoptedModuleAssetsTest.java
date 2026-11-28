package dev.copperbench.assets;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.copperbench.assets.AssetImportService.AssetImportException;
import dev.copperbench.assets.AssetMoveService.AssetMoveException;
import dev.copperbench.core.contract.UiCore.Actor;
import dev.copperbench.history.JGitLocalHistoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An adopted Gradle project whose mod is the included module {@code :mod} keeps its resources in that module (ADR-0021). */
class AdoptedModuleAssetsTest {
	private static final String RESOURCES = "mod/src/main/resources/";
	private static final String MODEL = RESOURCES + "assets/emberkit/models/item/ember.json";
	private static final String TEXTURE = RESOURCES + "assets/emberkit/textures/item/ember.png";
	private static final String STRUCTURE = RESOURCES + "data/emberkit/structure/hut.nbt";

	@TempDir Path temp;
	private Path root;

	@BeforeEach void project() throws Exception {
		root = Files.createDirectory(temp.resolve("ember-kit"));
		write("settings.gradle", "rootProject.name = 'emberkit'\ninclude ':lib', ':mod'\n");
		write("build.gradle", "plugins {\n    id 'fabric-loom' version '1.11.8' apply false\n}\n");
		write("gradle.properties", "minecraft_version=1.21.1\n");
		write("lib/build.gradle", "plugins {\n    id 'java-library'\n}\n");
		write("mod/build.gradle", "plugins {\n    id 'fabric-loom'\n}\n");
		write(RESOURCES + "fabric.mod.json", "{\"schemaVersion\":1,\"id\":\"emberkit\",\"name\":\"Ember Kit\"}\n");
		write(MODEL, "{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"emberkit:item/ember\"}}\n");
		png(TEXTURE);
		write(STRUCTURE, "structure");
		write(RESOURCES + "data/emberkit/recipe/ember.json", "{}");
		write("mod/build/resources/main/assets/emberkit/textures/item/ember.png", "copied by the build");
		write("lib/src/main/resources/assets/emberkit/textures/item/helper.png", "not the mod");
		write(".copperbench/workspace.json", "{\"schemaVersion\":\"1.0\",\"kind\":\"gradle_project\"}\n");
	}

	private void write(String relative, String text) throws Exception {
		Path target = root.resolve(relative);
		Files.createDirectories(target.getParent());
		Files.writeString(target, text, StandardCharsets.UTF_8);
	}

	private Path png(String relative) throws Exception {
		Path target = root.resolve(relative);
		Files.createDirectories(target.getParent());
		ImageIO.write(new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), "png", target.toFile());
		return target;
	}

	private List<String> paths(AssetWorkspaceService assets) {
		return assets.list().stream().map(AssetDescriptor::relativePath).toList();
	}

	@Test void theModModulesResourcesAreIndexedAndResolved() {
		AssetWorkspaceService assets = new AssetWorkspaceService(root);
		assertEquals("mod", assets.modModuleDirectory());
		assertEquals(RESOURCES, assets.modResourceRoot());
		assertEquals(List.of(MODEL, TEXTURE, STRUCTURE), paths(assets),
				"build output, other modules and data JSON are not assets");

		AssetReferenceGraph graph = assets.referenceGraph();
		assertEquals(List.of(MODEL), graph.incoming(TEXTURE).stream().map(AssetReference::sourcePath).toList());
		assertTrue(graph.diagnostics().stream().noneMatch(diagnostic -> diagnostic.code().equals("MISSING_ASSET_REFERENCE")),
				graph.diagnostics().toString());
		String textureId = assets.findByRelativePath(TEXTURE).orElseThrow().id();
		assertTrue(graph.healthReport(java.util.Map.of(), java.util.Set.of(), true).findById(textureId).orElseThrow().cleanupAssessed(),
				"the module's textures are assessed like the root's when usage is complete");
	}

	@Test void withoutTheAdoptionRecordOnlyTheRootFoldersAreAssetRoots() throws Exception {
		Files.delete(root.resolve(".copperbench/workspace.json"));
		AssetWorkspaceService plain = new AssetWorkspaceService(root);
		assertEquals("", plain.modModuleDirectory());
		assertEquals("src/main/resources/", plain.modResourceRoot());
		assertTrue(plain.list().isEmpty());

		write(".copperbench/workspace.json", "{\"schemaVersion\":\"1.0\",\"kind\":\"resource_pack\"}\n");
		assertTrue(new AssetWorkspaceService(root).list().isEmpty(), "metadata of another kind is not an adopted project");
	}

	@Test void importsIntoTheModModuleAndRefusesFoldersOutsideTheAssetRoots() throws Exception {
		Path source = Files.write(temp.resolve("x.png"), Files.readAllBytes(root.resolve(TEXTURE)));
		String target = RESOURCES + "assets/emberkit/textures/item/x.png";
		try (var history = JGitLocalHistoryService.open(root, Clock.systemUTC())) {
			AssetWorkspaceService assets = new AssetWorkspaceService(root);
			AssetImportService importer = new AssetImportService(assets, history);
			AssetImportPlan plan = importer.preview(source, target);
			assertEquals(AssetImportPlan.Conflict.CREATE, plan.conflict());
			assertEquals(List.of(TEXTURE), plan.duplicatePaths());
			var applied = importer.apply(plan, Actor.MCP, "module-import");
			assertEquals(target, applied.asset().relativePath());
			assertTrue(paths(new AssetWorkspaceService(root)).contains(target));

			for (String outside : List.of("mod/src/main/java/x.png", "mod/assets/emberkit/textures/item/x.png",
					"mod/src/main/assets/emberkit/textures/item/x.png", "lib/src/main/resources/assets/emberkit/textures/item/x.png",
					"mod/build/resources/main/assets/emberkit/textures/item/x.png", "../x.png"))
				assertEquals("ASSET_IMPORT_TARGET_INVALID", assertThrows(AssetImportException.class,
						() -> importer.preview(source, outside), outside).code(), outside);
			Path recipe = Files.writeString(temp.resolve("recipe.json"), "{}");
			assertEquals("ASSET_IMPORT_TARGET_INVALID", assertThrows(AssetImportException.class,
					() -> importer.preview(recipe, RESOURCES + "data/emberkit/recipe/other.json")).code(),
					"data JSON is source, not an asset");
		}
	}

	@Test void movesRewriteReferencesInsideTheModuleAndDeletesUseTheSameIndex() throws Exception {
		try (var history = JGitLocalHistoryService.open(root, Clock.systemUTC())) {
			AssetWorkspaceService assets = new AssetWorkspaceService(root);
			AssetMoveService mover = new AssetMoveService(assets, history);
			String textureId = assets.findByRelativePath(TEXTURE).orElseThrow().id();
			String renamed = RESOURCES + "assets/emberkit/textures/item/cinder.png";

			AssetMovePlan toRoot = mover.preview(textureId, "src/main/resources/assets/emberkit/textures/item/cinder.png");
			assertTrue(toRoot.issueCodes().contains("ASSET_MOVE_RESOURCE_ROOT_MISMATCH"), toRoot.issueCodes().toString());
			assertEquals("ASSET_MOVE_TARGET_INVALID", assertThrows(AssetMoveException.class,
					() -> mover.preview(textureId, "lib/src/main/resources/assets/emberkit/textures/item/cinder.png")).code());

			AssetMovePlan plan = mover.preview(textureId, renamed);
			assertTrue(plan.canApply(), plan.issueCodes().toString());
			assertEquals(List.of("emberkit:item/cinder"), plan.rewrites().stream().map(AssetMovePlan.ReferenceRewrite::newRawValue).toList());
			mover.apply(plan, Actor.MCP, "module-move");
			assertTrue(Files.readString(root.resolve(MODEL)).contains("emberkit:item/cinder"));
			assertEquals(1, assets.referenceGraph().incoming(renamed).size());

			AssetDeleteService deleter = new AssetDeleteService(assets, history, path -> false);
			String structureId = assets.findByRelativePath(STRUCTURE).orElseThrow().id();
			AssetReferenceGraph graph = assets.referenceGraph();
			AssetDeletePlan delete = deleter.preview(List.of(structureId), graph, graph.healthReport());
			var deleted = deleter.apply(delete, delete, true, Actor.MCP, "module-delete");
			assertEquals(List.of(STRUCTURE), deleted.deletedPaths());
			assertFalse(Files.exists(root.resolve(STRUCTURE)));
		}
	}

	@Test void previewsResolveTexturesFromTheModModule() throws Exception {
		AssetWorkspaceService assets = new AssetWorkspaceService(root);
		ModelPreviewService previews = new ModelPreviewService(root, assets.list());
		AssetDescriptor model = assets.findByRelativePath(MODEL).orElseThrow();
		JsonObject scene = previews.asset(model, JsonParser.parseString(Files.readString(root.resolve(MODEL))).getAsJsonObject());
		assertEquals("item", scene.get("kind").getAsString(), scene.toString());
		assertTrue(scene.getAsJsonArray("missingTextures").isEmpty(), scene.toString());
		assertEquals(TEXTURE, scene.getAsJsonObject("textures").getAsJsonObject("emberkit:item/ember").get("relativePath").getAsString());

		// A file outside the module, such as a model kept under models/, finds the mod's textures after its own folder.
		write("models/stand.json", "{\"textures\":{\"all\":\"emberkit:item/ember\"},\"elements\":[{\"from\":[0,0,0],\"to\":[16,16,16],"
				+ "\"faces\":{\"up\":{\"texture\":\"#all\"}}}]}");
		AssetWorkspaceService refreshed = new AssetWorkspaceService(root);
		AssetDescriptor stand = refreshed.findByRelativePath("models/stand.json").orElseThrow();
		JsonObject standScene = new ModelPreviewService(root, refreshed.list())
				.asset(stand, JsonParser.parseString(Files.readString(root.resolve("models/stand.json"))).getAsJsonObject());
		assertTrue(standScene.getAsJsonArray("missingTextures").isEmpty(), standScene.toString());
	}

	@Test void blockbenchSuggestsAndImportsIntoTheModModule() throws Exception {
		UUID workspaceId = UUID.randomUUID(), taskId = UUID.randomUUID();
		String source = RESOURCES + "assets/emberkit/models/custom/lamp.bbmodel";
		try (var history = JGitLocalHistoryService.open(root, Clock.systemUTC())) {
			var tasks = new BlockbenchModelingService(root, workspaceId, history, Clock.systemUTC());
			JsonObject task = tasks.begin(taskId, null, source, 0, Actor.MCP);
			Path model = Path.of(task.get("editPath").getAsString());
			Files.writeString(model, "{\"meta\":{\"model_format\":\"java_block\"},\"elements\":[{\"from\":[0,0,0],\"to\":[16,16,16]}],\"textures\":[]}");
			tasks.finish(taskId, tasks.get(taskId).get("editSha256").getAsString(), Actor.MCP);
			Files.writeString(model.getParent().resolve("game.json"), "{\"textures\":{\"all\":\"emberkit:block/lamp\"},"
					+ "\"elements\":[{\"from\":[0,0,0],\"to\":[16,16,16],\"faces\":{\"up\":{\"texture\":\"#all\"}}}]}");
			ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB), "png", model.getParent().resolve("lamp.png").toFile());

			var imports = new BlockbenchImportService(root, workspaceId, history, Clock.systemUTC());
			var outputs = imports.suggestOutputs(taskId, "emberkit", "lamp");
			assertEquals(List.of(RESOURCES + "assets/emberkit/models/custom/lamp.json", RESOURCES + "assets/emberkit/textures/block/lamp.png"),
					outputs.asList().stream().map(output -> output.getAsJsonObject().get("targetRelativePath").getAsString()).toList());
			var plan = imports.preview(taskId, outputs);
			assertTrue(plan.batch().issueCodes().isEmpty(), plan.batch().issueCodes().toString());
			assertEquals("imported", imports.apply(plan, Actor.MCP, 1).get("state").getAsString());
			assertTrue(Files.isRegularFile(root.resolve(source)));
			assertTrue(Files.isRegularFile(root.resolve(RESOURCES + "assets/emberkit/models/custom/lamp.json")));
			assertEquals(List.of("emberkit:custom/lamp"), imports.modelResources(taskId));
		}
	}
}
