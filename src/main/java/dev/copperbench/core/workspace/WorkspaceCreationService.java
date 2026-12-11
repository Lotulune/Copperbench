/*
 * Copyright (C) 2026 Copperbench contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package dev.copperbench.core.workspace;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.copperbench.generator.BundledJdkLocator;
import dev.copperbench.gradle.GradleDistributionPool;
import dev.copperbench.gradle.MinecraftMappingsCacheRepair;
import dev.copperbench.platform.RuntimePlatform;
import dev.copperbench.tracks.VersionTrackCatalog;
import net.mcreator.generator.Generator;
import net.mcreator.generator.GeneratorConfiguration;
import net.mcreator.generator.setup.WorkspaceGeneratorSetup;
import net.mcreator.gradle.GradleUtils;
import net.mcreator.io.UserFolderManager;
import net.mcreator.preferences.PreferencesManager;
import net.mcreator.workspace.Workspace;
import net.mcreator.workspace.settings.WorkspaceSettings;
import net.mcreator.workspace.WorkspaceFolderManager;

import javax.annotation.Nullable;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Domain service that creates a new workspace from the visual new-workspace form.
 * It validates the generator against the version-track catalog and the loaded
 * generator cache, then delegates workspace construction to the upstream
 * Workspace.createWorkspace entry point so the new flow and the Swing dialog
 * produce identical workspace files.
 */
public final class WorkspaceCreationService {

	public static final String RESOURCE_PACK_GENERATOR_ID = "resourcepack-1.21.1";
	/** Standalone resource-pack generators offered for creation, newest Minecraft version first. */
	public static final List<String> RESOURCE_PACK_GENERATOR_IDS = List.of("resourcepack-26.3.x",
			RESOURCE_PACK_GENERATOR_ID);
	/** Standalone data-pack generators offered for creation, newest Minecraft version first. */
	public static final List<String> DATA_PACK_GENERATOR_IDS = List.of("datapack-26.3.x", "datapack-26.1.x",
			"datapack-1.21.1", "datapack-1.20.1");
	private static final Object GRADLE_SETUP_LOCK = new Object();

	/** Result of a creation attempt; diagnostics are stable codes, never Java exception text. */
	public record CreationResult(boolean complete, String workspaceFile, String generatorId,
			List<String> diagnostics, String detail, JsonObject imported) {
		public CreationResult(boolean complete, String workspaceFile, String generatorId, List<String> diagnostics) {
			this(complete, workspaceFile, generatorId, diagnostics, null, null);
		}

		public CreationResult(boolean complete, String workspaceFile, String generatorId, List<String> diagnostics,
				String detail) {
			this(complete, workspaceFile, generatorId, diagnostics, detail, null);
		}
	}

	private void setupJavaWorkspace(Workspace workspace, String generatorId) {
		VersionTrackCatalog.LoaderStatus track = catalog.findGenerator(generatorId)
				.orElseThrow(() -> new WorkspaceBaseGenerationException("UNSUPPORTED_GENERATOR"));
		Path javaHome;
		try {
			javaHome = BundledJdkLocator.locate(distributionRoot, track.javaRelease());
		} catch (RuntimeException exception) {
			throw new WorkspaceBaseGenerationException("BUNDLED_JDK_MISSING");
		}

		GradleDistributionPool.seedForWorkspace(workspace);
		synchronized (GRADLE_SETUP_LOCK) {
			File previousJavaHome = PreferencesManager.PREFERENCES.hidden.java_home.get();
			try {
				PreferencesManager.PREFERENCES.hidden.java_home.set(javaExecutable(javaHome).toFile());
				var connection = GradleUtils.getGradleProjectConnection(workspace);
				if (connection == null)
					throw new WorkspaceBaseGenerationException("WORKSPACE_GRADLE_SYNC_FAILED");
				try {
					GradleUtils.getGradleSyncLauncher(workspace.getGeneratorConfiguration(), connection).run();
				} catch (RuntimeException firstFailure) {
					int repaired = MinecraftMappingsCacheRepair.repairCorruptMappings(
							workspace.getWorkspaceFolder().toPath());
					if (repaired <= 0)
						throw new WorkspaceBaseGenerationException("WORKSPACE_GRADLE_SYNC_FAILED", firstFailure);
					GradleUtils.getGradleSyncLauncher(workspace.getGeneratorConfiguration(), connection).run();
				}
				try {
					if (workspace.getGeneratorConfiguration().requiresMinecraftSourceIndex()) workspace.getGenerator().reloadGradleCaches();
				} catch (RuntimeException exception) {
					throw new WorkspaceBaseGenerationException("WORKSPACE_GRADLE_CACHE_FAILED", exception);
				}
				if (!workspace.getGenerator().generateBase())
					throw new WorkspaceBaseGenerationException("WORKSPACE_BASE_GENERATION_FAILED");
				WorkspaceGeneratorSetup.completeSetup(workspace.getGenerator());
				workspace.getGenerator().runResourceSetupTasks();
			} finally {
				PreferencesManager.PREFERENCES.hidden.java_home.set(previousJavaHome);
			}
		}
	}

	private static Path javaExecutable(Path javaHome) {
		return javaHome.resolve("bin").resolve(RuntimePlatform.current().javaExecutableName());
	}

	/** Prepares a reserved 26.3 copy after Core has checked its plan, source and authority. */
	public void prepareVersionCopy(Workspace workspace) {
		String generatorId = workspace.getWorkspaceSettings().getCurrentGenerator();
		if (!List.of("fabric-26.3", "neoforge-26.3").contains(generatorId))
			throw new IllegalArgumentException("Version copy requires an exact 26.3 generator.");
		WorkspaceGeneratorSetup.setupWorkspaceBaseOrThrow(workspace);
		GradleUtils.updateMCreatorBuildFile(workspace);
		setupJavaWorkspace(workspace, generatorId);
	}

	private static final class WorkspaceBaseGenerationException extends RuntimeException {
		private static final long serialVersionUID = 1L;
		private final String diagnostic;

		private WorkspaceBaseGenerationException(String diagnostic) {
			this.diagnostic = diagnostic;
		}

		private WorkspaceBaseGenerationException(String diagnostic, Throwable cause) {
			super(cause);
			this.diagnostic = diagnostic;
		}
	}

	private static final Pattern MOD_ID = Pattern.compile("^(?=.{2,32}$)[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)*$");
	private static final Pattern MOD_NAME = Pattern.compile("^\\S.{0,63}$");
	private static final Pattern PACKAGE_NAME = Pattern.compile("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$");

	private final VersionTrackCatalog catalog;
	private final Path distributionRoot;

	public WorkspaceCreationService() {
		this(VersionTrackCatalog.official(), Path.of(System.getProperty("user.dir")));
	}

	public WorkspaceCreationService(VersionTrackCatalog catalog) {
		this(catalog, Path.of(System.getProperty("user.dir")));
	}

	public WorkspaceCreationService(VersionTrackCatalog catalog, Path distributionRoot) {
		this.catalog = Objects.requireNonNull(catalog);
		this.distributionRoot = Objects.requireNonNull(distributionRoot).toAbsolutePath().normalize();
	}

	/** Lists the generators offered by the visual new-workspace flow: catalog track first, then cache check. */
	public List<JsonObject> listGenerators() {
		Map<String, JsonObject> byId = new LinkedHashMap<>();
		for (VersionTrackCatalog.Track track : catalog.tracks()) {
			for (VersionTrackCatalog.LoaderStatus loader : track.loaders()) {
				if (loader.status() != VersionTrackCatalog.SupportStatus.SUPPORTED)
					continue;
				JsonObject item = new JsonObject();
				item.addProperty("generatorId", loader.generatorId());
				item.addProperty("loader", loader.loader().name().toLowerCase(Locale.ROOT));
				item.addProperty("minecraftVersion", loader.minecraftVersion());
				item.addProperty("trackId", track.id().name().toLowerCase(Locale.ROOT));
				item.addProperty("displayName", loader.generatorId());
				item.addProperty("dynamic", track.dynamic());
				GeneratorConfiguration configuration = generatorConfiguration(loader.generatorId());
				item.addProperty("available", configuration != null);
				item.addProperty("workspaceGeneratorName",
						configuration == null ? loader.generatorId() : configuration.getGeneratorName());
				byId.put(loader.generatorId(), item);
			}
		}
		addResourcePackGenerator(byId);
		addDataPackGenerators(byId);
		return List.copyOf(byId.values());
	}

	/**
	 * Validates the form and creates the workspace. The caller supplies the raw
	 * form values; this method owns all domain rules so the UI never re-implements
	 * them.
	 */
	public CreationResult create(String generatorId, String modName, String modId, String packageName,
			String workspaceFolderPath, String version) {
		return create(generatorId, modName, modId, packageName, workspaceFolderPath, version, false);
	}

	/** Called after the Core preview/authority gate; the ordinary overload continues to reject previews. */
	public CreationResult create(String generatorId, String modName, String modId, String packageName,
			String workspaceFolderPath, String version, boolean selectedPreview) {
		return create(generatorId, modName, modId, packageName, workspaceFolderPath, version, selectedPreview, null);
	}

	/**
	 * @param importArchive an existing data pack ZIP whose {@code data/} tree and icon a new data pack workspace starts
	 *                      with, or {@code null}; the result's {@code imported} summary then reports what was kept and
	 *                      what the content check found
	 */
	public CreationResult create(String generatorId, String modName, String modId, String packageName,
			String workspaceFolderPath, String version, boolean selectedPreview, @Nullable Path importArchive) {
		Objects.requireNonNull(generatorId);
		Objects.requireNonNull(modName);
		Objects.requireNonNull(modId);
		List<String> diagnostics = validateCreation(generatorId, modName, modId, packageName, workspaceFolderPath, selectedPreview);
		if (!diagnostics.isEmpty())
			return new CreationResult(false, null, generatorId, diagnostics);
		DataPackArchive.Inspection inspection = null;
		if (importArchive != null) {
			if (!isDataPackGenerator(generatorId))
				return new CreationResult(false, null, generatorId, List.of("IMPORT_REQUIRES_DATA_PACK"));
			try {
				inspection = DataPackArchive.inspect(importArchive);
			} catch (DataPackArchive.ArchiveException exception) {
				return new CreationResult(false, null, generatorId, List.of(exception.code()), exception.getMessage());
			}
		}

		Path workspaceFolder = Path.of(workspaceFolderPath).toAbsolutePath().normalize();
		GeneratorConfiguration configuration = generatorConfiguration(generatorId);

		WorkspaceSettings settings = new WorkspaceSettings(modId);
		settings.setModName(modName);
		settings.setVersion(version == null || version.isBlank() ? "1.0.0" : version);
		settings.setCurrentGenerator(configuration.getGeneratorName());
		if (packageName != null && !packageName.isBlank())
			settings.setModElementsPackage(packageName);
		// The generated pack.mcmeta writes this description.
		if (inspection != null && inspection.description() != null)
			settings.setDescription(inspection.description());

		File workspaceFile = workspaceFolder.resolve(modId + ".mcreator").toFile();
		boolean preserveWorkspaceFolder = Files.exists(workspaceFolder);
		try (Workspace workspace = Workspace.createWorkspace(workspaceFile, settings)) {
			JsonObject imported = null;
			try {
				WorkspaceGeneratorSetup.setupWorkspaceBaseOrThrow(workspace);
				GradleUtils.updateMCreatorBuildFile(workspace);
				if (isResourcePackGenerator(generatorId))
					setupResourcePackWorkspace(workspace, workspaceFolder);
				else if (isDataPackGenerator(generatorId)) {
					setupDataPackWorkspace(workspace, workspaceFolder);
					if (inspection != null)
						imported = importDataPack(importArchive, inspection, workspaceFolder, generatorId, modId);
				} else
					setupJavaWorkspace(workspace, generatorId);
			} catch (RuntimeException exception) {
				if (exception instanceof WorkspaceBaseGenerationException || exception instanceof ImportFailure)
					throw exception;
				throw new WorkspaceSkeletonSetupException(exception);
			}
			return new CreationResult(true, workspaceFile.getAbsolutePath(), generatorId, List.of(), null, imported);
		} catch (ImportFailure failure) {
			return failedCreation(generatorId, workspaceFolder, preserveWorkspaceFolder, failure.archive.code(), failure.archive);
		} catch (WorkspaceBaseGenerationException exception) {
			return failedCreation(generatorId, workspaceFolder, preserveWorkspaceFolder,
					exception.diagnostic, exception);
		} catch (WorkspaceSkeletonSetupException exception) {
			return failedCreation(generatorId, workspaceFolder, preserveWorkspaceFolder,
					"WORKSPACE_SKELETON_SETUP_FAILED", exception);
		} catch (RuntimeException exception) {
			return failedCreation(generatorId, workspaceFolder, preserveWorkspaceFolder, "WORKSPACE_CREATE_FAILED", exception);
		}
	}

	/**
	 * Performs the complete non-writing validation used by {@link #create}. Hosts
	 * that need a trusted user confirmation can call this before prompting, then
	 * call {@code create} only after the user approves. Keeping the preflight in
	 * this service prevents CLI/MCP/UI hosts from inventing divergent creation
	 * rules.
	 */
	public List<String> validateCreation(String generatorId, String modName, String modId, String packageName,
			String workspaceFolderPath) {
		return validateCreation(generatorId, modName, modId, packageName, workspaceFolderPath, false);
	}

	/** Read-only preflight that also checks an import archive: a readable data pack ZIP for a data pack generator. */
	public List<String> validateCreation(String generatorId, String modName, String modId, String packageName,
			String workspaceFolderPath, boolean selectedPreview, @Nullable Path importArchive) {
		List<String> diagnostics = new ArrayList<>(validateCreation(generatorId, modName, modId, packageName,
				workspaceFolderPath, selectedPreview));
		if (importArchive != null) {
			if (!isDataPackGenerator(generatorId)) diagnostics.add("IMPORT_REQUIRES_DATA_PACK");
			else try { DataPackArchive.inspect(importArchive); }
			catch (DataPackArchive.ArchiveException exception) { diagnostics.add(exception.code()); }
		}
		return List.copyOf(diagnostics);
	}

	/** Read-only backend preflight. selectedPreview is an internal Core decision, never a form field. */
	public List<String> validateCreation(String generatorId, String modName, String modId, String packageName,
			String workspaceFolderPath, boolean selectedPreview) {
		Objects.requireNonNull(generatorId);
		Objects.requireNonNull(modName);
		Objects.requireNonNull(modId);
		List<String> diagnostics = new ArrayList<>(
				validate(generatorId, modName, modId, packageName, workspaceFolderPath));
		if (!diagnostics.isEmpty())
			return List.copyOf(diagnostics);

		Path workspaceFolder = Path.of(workspaceFolderPath).toAbsolutePath().normalize();
		if (Files.exists(workspaceFolder) && !isEmptyDirectory(workspaceFolder))
			diagnostics.add("WORKSPACE_FOLDER_NOT_EMPTY");

		VersionTrackCatalog.CapabilityDecision decision = catalog.decision(generatorId);
		if (catalog.retired(generatorId))
			diagnostics.add("GENERATOR_RETIRED");
		else if (!isPackGenerator(generatorId) && !decision.generatable()
				&& !(selectedPreview && catalog.requiresPreview(generatorId) && catalog.findRegistration(generatorId)
				.map(entry -> !(entry.profile() instanceof VersionTrackCatalog.PendingProfile)).orElse(false)))
			diagnostics.add("UNSUPPORTED_GENERATOR");
		else if (generatorConfiguration(generatorId) == null)
			diagnostics.add("GENERATOR_NOT_INSTALLED");
		if (diagnostics.isEmpty() && selectedPreview && catalog.requiresPreview(generatorId)) {
			try {
				int release = catalog.findGenerator(generatorId).orElseThrow().javaRelease();
				Path javaHome = BundledJdkLocator.locate(distributionRoot, release);
				java.util.Properties metadata = new java.util.Properties();
				try (var input = Files.newInputStream(javaHome.resolve("release"))) { metadata.load(input); }
				String version = metadata.getProperty("JAVA_VERSION", "").replace("\"", "");
				if (Runtime.Version.parse(version).feature() != release)
					diagnostics.add("PREVIEW_WORKSPACE_JAVA_UNSUPPORTED");
			} catch (IOException | IllegalArgumentException | IllegalStateException exception) {
				diagnostics.add("BUNDLED_JDK_MISSING");
			}
		}

		return List.copyOf(diagnostics);
	}

	private static CreationResult failedCreation(String generatorId, Path workspaceFolder,
			boolean preserveWorkspaceFolder, String diagnostic, Throwable failure) {
		List<String> diagnostics = new ArrayList<>();
		diagnostics.add(diagnostic);
		try {
			cleanupPartialWorkspace(workspaceFolder, preserveWorkspaceFolder);
		} catch (IOException exception) {
			diagnostics.add("WORKSPACE_CLEANUP_FAILED");
		}
		return new CreationResult(false, null, generatorId, List.copyOf(diagnostics), failureDetail(failure));
	}

	static String failureDetail(Throwable failure) {
		StringBuilder details = new StringBuilder();
		var seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Throwable, Boolean>());
		for (Throwable current = failure; current != null && seen.add(current) && seen.size() <= 8; current = current.getCause()) {
			if (current.getMessage() == null || current.getMessage().isBlank()) continue;
			if (!details.isEmpty()) details.append("\nCaused by: ");
			details.append(current.getMessage());
		}
		String safe = dev.copperbench.automation.audit.SensitiveDataRedactor.redact(details.toString())
				.replaceAll("(?i)(https?://)[^\\s/@]+:[^\\s/@]+@", "$1[REDACTED]@");
		return safe.length() > 4000 ? safe.substring(0, 4000) + "…" : safe;
	}

	static void cleanupPartialWorkspace(Path workspaceFolder, boolean preserveWorkspaceFolder)
			throws IOException {
		Path normalized = workspaceFolder.toAbsolutePath().normalize();
		if (!Files.exists(normalized)) return;
		try (var paths = Files.walk(normalized)) {
			for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
				if (preserveWorkspaceFolder && path.equals(normalized)) continue;
				// JGit creates read-only loose objects. Windows cannot delete those
				// files until the flag is cleared, even after history has been closed.
				if (RuntimePlatform.current().operatingSystem() == RuntimePlatform.OperatingSystem.WINDOWS
						&& Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
					var attributes = Files.getFileAttributeView(path, java.nio.file.attribute.DosFileAttributeView.class,
							java.nio.file.LinkOption.NOFOLLOW_LINKS);
					if (attributes != null && attributes.readAttributes().isReadOnly()) attributes.setReadOnly(false);
				}
				Files.deleteIfExists(path);
			}
		}
	}

	private void addResourcePackGenerator(Map<String, JsonObject> byId) {
		for (String generatorId : RESOURCE_PACK_GENERATOR_IDS) {
			GeneratorConfiguration configuration = generatorConfiguration(generatorId);
			String minecraftVersion = generatorId.substring(generatorId.indexOf('-') + 1);
			JsonObject item = new JsonObject();
			item.addProperty("generatorId", generatorId);
			item.addProperty("loader", "resource_pack");
			item.addProperty("minecraftVersion", minecraftVersion);
			item.addProperty("trackId", "resource_pack");
			item.addProperty("displayName", "Resource Pack " + minecraftVersion);
			item.addProperty("dynamic", false);
			item.addProperty("available", configuration != null);
			item.addProperty("workspaceGeneratorName",
					configuration == null ? generatorId : configuration.getGeneratorName());
			byId.put(generatorId, item);
		}
	}

	/**
	 * @param generatorId exact generator ID
	 * @return whether the ID is one of the bundled standalone resource-pack generators
	 */
	public static boolean isResourcePackGenerator(String generatorId) {
		return RESOURCE_PACK_GENERATOR_IDS.contains(generatorId);
	}

	/** Data packs are listed beside the version tracks: they have no loader, Java package or track status. */
	private void addDataPackGenerators(Map<String, JsonObject> byId) {
		for (String generatorId : DATA_PACK_GENERATOR_IDS) {
			GeneratorConfiguration configuration = generatorConfiguration(generatorId);
			String minecraftVersion = generatorId.substring(generatorId.indexOf('-') + 1);
			JsonObject item = new JsonObject();
			item.addProperty("generatorId", generatorId);
			item.addProperty("loader", "data_pack");
			item.addProperty("minecraftVersion", minecraftVersion);
			item.addProperty("trackId", "data_pack");
			item.addProperty("displayName", "Data Pack " + minecraftVersion);
			item.addProperty("dynamic", false);
			item.addProperty("available", configuration != null);
			item.addProperty("workspaceGeneratorName",
					configuration == null ? generatorId : configuration.getGeneratorName());
			byId.put(generatorId, item);
		}
	}

	/** @return whether the generator creates a standalone data pack instead of a Java mod */
	public static boolean isDataPackGenerator(String generatorId) {
		return DATA_PACK_GENERATOR_IDS.contains(generatorId);
	}

	/** Resource and data packs share the form rules that differ from Java mods: no package, no track decision. */
	private static boolean isPackGenerator(String generatorId) {
		return isResourcePackGenerator(generatorId) || isDataPackGenerator(generatorId);
	}

	private static void setupDataPackWorkspace(Workspace workspace, Path workspaceFolder) {
		if (!workspace.getGenerator().generateBase())
			throw new WorkspaceSkeletonSetupException();
		WorkspaceGeneratorSetup.completeSetup(workspace.getGenerator());
		workspace.getFileManager().saveWorkspaceDirectlyAndWait();
		// The data-pack task gateway refuses to build without this file, so creation must not report success without it.
		if (!Files.isRegularFile(workspaceFolder.resolve("src/main/pack.mcmeta")))
			throw new WorkspaceSkeletonSetupException();
	}

	private static void setupResourcePackWorkspace(Workspace workspace, Path workspaceFolder) {
		if (!workspace.getGenerator().generateBase())
			throw new WorkspaceSkeletonSetupException();
		WorkspaceGeneratorSetup.completeSetup(workspace.getGenerator());
		workspace.getGenerator().runResourceSetupTasks();
		if (!Files.isRegularFile(workspaceFolder.resolve("src/main/pack.mcmeta"))
				|| !Files.isRegularFile(workspaceFolder.resolve("src/main/pack.png")))
			throw new WorkspaceSkeletonSetupException();
	}

	/**
	 * Copies the archive into the generated skeleton and runs the data pack content check over the result, so the
	 * summary names what the game would not load (for example 1.20 folder names imported into a 1.21 workspace).
	 */
	private static JsonObject importDataPack(Path archive, DataPackArchive.Inspection inspection, Path workspaceFolder,
			String generatorId, String modId) {
		Path source = workspaceFolder.resolve("src/main");
		try {
			int files = DataPackArchive.extract(archive, inspection, source);
			JsonObject imported = inspection.toJson();
			imported.addProperty("importedFiles", files);
			imported.addProperty("formatSupported", inspection.supports(generatorId));
			JsonArray issues = new JsonArray();
			String namespace = modId.matches("[a-z][a-z0-9_]{1,63}") ? modId : null;
			for (var issue : dev.copperbench.generator.datapack.DataPackContentValidator.validate(source, generatorId,
					namespace, line -> { })) {
				JsonObject item = new JsonObject();
				item.addProperty("code", issue.code());
				item.addProperty("path", issue.path());
				item.addProperty("message", issue.message());
				issues.add(item);
			}
			imported.add("contentIssues", issues);
			return imported;
		} catch (DataPackArchive.ArchiveException exception) {
			throw new ImportFailure(exception);
		} catch (IOException exception) {
			throw new ImportFailure(new DataPackArchive.ArchiveException("IMPORT_ARCHIVE_UNREADABLE",
					"The imported files could not be checked.", exception));
		}
	}

	private static final class ImportFailure extends RuntimeException {
		private static final long serialVersionUID = 1L;
		private final DataPackArchive.ArchiveException archive;

		private ImportFailure(DataPackArchive.ArchiveException archive) {
			super(archive);
			this.archive = archive;
		}
	}

	private static final class WorkspaceSkeletonSetupException extends RuntimeException {
		private static final long serialVersionUID = 1L;

		private WorkspaceSkeletonSetupException() {
		}

		private WorkspaceSkeletonSetupException(Throwable cause) {
			super(cause);
		}
	}

	private List<String> validate(String generatorId, String modName, String modId, String packageName,
			String workspaceFolderPath) {
		List<String> diagnostics = new ArrayList<>();
		if (!isPackGenerator(generatorId) && !catalog.firstPartyGenerator(generatorId))
			diagnostics.add("UNSUPPORTED_GENERATOR");
		if (!MOD_NAME.matcher(modName).matches())
			diagnostics.add("MOD_NAME_INVALID");
		if (!MOD_ID.matcher(modId).matches())
			diagnostics.add("MOD_ID_INVALID");
		if (!isPackGenerator(generatorId) && (packageName == null || !PACKAGE_NAME.matcher(packageName).matches()))
			diagnostics.add("PACKAGE_NAME_INVALID");
		if (workspaceFolderPath == null || workspaceFolderPath.isBlank())
			diagnostics.add("WORKSPACE_FOLDER_REQUIRED");
		else {
			Path folder = Path.of(workspaceFolderPath).toAbsolutePath().normalize();
			if (!Path.of(workspaceFolderPath).isAbsolute() || folder.getParent() == null)
				diagnostics.add("WORKSPACE_FOLDER_OUTSIDE_ROOT");
			else {
				try { dev.copperbench.generator.WorkspaceExecutionSnapshot.rejectLinks(folder); }
				catch (IOException exception) { diagnostics.add("WORKSPACE_FOLDER_OUTSIDE_ROOT"); }
			}
		}
		return List.copyOf(diagnostics);
	}

	private static boolean isEmptyDirectory(Path folder) {
		try (var children = Files.list(folder)) {
			return children.findAny().isEmpty();
		} catch (IOException exception) {
			return false;
		}
	}

	@Nullable private static GeneratorConfiguration generatorConfiguration(String generatorId) {
		GeneratorConfiguration configuration = Generator.GENERATOR_CACHE.get(generatorId);
		return configuration == null ? null : configuration;
	}

	/** Projection used by the list_new_workspace_generators query. */
	public JsonObject toProjection() {
		JsonObject projection = new JsonObject();
		projection.addProperty("schemaVersion", "1.0");
		JsonArray items = new JsonArray();
		listGenerators().forEach(items::add);
		projection.add("generators", items);
		projection.addProperty("suggestedWorkspaceFoldersRoot",
				WorkspaceFolderManager.getSuggestedWorkspaceFoldersRoot().getAbsolutePath());
		return projection;
	}
}
