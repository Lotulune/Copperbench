package dev.copperbench.core.workspace.mcreator;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.copperbench.core.application.ElementFieldException;
import dev.copperbench.core.application.InMemoryWorkspaceTaskGateway;
import dev.copperbench.core.application.StructuredElementDefaults;
import dev.copperbench.core.contract.UiCore.Command;
import dev.copperbench.core.contract.UiCore.Operation;
import dev.copperbench.core.contract.UiCore.Severity;
import dev.copperbench.core.application.WorkspaceTaskGateway;
import dev.copperbench.core.workspace.ProductMetadataManager;
import dev.copperbench.core.workspace.RevisionedWorkspaceStore;
import dev.copperbench.testing.McreatorTestRuntime;
import net.mcreator.element.ModElementType;
import net.mcreator.element.parts.MItemBlock;
import net.mcreator.element.types.Recipe;
import net.mcreator.workspace.Workspace;
import net.mcreator.workspace.elements.ModElement;
import net.mcreator.workspace.settings.WorkspaceSettings;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** A vanilla name missing from a generator mapping table must not become the table's fallback (air) silently. */
class VanillaReferenceMappingTest {
	@TempDir Path root;

	@BeforeAll static void initialize() throws Exception {
		McreatorTestRuntime.ensureInitialized();
	}

	@Test void modernNamesResolveToTheLegacyKeyThatGeneratesThem() throws Exception {
		try (Workspace workspace = workspace("fabric-1.21.1", "aliases")) {
			Map<?, ?> items = workspace.getGenerator().getMappings().getMapping("blocksitems");
			// MCreator 2026.3 maps Items.COAL to the coals tag on 1.21.1 too, so it is an existing key and kept.
			assertInstanceOf(GeneratorReferenceMappings.Mapped.class,
					GeneratorReferenceMappings.resolve(items, "blocksitems", "Items.COAL"));
			assertEquals("Items.COAL#1", canonical(items, "Items.CHARCOAL"));
			assertEquals("Items.COAL#1", canonical(items, "minecraft:charcoal"));
			assertEquals("Items.DYE#18", canonical(items, "Items.BLUE_DYE"));
			// Blocks.WOOL generates the wool tag; white wool is the single block the name stands for.
			assertEquals("Blocks.WOOL#0", canonical(items, "Blocks.WHITE_WOOL"));
			for (String kept : List.of("Items.DIAMOND", "Items.COAL#0", "CUSTOM:Gem", "TAG:minecraft:logs", ""))
				assertInstanceOf(GeneratorReferenceMappings.Mapped.class,
						GeneratorReferenceMappings.resolve(items, "blocksitems", kept), kept);
			assertInstanceOf(GeneratorReferenceMappings.Unmapped.class,
					GeneratorReferenceMappings.resolve(items, "blocksitems", "Items.NOT_REAL"));
			// Tables whose fallback means "none" keep accepting product sentinels such as an advancement parent of ROOT.
			assertInstanceOf(GeneratorReferenceMappings.Mapped.class, GeneratorReferenceMappings.resolve(
					workspace.getGenerator().getMappings().getMapping("achievements"), "achievements", "ROOT"));
		}
		try (Workspace legacy = workspace("neoforge-1.20.1", "legacy")) {
			// 1.20.1 keeps an Items.COAL key (the coals tag); an existing key is never rewritten.
			assertInstanceOf(GeneratorReferenceMappings.Mapped.class, GeneratorReferenceMappings.resolve(
					legacy.getGenerator().getMappings().getMapping("blocksitems"), "blocksitems", "Items.COAL"));
		}
	}

	@Test void writesStoreTheMappedNameAndGenerateTheNamedItem() throws Exception {
		var store = new AtomicReference<RevisionedWorkspaceStore>();
		try (Workspace workspace = workspace("fabric-1.21.1", "coal_recipe");
		     var session = MCreatorWorkspaceSession.attach(workspace, registered -> {
			     store.set(registered);
			     return new InMemoryWorkspaceTaskGateway(Clock.systemUTC(), UUID::randomUUID);
		     }, Clock.systemUTC(), UUID::randomUUID)) {
			assertTrue(workspace.getGenerator().generateBase());
			var create = JsonParser.parseString("""
					{"elementType":"recipe","name":"charcoal_torch","initialValues":{"recipeType":"Crafting","recipeShapeless":true,
					"recipeSlots":["Items.CHARCOAL","Items.BLUE_DYE","","","","","","",""],"recipeReturnStack":"Items.DIAMOND"}}
					""").getAsJsonObject();
			var result = session.uiEntry().execute(Command.of(UUID.randomUUID(), session.workspaceId(), 0,
					Operation.CREATE_MOD_ELEMENT, create)).result();
			assertEquals("committed", result.status(), result.diagnostics().toString());
			assertEquals(List.of("FIELD_REFERENCE_NORMALIZED", "FIELD_REFERENCE_NORMALIZED"),
					result.diagnostics().stream().map(d -> d.code()).toList());
			assertTrue(result.diagnostics().stream().allMatch(d -> d.severity() == Severity.INFO));
			assertTrue(result.diagnostics().getFirst().path().endsWith("/recipeSlots/0"), result.diagnostics().toString());

			Recipe recipe = (Recipe) workspace.getModElementByName("charcoal_torch").getGeneratableElement();
			assertEquals("Items.COAL#1", recipe.recipeSlots[0].getUnmappedValue());
			assertEquals("Items.DYE#18", recipe.recipeSlots[1].getUnmappedValue());
			assertTrue(workspace.getGenerator().generateElement(recipe));
			String json = generatedJson(workspace.getModElementByName("charcoal_torch"));
			assertTrue(json.contains("minecraft:charcoal") && json.contains("minecraft:blue_dye"), json);
			assertFalse(json.contains("minecraft:air"), json);

			var elementId = result.data().getAsJsonObject().getAsJsonObject("element").get("id").getAsString();
			var state = store.get().read(session.workspaceId()).orElseThrow();
			var stored = state.element(UUID.fromString(elementId)).values();
			assertEquals("Items.COAL#1", stored.getAsJsonArray("recipeSlots").get(0).getAsString(),
					"Core values and the upstream definition must agree");
		}
	}

	@Test void unknownNamesAreRejectedWithTheirFieldPath() throws Exception {
		try (Workspace workspace = workspace("fabric-1.21.1", "unknown_reference");
		     var session = MCreatorWorkspaceSession.attach(workspace,
				     store -> new InMemoryWorkspaceTaskGateway(Clock.systemUTC(), UUID::randomUUID), Clock.systemUTC(),
				     UUID::randomUUID)) {
			assertTrue(workspace.getGenerator().generateBase());
			var create = JsonParser.parseString("""
					{"elementType":"recipe","name":"phantom_recipe","initialValues":{"recipeType":"Crafting","recipeShapeless":true,
					"recipeSlots":["Items.STICK","Items.NOT_REAL","","","","","","",""],"recipeReturnStack":"Items.DIAMOND"}}
					""").getAsJsonObject();
			var result = session.uiEntry().execute(Command.of(UUID.randomUUID(), session.workspaceId(), 0,
					Operation.CREATE_MOD_ELEMENT, create)).result();
			assertEquals("rejected", result.status());
			var diagnostic = result.diagnostics().getFirst();
			assertEquals("FIELD_REFERENCE_INVALID", diagnostic.code());
			assertEquals("/initialValues/recipeSlots/1", diagnostic.path());
			assertTrue(diagnostic.message().toString().contains("Items.NOT_REAL"), diagnostic.message().toString());
			assertNull(workspace.getModElementByName("phantom_recipe"));
		}
	}

	@Test void storedFallbackReferencesAreReportedButDoNotBlockUnrelatedEdits() throws Exception {
		try (Workspace workspace = workspace("fabric-1.21.1", "imported")) {
			var element = new ModElement(workspace, "imported_recipe", ModElementType.RECIPE);
			workspace.addModElement(element);
			Recipe recipe = StructuredElementDefaults.recipe(element, workspace, "imported_recipe");
			recipe.recipeSlots[4] = new MItemBlock(workspace, "Items.NOT_REAL");
			recipe.recipeReturnStack = new MItemBlock(workspace, "Items.DIAMOND");
			workspace.getModElementManager().storeModElement(recipe);

			var problems = ElementReferenceCanonicalizer.problems(workspace, recipe);
			assertEquals(1, problems.size(), problems.toString());
			assertEquals("/recipeSlots/4", problems.getFirst().path());

			JsonObject previous = values("Items.NOT_REAL", "Items.DIAMOND");
			JsonObject next = values("Items.NOT_REAL", "Items.EMERALD");
			assertTrue(ElementReferenceCanonicalizer.canonicalize(workspace, "recipe", next, previous).isEmpty());
			var changed = assertThrows(ElementFieldException.class, () -> ElementReferenceCanonicalizer.canonicalize(
					workspace, "recipe", values("Items.ALSO_NOT_REAL", "Items.DIAMOND"), previous));
			assertEquals("/recipeSlots/4", changed.path());
			assertNotNull(ElementReferenceCanonicalizer.itemProblem(workspace, "Items.CHARCOAL"),
					"Procedure item blocks cannot be rewritten, so an alias is reported with its mapped name");
			assertTrue(ElementReferenceCanonicalizer.itemProblem(workspace, "Items.CHARCOAL").contains("Items.COAL#1"));
			assertNull(ElementReferenceCanonicalizer.itemProblem(workspace, "Items.COAL#1"));
		}
	}

	@Test void generationPreparationRefusesStoredFallbackReferences() throws Exception {
		try (Workspace workspace = workspace("fabric-1.21.1", "prepared")) {
			var element = new ModElement(workspace, "air_recipe", ModElementType.RECIPE);
			workspace.addModElement(element);
			Recipe recipe = StructuredElementDefaults.recipe(element, workspace, "air_recipe");
			recipe.recipeSlots[0] = new MItemBlock(workspace, "Items.CHARCOAL");
			recipe.recipeReturnStack = new MItemBlock(workspace, "Items.DIAMOND");
			workspace.getModElementManager().storeModElement(recipe);
			workspace.getFileManager().saveWorkspaceDirectlyAndWait();
			var state = new MCreatorWorkspaceStateMapper().map(workspace,
					new ProductMetadataManager.Metadata(1, UUID.randomUUID(), 0));
			var store = new RevisionedWorkspaceStore();
			store.register(state);
			var failure = assertThrows(WorkspaceTaskGateway.GenerationPreparationException.class,
					() -> new MCreatorGenerationPreparation(workspace, store).prepare(state,
							workspace.getWorkspaceFolder().toPath(), Operation.GENERATE_WORKSPACE, ignored -> { }));
			assertEquals("FIELD_REFERENCE_INVALID", failure.code());
			assertTrue(failure.getMessage().contains("air_recipe /recipeSlots/0")
					&& failure.getMessage().contains("Items.COAL#1"), failure.getMessage());
		}
	}

	private static String canonical(Map<?, ?> mapping, String value) {
		var resolution = GeneratorReferenceMappings.resolve(mapping, "blocksitems", value);
		return assertInstanceOf(GeneratorReferenceMappings.Alias.class, resolution, value + " -> " + resolution).canonical();
	}

	private static JsonObject values(String slot, String result) {
		JsonObject values = new JsonObject();
		JsonArray slots = new JsonArray();
		for (int index = 0; index < 9; index++) slots.add(index == 4 ? slot : "");
		values.add("recipeSlots", slots);
		values.addProperty("recipeReturnStack", result);
		return values;
	}

	private static String generatedJson(ModElement element) throws Exception {
		var file = element.getAssociatedFiles().stream().filter(candidate -> candidate.getName().endsWith(".json"))
				.findFirst().orElseThrow(() -> new AssertionError("No recipe JSON for " + element.getName()));
		return Files.readString(file.toPath());
	}

	private Workspace workspace(String generator, String name) throws Exception {
		var settings = new WorkspaceSettings(name);
		settings.setModName("Reference Check"); settings.setVersion("1.0.0"); settings.setCurrentGenerator(generator);
		Files.createDirectories(root.resolve(name));
		return Workspace.createWorkspace(root.resolve(name).resolve(name + ".mcreator").toFile(), settings);
	}
}
