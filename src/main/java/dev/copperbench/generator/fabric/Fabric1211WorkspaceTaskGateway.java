/*
 * Copyright (C) 2026 Copperbench contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package dev.copperbench.generator.fabric;

import com.google.gson.JsonObject;
import dev.copperbench.core.application.WorkspaceTaskGateway;
import dev.copperbench.core.contract.UiCore.Operation;
import dev.copperbench.core.workspace.RevisionedWorkspaceStore;
import dev.copperbench.generator.BundledJdkLocator;
import dev.copperbench.generator.GradleProcessRunner;
import dev.copperbench.generator.GradleWorkspaceBackend;
import dev.copperbench.generator.GradleWorkspaceTaskGateway;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Fabric 1.21.1 adapter for the shared Gradle workspace task gateway. */
public final class Fabric1211WorkspaceTaskGateway implements WorkspaceTaskGateway, AutoCloseable {
	@Override public void setGenerationPreparation(GenerationPreparation preparation) {
		delegate.setGenerationPreparation(preparation);
	}

	private final GradleWorkspaceTaskGateway delegate;
	private final Function<UUID, Path> workspaceRoots;
	private final Path distributionRoot;
	private final Fabric1211Generator.Profile profile;

	public Fabric1211WorkspaceTaskGateway(RevisionedWorkspaceStore store, Function<UUID, Path> workspaceRoots,
			Path distributionRoot, Clock clock, Supplier<UUID> ids) {
		this(store, workspaceRoots, distributionRoot, clock, ids, Fabric1211Generator.Profile.FABRIC_1211);
	}

	public Fabric1211WorkspaceTaskGateway(RevisionedWorkspaceStore store, Function<UUID, Path> workspaceRoots,
			Path distributionRoot, Clock clock, Supplier<UUID> ids, Fabric1211Generator.Profile profile) {
		this(store, workspaceRoots, distributionRoot, clock, ids, profile, productProcesses(distributionRoot, profile));
	}

	private static Fabric1211ProcessRunner productProcesses(Path root, Fabric1211Generator.Profile profile) {
		var runner = Fabric1211ProcessRunner.system(profile.readyMarker(), root,
				() -> BundledJdkLocator.locate(root, profile.javaRelease()));
		if (!profile.equals(Fabric1211Generator.Profile.FABRIC_1211)) return runner;
		return (workspace, args, timeout, output) -> runner.run(workspace, headlessBuildArgs(args), timeout, output);
	}

	/** Arguments for a command-line build of a remapped Fabric project. */
	public static List<String> headlessBuildArgs(List<String> args) {
		// Loom 1.17.19 skips dependency *sources* download/remapping in CI mode. The binary remap,
		// project sources JAR and tests still run. Do not set CI globally or change the IDE project.
		String task = args.size() == 1 ? args.getFirst().substring(args.getFirst().lastIndexOf(':') + 1) : "";
		if (args.size() == 1 && (task.equals("build") || task.equals("runGameTest")))
			return List.of("-Dfabric.loom.ci=true", args.getFirst());
		return args;
	}

	public Fabric1211WorkspaceTaskGateway(RevisionedWorkspaceStore store, Function<UUID, Path> workspaceRoots,
			Path distributionRoot, Clock clock, Supplier<UUID> ids, Fabric1211ProcessRunner processes) {
		this(store, workspaceRoots, distributionRoot, clock, ids, Fabric1211Generator.Profile.FABRIC_1211, processes);
	}

	public Fabric1211WorkspaceTaskGateway(RevisionedWorkspaceStore store, Function<UUID, Path> workspaceRoots,
			Path distributionRoot, Clock clock, Supplier<UUID> ids, Fabric1211Generator.Profile profile,
			Fabric1211ProcessRunner processes) {
		this.workspaceRoots = workspaceRoots;
		this.distributionRoot = distributionRoot.toAbsolutePath().normalize();
		this.profile = profile;
		Fabric1211Generator generator = new Fabric1211Generator(distributionRoot, profile);
		GradleWorkspaceBackend backend = new GradleWorkspaceBackend() {
			@Override public String displayName() {
				return "Fabric " + profile.minecraftVersion();
			}

			@Override public String diagnosticPrefix() {
				return "FABRIC";
			}

			@Override public JsonObject gameTestEnvironment() { return generator.gameTestEnvironment(); }

			@Override public void prepareServerRun(Path targetRoot) throws Exception {
				if (!profile.equals(Fabric1211Generator.Profile.FABRIC_263)) return;
				// This preview qualifies a local dedicated test server in a fresh isolated task directory.
				Path properties = serverRunDirectory(targetRoot).resolve("server.properties");
				java.nio.file.Files.createDirectories(properties.getParent());
				java.nio.file.Files.writeString(properties, "server-ip=127.0.0.1\nserver-port=0\n"
						+ "view-distance=2\nsimulation-distance=2\nmax-players=1\n", java.nio.charset.StandardCharsets.UTF_8);
			}

			@Override public List<String> archiveTaskNames() {
				return profile.unobfuscated() ? List.of("jar") : List.of("remapJar", "jar");
			}

			@Override public List<ValidationIssue> validate(dev.copperbench.core.workspace.WorkspaceState workspace) {
				return generator.validate(workspace).stream().map(issue -> new ValidationIssue(issue.code(),
						issue.message(), issue.path(), issue.elementId(), issue.repairValue())).toList();
			}

			@Override public GenerationResult generate(Path targetRoot,
					dev.copperbench.core.workspace.WorkspaceState workspace) throws Exception {
				var result = generator.generate(targetRoot, workspace);
				return new GenerationResult(result.generatorId(), result.modId(), result.generatedPaths(), result.sourceElementOwners());
			}
		};
		GradleProcessRunner processAdapter = (root, arguments, timeout, output) -> {
			var result = processes.run(root, arguments, timeout, output);
			return new GradleProcessRunner.ProcessResult(result.exitCode(), result.readinessMarkerSeen(),
					result.runtimeFailureCode());
		};
		this.delegate = new GradleWorkspaceTaskGateway(store, workspaceRoots, backend, clock, ids, processAdapter);
	}

	@Override public JsonObject start(UUID workspaceId, Operation operation, JsonObject payload) {
		return delegate.start(workspaceId, operation, payload);
	}

	@Override public Optional<JsonObject> find(UUID workspaceId, UUID taskId) {
		return delegate.find(workspaceId, taskId);
	}

	@Override public List<JsonObject> active(UUID workspaceId) {
		return delegate.active(workspaceId);
	}
	@Override public List<JsonObject> recent(UUID workspaceId) { return delegate.recent(workspaceId); }

	@Override public Optional<JsonObject> cancel(UUID workspaceId, UUID taskId) {
		return delegate.cancel(workspaceId, taskId);
	}

	@Override public AutoCloseable subscribeTaskEvents(Consumer<TaskEvent> listener) {
		return delegate.subscribeTaskEvents(listener);
	}

	@Override public List<JsonObject> logs(UUID workspaceId, UUID taskId) {
		return delegate.logs(workspaceId, taskId);
	}

	@Override public List<JsonObject> diagnostics(UUID workspaceId, UUID taskId) {
		return delegate.diagnostics(workspaceId, taskId);
	}

	@Override public JsonObject environment(UUID workspaceId) {
		return dev.copperbench.generator.WorkspaceExecutionEnvironment.fabric(
				workspaceRoots.apply(workspaceId), distributionRoot, profile);
	}

	@Override public Optional<JsonObject> sourcePreview(UUID workspaceId, UUID taskId, String sourcePath) {
		return delegate.sourcePreview(workspaceId, taskId, sourcePath);
	}

	@Override public Optional<JsonObject> previewDatagen(UUID workspaceId, UUID taskId) {
		return delegate.previewDatagen(workspaceId, taskId);
	}

	@Override public JsonObject publishDatagen(UUID workspaceId, UUID taskId, JsonObject payload) {
		return delegate.publishDatagen(workspaceId, taskId, payload);
	}

	@Override public void completeDatagenPublish(UUID workspaceId, UUID taskId) {
		delegate.completeDatagenPublish(workspaceId, taskId);
	}

	@Override public void rollbackDatagenPublish(UUID workspaceId, UUID taskId) {
		delegate.rollbackDatagenPublish(workspaceId, taskId);
	}

	@Override public void close() {
		delegate.close();
	}
}
