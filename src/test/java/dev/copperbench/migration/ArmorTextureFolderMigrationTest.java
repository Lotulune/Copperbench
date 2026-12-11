/*
 * Copyright (C) 2026 Copperbench contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package dev.copperbench.migration;

import dev.copperbench.testing.McreatorTestRuntime;
import net.mcreator.ui.workspace.resources.TextureType;
import net.mcreator.workspace.Workspace;
import net.mcreator.workspace.settings.WorkspaceSettings;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Workspaces whose armor textures an earlier fabric-1.20.1 or fabric-1.21.1 generator stored in the later layout. */
class ArmorTextureFolderMigrationTest {
	private static final String LEGACY = "src/main/resources/assets/armor_check/textures/entity/equipment/humanoid";
	private static final String CURRENT = "src/main/resources/assets/armor_check/textures/models/armor";

	@TempDir Path root;

	@BeforeAll static void initialize() throws Exception { McreatorTestRuntime.ensureInitialized(); }

	@ParameterizedTest @ValueSource(strings = { "fabric-1.20.1", "fabric-1.21.1" })
	void openingMovesArmorTexturesToTheFolderMinecraftReads(String generator) throws Exception {
		Path document = create(generator);
		write(LEGACY + "/ember_layer_1.png", "ember one");
		write(LEGACY + "/ember_layer_2.png", "ember two");

		try (Workspace workspace = Workspace.readFromFS(document.toFile(), null)) {
			assertEquals(List.of("ember_layer_1.png", "ember_layer_2.png"),
					workspace.getFolderManager().getTexturesList(TextureType.ARMOR).stream().map(File::getName).sorted().toList());
		}
		assertEquals("ember one", read(CURRENT + "/ember_layer_1.png"));
		assertEquals("ember two", read(CURRENT + "/ember_layer_2.png"));
		// The emptied folders of the later layout go too, so they do not look like a place to put textures
		assertFalse(Files.exists(root.resolve("src/main/resources/assets/armor_check/textures/entity")));

		// A second open has nothing to move
		try (Workspace workspace = Workspace.readFromFS(document.toFile(), null)) {
			assertEquals(2, workspace.getFolderManager().getTexturesList(TextureType.ARMOR).size());
		}
	}

	@Test void openingNeverReplacesATextureOrMovesOtherFiles() throws Exception {
		Path document = create("fabric-1.21.1");
		write(LEGACY + "/ember_layer_1.png", "old place");
		write(CURRENT + "/ember_layer_1.png", "already in place");
		write(LEGACY + "/ember_layer_2.png", "only copy");
		write(LEGACY + "/notes.txt", "mine");

		try (Workspace ignored = Workspace.readFromFS(document.toFile(), null)) {
			assertEquals("already in place", read(CURRENT + "/ember_layer_1.png"));
			assertEquals("old place", read(LEGACY + "/ember_layer_1.png"));
			assertEquals("only copy", read(CURRENT + "/ember_layer_2.png"));
			assertEquals("mine", read(LEGACY + "/notes.txt"));
		}
	}

	@Test void generatorsForTheLaterLayoutKeepTheirFolder() throws Exception {
		Path document = create("fabric-26.2");
		write(LEGACY + "/ember_layer_1.png", "ember one");

		try (Workspace workspace = Workspace.readFromFS(document.toFile(), null)) {
			assertEquals(1, workspace.getFolderManager().getTexturesList(TextureType.ARMOR).size());
			assertTrue(Files.isRegularFile(root.resolve(LEGACY + "/ember_layer_1.png")));
		}
	}

	private Path create(String generator) throws Exception {
		Path document = root.resolve("armor_check.mcreator");
		WorkspaceSettings settings = new WorkspaceSettings("armor_check");
		settings.setModName("Armor Check");
		settings.setVersion("1.0.0");
		settings.setCurrentGenerator(generator);
		Workspace.createWorkspace(document.toFile(), settings).close();
		return document;
	}

	private void write(String path, String content) throws Exception {
		Files.createDirectories(root.resolve(path).getParent());
		Files.writeString(root.resolve(path), content);
	}

	private String read(String path) throws Exception { return Files.readString(root.resolve(path)); }
}
