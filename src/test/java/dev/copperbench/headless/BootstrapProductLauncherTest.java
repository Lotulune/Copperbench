/*
 * Copyright (C) 2026 Copperbench contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package dev.copperbench.headless;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.copperbench.core.workspace.WorkspaceCreationService;
import dev.copperbench.testing.McreatorTestRuntime;
import net.mcreator.workspace.Workspace;
import net.mcreator.workspace.WorkspaceFolderManager;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BootstrapProductLauncherTest {

	@Test void scopedTaskAuthorityCreatesOutsideSuggestedRootWithoutAnotherPromptAndRejectsReuseAfterRevocation(
			@org.junit.jupiter.api.io.TempDir Path temporary) throws Exception {
		Path scope = temporary.resolve("task");
		var authority = new dev.copperbench.automation.security.TaskAuthorizationStore(temporary.resolve("private"), java.time.Clock.systemUTC());
		String id = authority.issue(dev.copperbench.core.contract.UiCore.Actor.UI, true, "Mod trial", scope,
				java.util.List.of("create"), 3600, false).get("id").getAsString();
		Path target = scope.resolve("first");
		String[] args = { "create-workspace", "--generator-id", "resourcepack-1.21.1", "--mod-name", "Delegated Trial",
				"--mod-id", "delegated_trial", "--workspace-folder", target.toString(), "--task-authorization", id, "--no-prompt", "true" };
		StringWriter output = new StringWriter();
		assertEquals(HeadlessExitCode.SUCCESS.code(), BootstrapProductLauncher.run(args, new PrintWriter(output, true),
				new WorkspaceCreationService(), request -> { throw new AssertionError("A valid task grant must not request another prompt"); }, authority), output.toString());
		assertTrue(Files.isRegularFile(target.resolve("delegated_trial.mcreator")));
		authority.revoke(id, scope);
		args[8] = scope.resolve("second").toString(); output = new StringWriter();
		assertEquals(HeadlessExitCode.PERMISSION_DENIED.code(), BootstrapProductLauncher.run(args, new PrintWriter(output, true),
				new WorkspaceCreationService(), request -> { throw new AssertionError("Revoked grants must fail closed"); }, authority));
		assertTrue(output.toString().contains("TASK_AUTHORIZATION_REVOKED"));
		assertFalse(Files.exists(scope.resolve("second")));
	}

	@Test void taskAuthorityImportsOnlyADataPackZipInsideItsRoot(@org.junit.jupiter.api.io.TempDir Path temporary) throws Exception {
		Path scope = temporary.resolve("task");
		var authority = new dev.copperbench.automation.security.TaskAuthorizationStore(temporary.resolve("private"), java.time.Clock.systemUTC());
		String id = authority.issue(dev.copperbench.core.contract.UiCore.Actor.UI, true, "Pack import", scope,
				java.util.List.of("create"), 3600, false).get("id").getAsString();
		Path outside = dataPackZip(temporary.resolve("outside.zip"));
		Path inside = dataPackZip(Files.createDirectories(scope.resolve("downloads")).resolve("ember.zip"));
		String[] args = { "create-workspace", "--generator-id", "datapack-1.21.1", "--mod-name", "Ember", "--mod-id", "ember",
				"--workspace-folder", scope.resolve("ember").toString(), "--import-archive", outside.toString(),
				"--task-authorization", id, "--no-prompt", "true" };
		StringWriter output = new StringWriter();
		assertEquals(HeadlessExitCode.PERMISSION_DENIED.code(), BootstrapProductLauncher.run(args, new PrintWriter(output, true),
				new WorkspaceCreationService(), request -> { throw new AssertionError("no prompt"); }, authority), output.toString());
		assertTrue(output.toString().contains("TASK_AUTHORIZATION_SCOPE_MISMATCH"), output.toString());
		assertFalse(Files.exists(scope.resolve("ember")));

		args[10] = inside.toString();
		output = new StringWriter();
		assertEquals(HeadlessExitCode.SUCCESS.code(), BootstrapProductLauncher.run(args, new PrintWriter(output, true),
				new WorkspaceCreationService(), request -> { throw new AssertionError("no prompt"); }, authority), output.toString());
		JsonObject imported = JsonParser.parseString(output.toString()).getAsJsonObject().getAsJsonObject("data").getAsJsonObject("imported");
		assertEquals(1, imported.get("importedFiles").getAsInt(), imported.toString());
		assertEquals("say imported\n", Files.readString(scope.resolve("ember/src/main/data/ember/function/start.mcfunction")));
	}

	@Test void unattendedCreationNeedsNoPromptInsideAnAllowedDirectoryOnly(@org.junit.jupiter.api.io.TempDir Path temporary)
			throws Exception {
		Path allowed = temporary.resolve("ci");
		var authority = new dev.copperbench.automation.security.TaskAuthorizationStore(temporary.resolve("private"), java.time.Clock.systemUTC());
		authority.allowUnattendedCreate(allowed, "Weekly trial");
		String[] args = { "create-workspace", "--generator-id", "resourcepack-1.21.1", "--mod-name", "Unattended Trial",
				"--mod-id", "unattended_trial", "--workspace-folder", allowed.resolve("trial").toString(), "--no-prompt", "true" };
		StringWriter output = new StringWriter();
		assertEquals(HeadlessExitCode.SUCCESS.code(), BootstrapProductLauncher.run(args, new PrintWriter(output, true),
				new WorkspaceCreationService(), request -> { throw new AssertionError("An allowed directory needs no prompt"); },
				authority), output.toString());
		JsonObject approval = JsonParser.parseString(output.toString()).getAsJsonObject().getAsJsonObject("data")
				.getAsJsonObject("approval");
		assertEquals("unattended_create", approval.get("source").getAsString());
		assertEquals("Weekly trial", approval.get("label").getAsString());
		assertTrue(Files.isRegularFile(allowed.resolve("trial/unattended_trial.mcreator")));

		args[8] = temporary.resolve("outside").toString();
		output = new StringWriter();
		assertEquals(HeadlessExitCode.PERMISSION_DENIED.code(), BootstrapProductLauncher.run(args, new PrintWriter(output, true),
				new WorkspaceCreationService(), request -> { throw new AssertionError("--no-prompt must not open a dialog"); },
				authority), output.toString());
		JsonObject denied = JsonParser.parseString(output.toString()).getAsJsonObject();
		assertEquals("USER_APPROVAL_REQUIRED", denied.get("code").getAsString());
		assertEquals("UNATTENDED_CREATE_SCOPE_MISMATCH", denied.getAsJsonObject("denial").get("unattendedCreate").getAsString());
		assertFalse(Files.exists(temporary.resolve("outside")));
	}

	private static Path dataPackZip(Path file) throws IOException {
		try (var zip = new java.util.zip.ZipOutputStream(Files.newOutputStream(file))) {
			zip.putNextEntry(new java.util.zip.ZipEntry("pack.mcmeta"));
			zip.write("{\"pack\":{\"pack_format\":48,\"description\":\"Ember\"}}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
			zip.putNextEntry(new java.util.zip.ZipEntry("data/ember/function/start.mcfunction"));
			zip.write("say imported\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
		}
		return file;
	}

	@BeforeAll static void initializeUpstreamRuntime() throws Exception {
		McreatorTestRuntime.ensureInitialized();
	}

	@Test void nonInteractiveCreationReturnsConcreteApprovalRequestWithoutShowingDialog(
			@org.junit.jupiter.api.io.TempDir Path temporary) throws Exception {
		Path target = temporary.resolve("unapproved");
		RunResult result = run(new String[]{"create-workspace", "--generator-id", "fabric-1.21.1",
				"--mod-name", "Fresh Agent Trial", "--mod-id", "fresh_agent_trial", "--workspace-folder", target.toString(),
				"--no-prompt", "true"}, _ -> { throw new AssertionError("Non-interactive calls must not open a dialog"); });
		assertEquals(HeadlessExitCode.PERMISSION_DENIED.code(), result.exitCode());
		assertEquals("USER_APPROVAL_REQUIRED", result.json().get("code").getAsString());
		assertEquals(target.toString(), result.json().getAsJsonObject("denial").get("workspaceFolder").getAsString());
		assertEquals("create", result.json().getAsJsonObject("denial").get("requiredCapability").getAsString());
		assertFalse(Files.exists(target));
	}

	@Test void ambiguousPromptOptionsAreRejected() {
		assertThrows(IllegalArgumentException.class, () -> BootstrapProductLauncher.parse(new String[]{
				"create-workspace", "--no-prompt", "maybe"}));
		assertThrows(IllegalArgumentException.class, () -> BootstrapProductLauncher.parse(new String[]{
				"create-workspace", "--no-prompt", "true", "--no-prompt", "false"}));
	}

	@Test void generatorDiscoveryWorksWithoutAnExistingWorkspace() {
		RunResult result = run(new String[] { "list-generators" }, request -> {
			throw new AssertionError("Discovery must never request workspace-creation approval");
		});

		assertEquals(HeadlessExitCode.SUCCESS.code(), result.exitCode());
		assertEquals("list_new_workspace_generators", result.json().get("operation").getAsString());
		assertEquals("succeeded", result.json().get("status").getAsString());
		assertEquals(java.util.Set.of("fabric-26.3", "neoforge-26.3", "fabric-26.2", "neoforge-26.2", "fabric-1.21.1", "neoforge-1.21.1",
				"fabric-1.20.1", "neoforge-1.20.1", "resourcepack-26.3.x", "resourcepack-1.21.1",
				"datapack-26.3.x", "datapack-26.1.x", "datapack-1.21.1", "datapack-1.20.1"),
				result.json().getAsJsonObject("data").getAsJsonArray("generators").asList().stream()
						.map(value -> value.getAsJsonObject().get("generatorId").getAsString())
						.collect(java.util.stream.Collectors.toSet()));
		assertTrue(result.json().getAsJsonObject("data").get("suggestedWorkspaceFoldersRoot").getAsString()
				.contains("MCreatorWorkspaces"));
	}

	@Test void invalidCreationIsRejectedBeforeTrustedApprovalPrompt() throws Exception {
		Path root = WorkspaceFolderManager.getSuggestedWorkspaceFoldersRoot().toPath().toAbsolutePath().normalize();
		Path workspaceFolder = root.resolve("stage14b-invalid-" + UUID.randomUUID());
		AtomicInteger prompts = new AtomicInteger();
		try {
			RunResult result = run(new String[] { "create-workspace", "--generator-id", "fabric-1.21.1",
					"--mod-name", "Cold Start", "--mod-id", "Invalid ID!", "--workspace-folder",
					workspaceFolder.toString() }, request -> {
				prompts.incrementAndGet();
				return true;
			});

			assertEquals(HeadlessExitCode.VALIDATION_FAILED.code(), result.exitCode());
			assertEquals("rejected", result.json().get("status").getAsString());
			assertTrue(result.json().getAsJsonArray("diagnostics").toString().contains("MOD_ID_INVALID"));
			assertEquals(0, prompts.get());
			assertFalse(Files.exists(workspaceFolder));
		} finally {
			deleteRecursively(workspaceFolder);
		}
	}

	@Test void bootstrapArgumentsDoNotOfferAnAgentSelfApprovalFlag() {
		assertThrows(IllegalArgumentException.class, () -> BootstrapProductLauncher.parse(new String[] {
				"create-workspace", "--generator-id", "fabric-1.21.1", "--mod-name", "Cold Start", "--mod-id",
				"cold_start", "--workspace-folder", "C:\\Users\\example\\MCreatorWorkspaces\\cold_start",
				"--approve", "true" }));
	}

	@Test void localApprovalCreatesARealWorkspaceAndReturnsTheNewMcreatorPath() throws Exception {
		Path root = WorkspaceFolderManager.getSuggestedWorkspaceFoldersRoot().toPath().toAbsolutePath().normalize();
		String modId = "stage14b_cold_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
		Path workspaceFolder = root.resolve(modId);
		AtomicBoolean prompted = new AtomicBoolean();
		try {
			RunResult result = run(new String[] { "create-workspace", "--generator-id", "fabric-1.21.1",
					"--mod-name", "Stage 14B Cold Start", "--mod-id", modId, "--workspace-folder",
					workspaceFolder.toString(), "--version", "1.0.0" }, request -> {
				prompted.set(true);
				assertEquals("fabric-1.21.1", request.generatorId());
				assertEquals(workspaceFolder.toString(), request.workspaceFolderPath());
				return true;
			});

			assertTrue(prompted.get());
			assertEquals(HeadlessExitCode.SUCCESS.code(), result.exitCode());
			assertEquals("create_workspace", result.json().get("operation").getAsString());
			assertEquals("committed", result.json().get("status").getAsString());
			Path workspaceFile = Path.of(result.json().getAsJsonObject("data").get("workspaceFile").getAsString());
			assertEquals(workspaceFolder.resolve(modId + ".mcreator").toAbsolutePath().normalize(),
					workspaceFile.toAbsolutePath().normalize());
			assertTrue(Files.isRegularFile(workspaceFile));
			try (Workspace workspace = Workspace.readFromFS(workspaceFile.toFile(), null)) {
				assertEquals("fabric-1.21.1", workspace.getWorkspaceSettings().getCurrentGenerator());
				assertEquals(modId, workspace.getWorkspaceSettings().getModID());
			}
		} finally {
			deleteRecursively(workspaceFolder);
		}
	}

	@Test void localApprovalCreatesResourcePackWorkspaceForGraphicalFixture() throws Exception {
		Path root = WorkspaceFolderManager.getSuggestedWorkspaceFoldersRoot().toPath().toAbsolutePath().normalize();
		String modId = "stage15_graphical_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
		Path workspaceFolder = root.resolve(modId);
		AtomicBoolean prompted = new AtomicBoolean();
		try {
			RunResult result = run(new String[] { "create-workspace", "--generator-id", "resourcepack-1.21.1",
					"--mod-name", "Stage15 Graphical Fixture", "--mod-id", modId, "--workspace-folder",
					workspaceFolder.toString(), "--version", "1.0.0" }, request -> {
				prompted.set(true);
				assertEquals("resourcepack-1.21.1", request.generatorId());
				assertEquals(workspaceFolder.toString(), request.workspaceFolderPath());
				return true;
			});

			assertTrue(prompted.get());
			assertEquals(HeadlessExitCode.SUCCESS.code(), result.exitCode());
			assertEquals("committed", result.json().get("status").getAsString());
			assertEquals("resourcepack-1.21.1",
					result.json().getAsJsonObject("data").get("generatorId").getAsString());
			Path workspaceFile = Path.of(result.json().getAsJsonObject("data").get("workspaceFile").getAsString());
			assertTrue(Files.isRegularFile(workspaceFile));
			assertEquals(workspaceFolder.resolve(modId + ".mcreator").toAbsolutePath().normalize(),
					workspaceFile.toAbsolutePath().normalize());
		} finally {
			deleteRecursively(workspaceFolder);
		}
	}

	@Test void decliningLocalApprovalLeavesTheTargetUntouched() throws Exception {
		Path root = WorkspaceFolderManager.getSuggestedWorkspaceFoldersRoot().toPath().toAbsolutePath().normalize();
		Path workspaceFolder = root.resolve("stage14b-denied-" + UUID.randomUUID());
		try {
			RunResult result = run(new String[] { "create-workspace", "--generator-id", "fabric-1.21.1",
					"--mod-name", "Stage 14B Denied", "--mod-id", "stage14b_denied", "--workspace-folder",
					workspaceFolder.toString() }, request -> false);

			assertEquals(HeadlessExitCode.PERMISSION_DENIED.code(), result.exitCode());
			assertEquals("rejected", result.json().get("status").getAsString());
			assertEquals("USER_APPROVAL_REQUIRED", result.json().get("code").getAsString());
			assertTrue(result.json().getAsJsonObject("denial").get("approvalRequired").getAsBoolean());
			assertFalse(Files.exists(workspaceFolder));
		} finally {
			deleteRecursively(workspaceFolder);
		}
	}

	private static RunResult run(String[] arguments, BootstrapProductLauncher.ApprovalPrompt approvalPrompt) {
		StringWriter buffer = new StringWriter();
		int exitCode = BootstrapProductLauncher.run(arguments, new PrintWriter(buffer, true),
				new WorkspaceCreationService(), approvalPrompt);
		String payload = buffer.toString().trim();
		assertEquals(1, payload.lines().count(), payload);
		return new RunResult(exitCode, JsonParser.parseString(payload).getAsJsonObject());
	}

	private static void deleteRecursively(Path root) throws IOException {
		if (!Files.exists(root)) return;
		try (var paths = Files.walk(root)) {
			try {
				paths.sorted(Comparator.reverseOrder()).forEach(path -> {
					try {
						Files.deleteIfExists(path);
					} catch (IOException exception) {
						throw new UncheckedIOException(exception);
					}
				});
			} catch (UncheckedIOException exception) {
				throw exception.getCause();
			}
		}
	}

	private record RunResult(int exitCode, JsonObject json) {
	}
}
