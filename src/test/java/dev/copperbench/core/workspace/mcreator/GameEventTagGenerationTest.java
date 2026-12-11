package dev.copperbench.core.workspace.mcreator;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import dev.copperbench.testing.McreatorTestRuntime;
import net.mcreator.generator.TagsUtils;
import net.mcreator.minecraft.TagType;
import net.mcreator.workspace.Workspace;
import net.mcreator.workspace.elements.TagElement;
import net.mcreator.workspace.settings.WorkspaceSettings;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;

/** One invalid id makes Minecraft reject a whole tag, so an event only later versions have must not reach the file. */
class GameEventTagGenerationTest {
	@TempDir Path root;

	@BeforeAll static void initialize() throws Exception {
		McreatorTestRuntime.ensureInitialized();
	}

	/** Minecraft 26.2 added the bounce event; the shared data list has offered it to every generator since. */
	@ParameterizedTest
	@CsvSource({ "fabric-1.20.1,false", "neoforge-1.20.1,false", "fabric-1.21.1,false", "neoforge-1.21.1,false",
			"fabric-26.1.2,false", "neoforge-26.1.2,false", "fabric-26.2,true", "neoforge-26.2,true", "fabric-26.3,true",
			"neoforge-26.3,true" })
	void tagHoldsTheBounceEventOnlyWhereMinecraftHasIt(String generator, boolean hasBounce) throws Exception {
		WorkspaceSettings settings = new WorkspaceSettings("tag_check");
		settings.setModName("Tag Check"); settings.setVersion("1.0.0"); settings.setCurrentGenerator(generator);
		try (Workspace workspace = Workspace.createWorkspace(root.resolve("tag_check.mcreator").toFile(), settings)) {
			TagElement tag = new TagElement(TagType.GAME_EVENTS, "minecraft:mob_can_listen");
			workspace.getTagElements().put(tag, new ArrayList<>(List.of(TagElement.Entry.managed("BOUNCE"),
					TagElement.Entry.managed("STEP"), TagElement.Entry.managed("#allay_can_listen"),
					TagElement.Entry.unmanaged("EXTERNAL:othermod:hum"))));
			TagsUtils.generateTagsFiles(workspace.getGenerator(), workspace,
					workspace.getGeneratorConfiguration().getTagsSpecification());

			Set<String> ids = new TreeSet<>();
			for (JsonElement value : JsonParser.parseString(Files.readString(
					TagsUtils.getTagFileFor(workspace, tag).toPath())).getAsJsonObject().getAsJsonArray("values"))
				ids.add(value.isJsonObject() ? value.getAsJsonObject().get("id").getAsString() : value.getAsString());
			Set<String> expected = new TreeSet<>(Set.of("step", "#allay_can_listen", "othermod:hum"));
			if (hasBounce) expected.add("bounce");
			assertEquals(expected, ids);
			assertEquals(4, workspace.getTagElements().get(tag).size(), "the workspace keeps what the author chose");
		}
	}
}
