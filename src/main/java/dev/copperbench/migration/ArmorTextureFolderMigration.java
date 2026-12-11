/*
 * Copyright (C) 2026 Copperbench contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package dev.copperbench.migration;

import dev.copperbench.generator.WorkspaceExecutionSnapshot;
import net.mcreator.generator.GeneratorUtils;
import net.mcreator.ui.workspace.resources.TextureType;
import net.mcreator.workspace.Workspace;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;

/**
 * Moves armor textures out of the folder an earlier version of the workspace's generator kept them in.
 *
 * <p>Up to Copperbench 0.2.0 the Fabric 1.20.1 and 1.21.1 generators stored them in the equipment layout of later
 * Minecraft versions, which these versions do not read. A generator that moved its armor textures names the earlier
 * folder as {@value #LEGACY_FOLDER} in its {@code generator.yaml}. Without the move such a workspace would lose sight
 * of its armor textures: both the editors and the game look only in the current folder.</p>
 *
 * <p>A texture that already exists in the current folder is never replaced; the earlier file then stays where it is.</p>
 */
public final class ArmorTextureFolderMigration {
	private static final Logger LOG = LogManager.getLogger("Armor texture migration");

	/** The {@code generator.yaml} key for the folder an earlier version of that generator kept armor textures in. */
	static final String LEGACY_FOLDER = "legacy_armor_textures_dir";

	private ArmorTextureFolderMigration() {}

	/** Moves the textures of an opened workspace. A failure is logged and leaves the rest for the next open. */
	public static void migrate(Workspace workspace) {
		File legacy = GeneratorUtils.getSpecificRoot(workspace, workspace.getGeneratorConfiguration(), LEGACY_FOLDER);
		File current = workspace.getFolderManager().getTexturesFolder(TextureType.ARMOR);
		if (legacy == null || current == null || !legacy.isDirectory()) return;
		try {
			move(legacy.toPath(), current.toPath());
		} catch (IOException | RuntimeException failure) {
			LOG.error("Could not move the armor textures in {} to {}", legacy, current, failure);
		}
	}

	private static void move(Path legacy, Path current) throws IOException {
		WorkspaceExecutionSnapshot.rejectLinks(legacy);
		WorkspaceExecutionSnapshot.rejectLinks(current);
		List<Path> textures;
		try (var files = Files.list(legacy)) {
			textures = files.filter(file -> file.getFileName().toString().matches(".+_layer_[12]\\.png")
					&& Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)).sorted().toList();
		}
		Files.createDirectories(current);
		for (Path texture : textures) {
			Path target = current.resolve(texture.getFileName());
			if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
				LOG.warn("Kept the armor texture {}; {} already exists and is the one the game reads", texture, target);
				continue;
			}
			Files.move(texture, target);
			LOG.info("Moved the armor texture {} to {}, where the game reads it", texture, target);
		}
		// Drop the folders this emptied. Any other file in them keeps its folder; the textures folder is never empty here.
		try {
			for (Path folder = legacy; folder != null; folder = folder.getParent()) Files.delete(folder);
		} catch (DirectoryNotEmptyException done) {
			LOG.debug("Kept {}", done.getFile());
		}
	}
}
