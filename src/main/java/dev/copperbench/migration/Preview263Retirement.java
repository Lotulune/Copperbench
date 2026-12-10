/*
 * Copyright (C) 2026 Copperbench contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package dev.copperbench.migration;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.copperbench.generator.WorkspaceExecutionSnapshot;
import net.mcreator.element.GeneratableElement;
import net.mcreator.generator.GeneratorStats;
import net.mcreator.generator.setup.WorkspaceGeneratorSetup;
import net.mcreator.workspace.Workspace;
import net.mcreator.workspace.elements.ModElement;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Hands a workspace made with the retired Copperbench 26.3 preview to the adopted 26.3 generators.
 *
 * <p>The preview and the adopted generators share the generator IDs {@code fabric-26.3} and {@code neoforge-26.3},
 * so such a workspace opens under the adopted generator without asking. Its element definitions are ordinary MCreator
 * definitions and open unchanged, but the preview's workspace base left Gradle dependency locks and a dependency
 * verification file that the adopted template does not write: re-applying the template does not remove them, and
 * Gradle would then verify the template's dependencies against the preview's list.</p>
 *
 * <p>On the first open this moves those files, and copies of the build files the template replaces, to
 * {@value #DIRECTORY}, re-applies the adopted template, asks for Gradle setup and code regeneration, and writes
 * {@value #REPORT}. The report lists every moved or copied file and every element, and names elements the adopted
 * generator does not cover and preview values the element definition has no field for. Nothing is deleted.</p>
 */
public final class Preview263Retirement {
	private static final Logger LOG = LogManager.getLogger("Preview 26.3 retirement");

	public static final Set<String> GENERATORS = Set.of("fabric-26.3", "neoforge-26.3");
	public static final String DIRECTORY = ".copperbench/migrations/preview-26.3";
	public static final String REPORT = DIRECTORY + "/report.json";
	public static final String KIND = "copperbench.preview-26.3-retirement";

	/** Files only the preview's workspace base wrote. They are moved out of the build. */
	static final List<String> PREVIEW_ONLY = List.of("gradle.lockfile", "gradle/linux.lockfile",
			"gradle/verification-metadata.xml", "gradle/normalize-local-minecraft.gradle");
	/** Base files the adopted template rewrites. Copies of the preview's versions are kept. */
	static final List<String> REWRITTEN = List.of("build.gradle", "settings.gradle", "gradle.properties",
			"gradle/wrapper/gradle-wrapper.properties");
	/** Preview values that are product metadata rather than element definition fields. */
	private static final Set<String> METADATA_VALUES = Set.of("name", "displayName", "description", "code", "codeFiles",
			"sourceFingerprints");

	private Preview263Retirement() {}

	/** True for a 26.3 workspace whose build file is still the preview's (it locks every configuration). */
	public static boolean pending(Path root, String generatorId) {
		if (generatorId == null || !GENERATORS.contains(generatorId) || Files.exists(root.resolve(REPORT)))
			return false;
		Path build = root.resolve("build.gradle");
		try {
			return Files.isRegularFile(build) && Files.readString(build, StandardCharsets.UTF_8)
					.contains("lockAllConfigurations()");
		} catch (IOException unreadable) {
			// The open path reports the unreadable build file itself.
			return false;
		}
	}

	/** The report written by an earlier retirement, if any. */
	public static Optional<JsonObject> report(Path root) {
		Path report = root.resolve(REPORT);
		if (!Files.isRegularFile(report)) return Optional.empty();
		try {
			JsonElement value = JsonParser.parseString(Files.readString(report, StandardCharsets.UTF_8));
			return value.isJsonObject() ? Optional.of(value.getAsJsonObject()) : Optional.empty();
		} catch (IOException | RuntimeException unreadable) {
			JsonObject broken = new JsonObject();
			broken.addProperty("kind", KIND);
			broken.addProperty("unreadable", true);
			return Optional.of(broken);
		}
	}

	/**
	 * Retires the preview's files in an opened workspace. A failure puts the moved files back and leaves the
	 * workspace as it was, so the next open tries again; the workspace still opens.
	 */
	public static Optional<JsonObject> retireIfPending(Workspace workspace) {
		Path root = workspace.getWorkspaceFolder().toPath().toAbsolutePath().normalize();
		if (!pending(root, workspace.getWorkspaceSettings().getCurrentGenerator())) return Optional.empty();
		List<Path[]> moved = new ArrayList<>();
		try {
			JsonObject report = retire(workspace, root, moved);
			LOG.warn("Retired the Copperbench 26.3 preview's Gradle files in {}; report: {}", root, root.resolve(REPORT));
			return Optional.of(report);
		} catch (IOException | RuntimeException failure) {
			for (Path[] move : moved.reversed()) {
				try {
					Files.move(move[1], move[0], StandardCopyOption.REPLACE_EXISTING);
				} catch (IOException restore) {
					failure.addSuppressed(restore);
				}
			}
			LOG.error("Could not retire the Copperbench 26.3 preview's Gradle files in {}", root, failure);
			return Optional.empty();
		}
	}

	private static JsonObject retire(Workspace workspace, Path root, List<Path[]> moved) throws IOException {
		Path backup = root.resolve(DIRECTORY).resolve("preview-files");
		if (Files.exists(backup))
			throw new IOException("Backup folder already exists: " + backup);
		JsonArray movedFiles = new JsonArray(), copiedFiles = new JsonArray();
		for (String relative : REWRITTEN) {
			Path file = root.resolve(relative);
			if (!Files.isRegularFile(file)) continue;
			Path target = backup.resolve(relative);
			Files.createDirectories(target.getParent());
			Files.copy(file, target, StandardCopyOption.COPY_ATTRIBUTES);
			copiedFiles.add(fileEntry(relative, root.relativize(target), file));
		}
		for (String relative : PREVIEW_ONLY) {
			Path file = root.resolve(relative);
			if (!Files.isRegularFile(file)) continue;
			Path target = backup.resolve(relative);
			Files.createDirectories(target.getParent());
			JsonObject entry = fileEntry(relative, root.relativize(target), file);
			Files.move(file, target);
			moved.add(new Path[] { file, target });
			movedFiles.add(entry);
		}

		WorkspaceGeneratorSetup.setupWorkspaceBaseOrThrow(workspace);
		WorkspaceGeneratorSetup.requestSetup(workspace);
		workspace.requireRegenerate();

		JsonObject report = new JsonObject();
		report.addProperty("schemaVersion", 1);
		report.addProperty("kind", KIND);
		report.addProperty("retiredAt", Instant.now().toString());
		report.addProperty("generatorId", workspace.getWorkspaceSettings().getCurrentGenerator());
		report.addProperty("generatorVersion", workspace.getGenerator().getFullGeneratorVersion());
		report.addProperty("workspaceMCreatorVersion", workspace.getMCreatorVersion());
		report.add("movedFiles", movedFiles);
		report.add("copiedFiles", copiedFiles);
		JsonArray actions = new JsonArray();
		actions.add("The adopted generator's workspace template replaced the build files listed under copiedFiles.");
		actions.add("Gradle setup and code regeneration run on the next open or build.");
		report.add("actions", actions);
		JsonArray unsupported = new JsonArray();
		report.add("elements", elements(workspace, root, unsupported));
		report.add("unsupported", unsupported);
		report.addProperty("complete", unsupported.isEmpty());

		Path reportFile = root.resolve(REPORT);
		Path temporary = Files.createTempFile(reportFile.getParent(), "report", ".tmp");
		Files.writeString(temporary, new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(report),
				StandardCharsets.UTF_8);
		Files.move(temporary, reportFile, StandardCopyOption.REPLACE_EXISTING);
		return report;
	}

	private static JsonArray elements(Workspace workspace, Path root, JsonArray unsupported) {
		Map<?, GeneratorStats.CoverageStatus> coverage = workspace.getGenerator().getGeneratorStats()
				.getModElementTypeCoverageInfo();
		JsonArray elements = new JsonArray();
		for (ModElement element : workspace.getModElements()) {
			JsonObject entry = new JsonObject();
			entry.addProperty("name", element.getName());
			entry.addProperty("type", element.getTypeString());
			entry.addProperty("codeLocked", element.isCodeLocked());
			GeneratorStats.CoverageStatus status = element.getType() == null ? null : coverage.get(element.getType());
			entry.addProperty("coverage", status == null ? "NONE" : status.name());
			if (status == null || status == GeneratorStats.CoverageStatus.NONE)
				unsupported.add(problem(element, "ELEMENT_TYPE_NOT_GENERATED",
						"The adopted generator does not generate this element type. The element and its definition are kept."));
			GeneratableElement definition = null;
			try {
				definition = element.getGeneratableElement();
			} catch (RuntimeException failure) {
				LOG.warn("Could not load definition of {}", element.getName(), failure);
			}
			if (definition == null) {
				unsupported.add(problem(element, "ELEMENT_DEFINITION_UNREADABLE",
						"The element definition did not load under the adopted generator. Its file under elements/ is kept."));
			} else if (element.getMetadata("dev.copperbench.values") instanceof Map<?, ?> values) {
				// Code elements serialize to no definition; their values are all product metadata.
				JsonElement serialized = JsonParser.parseString(workspace.getModElementManager()
						.generatableElementToJSON(definition));
				JsonObject fields = serialized.isJsonObject() && serialized.getAsJsonObject().has("definition")
						&& serialized.getAsJsonObject().get("definition").isJsonObject()
						? serialized.getAsJsonObject().getAsJsonObject("definition") : new JsonObject();
				JsonArray metadataOnly = new JsonArray();
				for (Object key : values.keySet())
					if (!METADATA_VALUES.contains(key.toString()) && !fields.has(key.toString()))
						metadataOnly.add(key.toString());
				if (!metadataOnly.isEmpty()) {
					entry.add("valuesWithoutDefinitionField", metadataOnly);
					JsonObject problem = problem(element, "PREVIEW_VALUES_WITHOUT_FIELD",
							"These preview values have no field in the adopted element definition. They stay in the "
									+ "element metadata; set them again in the editor if they should take effect.");
					problem.add("values", metadataOnly);
					unsupported.add(problem);
				}
			}
			if (element.getTypeString().equals("code")) {
				JsonArray missing = new JsonArray();
				for (String file : codeFiles(element))
					if (!Files.isRegularFile(root.resolve(file))) missing.add(file);
				entry.addProperty("codeFiles", codeFiles(element).size());
				if (!missing.isEmpty()) {
					JsonObject problem = problem(element, "CODE_FILE_MISSING",
							"These source files of a code element were not found in the workspace.");
					problem.add("files", missing);
					unsupported.add(problem);
				}
			}
			elements.add(entry);
		}
		return elements;
	}

	private static List<String> codeFiles(ModElement element) {
		List<String> files = new ArrayList<>();
		if (element.getMetadata("files") instanceof List<?> list) list.forEach(file -> files.add(file.toString()));
		return files;
	}

	private static JsonObject problem(ModElement element, String code, String message) {
		JsonObject problem = new JsonObject();
		problem.addProperty("element", element.getName());
		problem.addProperty("type", element.getTypeString());
		problem.addProperty("code", code);
		problem.addProperty("message", message);
		return problem;
	}

	private static JsonObject fileEntry(String relative, Path backup, Path file) throws IOException {
		JsonObject entry = new JsonObject();
		entry.addProperty("path", relative);
		entry.addProperty("backup", backup.toString().replace('\\', '/'));
		entry.addProperty("sha256", WorkspaceExecutionSnapshot.sha256(file));
		return entry;
	}
}
