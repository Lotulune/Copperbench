package net.mcreator.java;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ImportTreeBuilderIndexedSourcesTest {

	@Test void addsIndexedSourcesWithoutWritingIntoTheUnmodifiableGeneratedTree(@TempDir Path temp) throws Exception {
		Path sourceRoot = Files.createDirectories(temp.resolve("sources"));
		Path blockSource = sourceRoot.resolve("net/minecraft/world/level/block/Block.java");
		Files.createDirectories(blockSource.getParent());
		Files.writeString(blockSource, "package net.minecraft.world.level.block; public class Block {}");
		Path workspace = Files.createDirectories(temp.resolve("workspace"));
		Path index = workspace.resolve("build/mcreator/minecraft-sources.txt");
		Files.createDirectories(index.getParent());
		Files.writeString(index, sourceRoot + "\n", StandardCharsets.UTF_8);

		Map<String, List<String>> generated = Collections.unmodifiableMap(
				Map.of("Block", List.of("org.example.Block"), "Items", List.of("net.minecraft.world.item.Items")));

		Map<String, List<String>> tree = ImportTreeBuilder.withIndexedSources(generated, workspace.toFile());

		assertEquals(List.of("org.example.Block", "net.minecraft.world.level.block.Block"), tree.get("Block"));
		assertEquals(List.of("net.minecraft.world.item.Items"), tree.get("Items"));
		assertEquals(List.of("org.example.Block"), generated.get("Block"));
		assertThrows(UnsupportedOperationException.class, () -> tree.put("Other", List.of()));
	}

	@Test void returnsTheGivenTreeWhenTheWorkspaceHasNoSourceIndex(@TempDir Path temp) {
		Map<String, List<String>> generated = Map.of("Block", List.of("org.example.Block"));

		assertSame(generated, ImportTreeBuilder.withIndexedSources(generated, temp.toFile()));
	}
}
