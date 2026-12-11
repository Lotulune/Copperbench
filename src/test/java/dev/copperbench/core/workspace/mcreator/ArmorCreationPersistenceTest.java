package dev.copperbench.core.workspace.mcreator;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.copperbench.core.application.ElementFieldContract;
import dev.copperbench.core.application.InMemoryWorkspaceTaskGateway;
import dev.copperbench.core.contract.UiCore.Command;
import dev.copperbench.core.contract.UiCore.CommandResult;
import dev.copperbench.core.contract.UiCore.Operation;
import dev.copperbench.testing.McreatorTestRuntime;
import net.mcreator.element.types.Armor;
import net.mcreator.workspace.Workspace;
import net.mcreator.workspace.settings.WorkspaceSettings;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Armor created through the structured contract used to keep the raw definition: no textures, no durability, no
 * protection. Its sources did not compile (2026-12-09 trial).
 */
class ArmorCreationPersistenceTest {
	@TempDir Path root;

	@BeforeAll static void initialize() throws Exception {
		McreatorTestRuntime.ensureInitialized();
	}

	@ParameterizedTest @ValueSource(strings = {"fabric-1.21.1", "neoforge-1.21.1"})
	void minimalArmorStartsWithTheDesktopDefaultsAndGeneratesAllFourPieces(String generator) throws Exception {
		try (Workspace workspace = workspace(generator); var session = session(workspace)) {
			armorTexture(workspace, "imported_armor", 1, 2);
			JsonObject contract = ElementFieldContract.discover("armor", generator);
			assertTrue(contract.get("complete").getAsBoolean(), contract.toString());
			CommandResult created = session.uiEntry().execute(Command.of(UUID.randomUUID(), session.workspaceId(), 0,
					Operation.CREATE_MOD_ELEMENT, contract.getAsJsonObject("minimalExample"))).result();
			assertEquals("committed", created.status(), created.diagnostics().toString());

			Armor armor = (Armor) workspace.getModElementByName("discovery_armor").getGeneratableElement();
			assertEquals(List.of(15, 2, 6, 5, 2, 9), List.of(armor.maxDamage, armor.damageValueHelmet,
					armor.damageValueBody, armor.damageValueLeggings, armor.damageValueBoots, armor.enchantability));
			assertEquals("COMBAT", armor.creativeTabs.getFirst().getUnmappedValue());
			assertEquals("minecraft:iron_helmet", armor.textureHelmet.getRawTextureName());
			assertEquals("Discovery Armor Chestplate", armor.bodyName);
			// The desktop editor reads these when it opens the element.
			for (var information : List.of(armor.helmetSpecialInformation, armor.bodySpecialInformation,
					armor.leggingsSpecialInformation, armor.bootsSpecialInformation)) assertNotNull(information);
			assertNotNull(armor.generateModElementPicture());

			String sources = sources(workspace, "discovery_armor");
			for (String piece : List.of("Helmet", "Chestplate", "Leggings", "Boots"))
				assertTrue(sources.contains("class " + piece + " "), sources);
			Path models = workspace.getGenerator().getResourceRoot().toPath()
					.resolve("assets/armor_check/models/item");
			assertTrue(Files.readString(models.resolve("discovery_armor_helmet.json")).contains("minecraft:item/iron_helmet"));
			assertTrue(ElementReferenceCanonicalizer.problems(workspace, armor).isEmpty());
		}
	}

	@Test void missingArmorTexturesAreRejectedWithTheirFieldAndSaveNothing() throws Exception {
		try (Workspace workspace = workspace("fabric-1.21.1"); var session = session(workspace)) {
			assertRejected(create(session, "{}"), "FIELD_REQUIRED", "/initialValues/armorTextureFile", "armor texture");
			assertRejected(create(session, "{\"armorTextureFile\":\"ruby\",\"textureBoots\":\"\"}"), "FIELD_REQUIRED",
					"/initialValues/textureBoots", "item texture");
			// Both layer files are drawn when the armor is worn, so one of them is not enough.
			armorTexture(workspace, "ruby", 1);
			for (String name : List.of("ruby", "missing", "ruby.png", "../ruby"))
				assertRejected(create(session, "{\"armorTextureFile\":\"" + name + "\"}"), "FIELD_REFERENCE_INVALID",
						"/armorTextureFile", "_layer_2.png");
			armorTexture(workspace, "ruby", 2);
			assertRejected(create(session, "{\"armorTextureFile\":\"ruby\",\"textureHelmet\":\"ruby_helmet\"}"),
					"FIELD_REFERENCE_INVALID", "/textureHelmet", "Import the item texture");
			assertTrue(workspace.getModElements().isEmpty());

			CommandResult created = create(session, "{\"armorTextureFile\":\"ruby\",\"enableHelmet\":false,\"textureHelmet\":\"\"}");
			assertEquals("committed", created.status(), created.diagnostics().toString());
			assertFalse(sources(workspace, "ruby_armor").contains("class Helmet "));

			var update = new JsonObject();
			update.addProperty("elementId", created.data().getAsJsonObject().getAsJsonObject("element").get("id").getAsString());
			update.add("changes", JsonParser.parseString("[{\"path\":\"/enableHelmet\",\"value\":true}]"));
			CommandResult enabled = session.uiEntry().execute(Command.of(UUID.randomUUID(), session.workspaceId(),
					created.newRevision(), Operation.UPDATE_MOD_ELEMENT, update)).result();
			assertEquals("rejected", enabled.status());
			assertEquals("FIELD_REQUIRED", enabled.diagnostics().getFirst().code());
			assertTrue(enabled.diagnostics().getFirst().path().endsWith("/textureHelmet"), enabled.diagnostics().toString());
		}
	}

	@Test void discoveryReportsTheWornTextureAsRequiredAndWhereToImportIt() {
		JsonObject contract = ElementFieldContract.discover("armor", "fabric-1.21.1");
		JsonObject worn = field(contract, "/armorTextureFile");
		assertTrue(worn.get("requiredOnCreate").getAsBoolean());
		String guidance = worn.get("guidance").getAsString();
		assertTrue(guidance.contains("<name>_layer_1.png") && guidance.contains("<name>_layer_2.png")
				&& guidance.contains("src/main/resources/assets/<modid>/textures/"), guidance);
		JsonObject helmet = field(contract, "/textureHelmet");
		assertFalse(helmet.get("requiredOnCreate").getAsBoolean());
		assertEquals("minecraft:iron_helmet", helmet.get("default").getAsString());
		assertTrue(helmet.getAsJsonObject("requiredWhen").toString().contains("enableHelmet"), helmet.toString());
		assertEquals("displayName", field(contract, "/bootsName").get("defaultFrom").getAsString());
		assertFalse(field(contract, "/bootsName").has("default"));
		assertEquals(15, field(contract, "/maxDamage").get("default").getAsInt());
		assertEquals("imported_armor", contract.getAsJsonObject("minimalExample").getAsJsonObject("initialValues")
				.get("armorTextureFile").getAsString());
	}

	private static JsonObject field(JsonObject contract, String path) {
		for (var field : contract.getAsJsonArray("fields"))
			if (field.getAsJsonObject().get("path").getAsString().equals(path)) return field.getAsJsonObject();
		return fail("No field " + path);
	}

	private static void assertRejected(CommandResult result, String code, String path, String text) {
		assertEquals("rejected", result.status(), result.diagnostics().toString());
		var diagnostic = result.diagnostics().getFirst();
		assertEquals(code, diagnostic.code(), result.diagnostics().toString());
		assertTrue(diagnostic.path().endsWith(path), result.diagnostics().toString());
		assertTrue(diagnostic.message().toString().contains(text), diagnostic.message().toString());
		assertEquals(0, result.newRevision());
	}

	private static CommandResult create(MCreatorWorkspaceSession session, String values) {
		var payload = new JsonObject();
		payload.addProperty("elementType", "armor");
		payload.addProperty("name", "ruby_armor");
		payload.add("initialValues", JsonParser.parseString(values));
		return session.uiEntry().execute(Command.of(UUID.randomUUID(), session.workspaceId(), 0,
				Operation.CREATE_MOD_ELEMENT, payload)).result();
	}

	private static void armorTexture(Workspace workspace, String name, int... layers) throws Exception {
		for (int layer : layers) {
			File file = workspace.getFolderManager().getArmorTextureFilesForName(name)[layer - 1];
			Files.createDirectories(file.toPath().getParent());
			ImageIO.write(new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB), "png", file);
		}
	}

	private static String sources(Workspace workspace, String name) throws Exception {
		var source = new StringBuilder();
		for (File file : workspace.getModElementByName(name).getAssociatedFiles())
			if (file.getName().endsWith(".java")) source.append(Files.readString(file.toPath()));
		return source.toString();
	}

	private MCreatorWorkspaceSession session(Workspace workspace) throws Exception {
		return MCreatorWorkspaceSession.attach(workspace,
				store -> new InMemoryWorkspaceTaskGateway(Clock.systemUTC(), UUID::randomUUID), Clock.systemUTC(),
				UUID::randomUUID);
	}

	private Workspace workspace(String generator) throws Exception {
		var settings = new WorkspaceSettings("armor_check");
		settings.setModName("Armor Check");
		settings.setVersion("1.0.0");
		settings.setCurrentGenerator(generator);
		Workspace workspace = Workspace.createWorkspace(root.resolve("armor_check.mcreator").toFile(), settings);
		assertTrue(workspace.getGenerator().generateBase());
		return workspace;
	}
}
