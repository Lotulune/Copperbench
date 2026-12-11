package dev.copperbench.core.workspace.mcreator;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.copperbench.core.application.ElementFieldContract;
import dev.copperbench.core.application.InMemoryWorkspaceTaskGateway;
import dev.copperbench.core.application.StructuredElementDefaults;
import dev.copperbench.core.contract.UiCore.*;
import dev.copperbench.testing.McreatorTestRuntime;
import net.mcreator.element.types.Item;
import net.mcreator.workspace.Workspace;
import net.mcreator.workspace.settings.WorkspaceSettings;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Food created or enabled through the structured element contract (SDK, headless CLI, MCP) must get the same use
 * duration as the desktop Item editor, which sets 32 ticks when "is food" is ticked. A stored 0 generates a food
 * item that is eaten instantly ({@code consumeSeconds(0F)} on 26.x, {@code getUseDuration} returning 0 on
 * NeoForge 1.21.1).
 */
class StructuredFoodUseDurationTest {
    @TempDir Path root;
    @BeforeAll static void initialize() throws Exception { McreatorTestRuntime.ensureInitialized(); }

    @ParameterizedTest
    @ValueSource(strings = {"neoforge-1.21.1", "fabric-1.21.1", "neoforge-26.1.2", "fabric-26.1.2", "neoforge-26.3", "fabric-26.3"})
    void foodCreatedWithoutUseDurationGetsTheEditorDefault(String generator) throws Exception {
        try (Workspace workspace = workspace(generator); MCreatorWorkspaceSession session = attach(workspace)) {
            var created = create(session, 0, "ration", "{\"isFood\":true,\"nutritionalValue\":6,\"saturation\":0.6}");
            assertEquals("committed", created.result().status(), created.result().diagnostics().toString());
            Item item = item(workspace, "ration");
            assertTrue(item.isFood);
            assertEquals(32, item.useDuration, "stored definition " + storedDefinition("ration"));
            assertEquals(32, storedDefinition("ration").get("useDuration").getAsInt());
            String source = generatedSource(workspace, item, "ration");
            assertFalse(source.contains("consumeSeconds(0"), source);
            assertFalse(source.matches("(?s).*getUseDuration\\([^)]*\\)\\s*\\{\\s*return 0;.*"), source);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"neoforge-1.21.1", "fabric-26.1.2", "neoforge-26.3", "fabric-26.3"})
    void explicitUseDurationWinsOverTheFoodDefault(String generator) throws Exception {
        try (Workspace workspace = workspace(generator); MCreatorWorkspaceSession session = attach(workspace)) {
            var quick = create(session, 0, "quick_snack", "{\"isFood\":true,\"useDuration\":16}");
            assertEquals("committed", quick.result().status(), quick.result().diagnostics().toString());
            var nested = create(session, 1, "nested_snack", "{\"fields\":{\"isFood\":true,\"useDuration\":48}}");
            assertEquals("committed", nested.result().status(), nested.result().diagnostics().toString());
            var instant = create(session, 2, "instant_snack", "{\"isFood\":true,\"useDuration\":0}");
            assertEquals("committed", instant.result().status(), instant.result().diagnostics().toString());
            assertEquals(16, item(workspace, "quick_snack").useDuration);
            assertEquals(48, item(workspace, "nested_snack").useDuration);
            assertEquals(0, item(workspace, "instant_snack").useDuration);
            assertEquals(16, storedDefinition("quick_snack").get("useDuration").getAsInt());
            String source = generatedSource(workspace, item(workspace, "quick_snack"), "quick_snack");
            assertTrue(generator.startsWith("neoforge-1.21.1") ? source.contains("return 16;") : source.contains("consumeSeconds(0.8F)"), source);
        }
    }

    @Test void ruleAppliesOnlyWhenFoodIsSwitchedOnWithoutAnExplicitValue() {
        Item item = StructuredElementDefaults.item(null, null, "Ration");
        item.isFood = true;
        StructuredElementDefaults.applyFoodDefaults(item, false, JsonParser.parseString("{\"isFood\":true}").getAsJsonObject());
        assertEquals(StructuredElementDefaults.FOOD_USE_DURATION, item.useDuration);

        item.useDuration = 0;
        StructuredElementDefaults.applyFoodDefaults(item, false, JsonParser.parseString("{\"isFood\":true,\"useDuration\":0}").getAsJsonObject());
        assertEquals(0, item.useDuration, "an explicit 0 is the caller's choice");

        StructuredElementDefaults.applyFoodDefaults(item, true, JsonParser.parseString("{\"isFood\":true}").getAsJsonObject());
        assertEquals(0, item.useDuration, "an item that was already food keeps its stored duration");

        Item plain = StructuredElementDefaults.item(null, null, "Gem");
        StructuredElementDefaults.applyFoodDefaults(plain, false, new JsonObject());
        assertEquals(0, plain.useDuration);
    }

    @ParameterizedTest
    @ValueSource(strings = {"neoforge-1.21.1", "fabric-1.21.1", "neoforge-26.3", "fabric-26.3"})
    void fieldContractPublishesTheFoodDefault(String generator) {
        JsonObject contract = ElementFieldContract.discover("item", generator);
        JsonObject useDuration = contract.getAsJsonArray("fields").asList().stream().map(JsonElement::getAsJsonObject)
                .filter(f -> f.get("path").getAsString().equals("/useDuration")).findFirst().orElseThrow();
        assertEquals(0, useDuration.get("default").getAsInt());
        JsonObject food = useDuration.getAsJsonArray("defaultWhen").get(0).getAsJsonObject();
        assertEquals("/isFood", food.get("path").getAsString());
        assertTrue(food.get("equals").getAsBoolean());
        assertEquals(32, food.get("value").getAsInt());
        assertEquals("food_enabled_without_explicit_value", food.get("appliesWhen").getAsString());
        assertEquals(1, contract.getAsJsonArray("fields").asList().stream().map(JsonElement::getAsJsonObject)
                .filter(f -> f.has("defaultWhen")).count(), "only useDuration carries a conditional default");
    }

    @Test void nonFoodItemsKeepZeroUseDuration() throws Exception {
        try (Workspace workspace = workspace("neoforge-1.21.1"); MCreatorWorkspaceSession session = attach(workspace)) {
            var created = create(session, 0, "plain_gem", "{\"stackSize\":16}");
            assertEquals("committed", created.result().status(), created.result().diagnostics().toString());
            assertFalse(item(workspace, "plain_gem").isFood);
            assertEquals(0, item(workspace, "plain_gem").useDuration);
        }
    }

    @Test void enablingFoodOnUpdateAppliesTheDefaultOnlyWithoutAnExplicitValue() throws Exception {
        try (Workspace workspace = workspace("neoforge-1.21.1"); MCreatorWorkspaceSession session = attach(workspace)) {
            String plain = elementId(create(session, 0, "late_food", "{}"));
            String explicit = elementId(create(session, 1, "late_quick_food", "{}"));
            assertEquals(0, item(workspace, "late_food").useDuration);

            assertEquals("committed", update(session, 2, plain, "[{\"path\":\"/isFood\",\"value\":true}]").result().status());
            assertEquals(32, item(workspace, "late_food").useDuration);
            assertEquals(32, storedDefinition("late_food").get("useDuration").getAsInt());

            assertEquals("committed", update(session, 3, explicit,
                    "[{\"path\":\"/isFood\",\"value\":true},{\"path\":\"/useDuration\",\"value\":10}]").result().status());
            assertEquals(10, item(workspace, "late_quick_food").useDuration);

            // Later unrelated edits keep a food item's duration, including a caller's explicit choice.
            assertEquals("committed", update(session, 4, explicit, "[{\"path\":\"/rarity\",\"value\":\"RARE\"}]").result().status());
            assertEquals(10, item(workspace, "late_quick_food").useDuration);
            assertEquals("committed", update(session, 5, plain, "[{\"path\":\"/useDuration\",\"value\":20}]").result().status());
            assertEquals("committed", update(session, 6, plain, "[{\"path\":\"/rarity\",\"value\":\"RARE\"}]").result().status());
            assertEquals(20, item(workspace, "late_food").useDuration);
        }
    }

    private Workspace workspace(String generator) throws Exception {
        WorkspaceSettings settings = new WorkspaceSettings("food_defaults");
        settings.setModName("Food Defaults"); settings.setVersion("1.0.0"); settings.setCurrentGenerator(generator);
        Workspace workspace = Workspace.createWorkspace(root.resolve("food_defaults.mcreator").toFile(), settings);
        assertTrue(workspace.getGenerator().generateBase());
        return workspace;
    }

    private static MCreatorWorkspaceSession attach(Workspace workspace) throws Exception {
        return MCreatorWorkspaceSession.attach(workspace, UUID.randomUUID(),
                new InMemoryWorkspaceTaskGateway(Clock.systemUTC(), UUID::randomUUID), Clock.systemUTC(), UUID::randomUUID);
    }

    private static CommandOutcome create(MCreatorWorkspaceSession session, long revision, String name, String values) {
        JsonObject payload = new JsonObject(); payload.addProperty("elementType", "item"); payload.addProperty("name", name);
        payload.add("initialValues", JsonParser.parseString(values));
        return session.uiEntry().execute(Command.of(UUID.randomUUID(), session.workspaceId(), revision, Operation.CREATE_MOD_ELEMENT, payload));
    }

    private static CommandOutcome update(MCreatorWorkspaceSession session, long revision, String elementId, String changes) {
        JsonObject payload = new JsonObject(); payload.addProperty("elementId", elementId);
        payload.add("changes", JsonParser.parseString(changes));
        var outcome = session.uiEntry().execute(Command.of(UUID.randomUUID(), session.workspaceId(), revision, Operation.UPDATE_MOD_ELEMENT, payload));
        assertEquals("committed", outcome.result().status(), outcome.result().diagnostics().toString());
        return outcome;
    }

    private static String elementId(CommandOutcome outcome) {
        assertEquals("committed", outcome.result().status(), outcome.result().diagnostics().toString());
        return outcome.result().data().getAsJsonObject().getAsJsonObject("element").get("id").getAsString();
    }

    private static Item item(Workspace workspace, String name) {
        return (Item) workspace.getModElementByName(name).getGeneratableElement();
    }

    private JsonObject storedDefinition(String name) throws Exception {
        return JsonParser.parseString(Files.readString(root.resolve("elements/" + name + ".mod.json")))
                .getAsJsonObject().getAsJsonObject("definition");
    }

    private Path sourceFile(String name) throws Exception {
        try (var paths = Files.walk(root.resolve("src/main/java"))) {
            return paths.filter(p -> p.getFileName().toString().equalsIgnoreCase(name.replace("_", "") + "Item.java")
                    || p.getFileName().toString().equalsIgnoreCase(name + "Item.java")).findFirst().orElseThrow();
        }
    }

    private String generatedSource(Workspace workspace, Item item, String name) throws Exception {
        assertTrue(workspace.getGenerator().generateElement(item));
        return Files.readString(sourceFile(name));
    }
}
