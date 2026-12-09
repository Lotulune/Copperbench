/*
 * Copyright (C) 2026 Copperbench contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package dev.copperbench.headless;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import dev.copperbench.ProductIdentity;
import dev.copperbench.core.workspace.WorkspaceCreationService;
import dev.copperbench.automation.security.TaskAuthorizationStore;
import dev.copperbench.core.contract.UiCore.Operation;

import javax.swing.JOptionPane;
import java.awt.GraphicsEnvironment;
import java.io.PrintWriter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Product-level cold-start entry point that does not require an existing
 * {@code .mcreator} file.
 *
 * <p>It intentionally remains separate from {@link HeadlessProductLauncher}:
 * the normal headless/MCP actors must not be able to manufacture protected
 * user-approval facts. Workspace creation from this entry point is allowed
 * only after a local Copperbench confirmation prompt succeeds.</p>
 */
public final class BootstrapProductLauncher {

	private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

	private BootstrapProductLauncher() {
	}

	@FunctionalInterface
	interface ApprovalPrompt {
		boolean approve(CreateRequest request);
	}

	/** @param importArchivePath an existing data pack ZIP the new data pack workspace starts from, or {@code null} */
	record CreateRequest(String generatorId, String modName, String modId, String packageName,
			String workspaceFolderPath, String version, String importArchivePath) {
		CreateRequest(String generatorId, String modName, String modId, String packageName, String workspaceFolderPath,
				String version) {
			this(generatorId, modName, modId, packageName, workspaceFolderPath, version, null);
		}
	}

	public static int run(String[] arguments, PrintWriter output) {
		if (arguments.length > 0 && List.of("authorize-task", "list-authorizations", "revoke-authorization",
				"allow-unattended-create", "revoke-unattended-create", "list-unattended-create").contains(arguments[0]))
			return TaskAuthorizationLauncher.run(arguments, output);
		return run(arguments, output, new WorkspaceCreationService(), BootstrapProductLauncher::confirmLocally);
	}

	static int run(String[] arguments, PrintWriter output, WorkspaceCreationService service,
			ApprovalPrompt approvalPrompt) {
		return run(arguments, output, service, approvalPrompt, TaskAuthorizationStore.productDefault(java.time.Clock.systemUTC()));
	}

	static int run(String[] arguments, PrintWriter output, WorkspaceCreationService service,
			ApprovalPrompt approvalPrompt, TaskAuthorizationStore authorizations) {
		Objects.requireNonNull(output);
		Objects.requireNonNull(service);
		Objects.requireNonNull(approvalPrompt);
		try {
			Invocation invocation = parse(arguments);
			HeadlessRuntimeBootstrap.ensureInitialized();
			return switch (invocation.command()) {
				case "help" -> help(output);
				case "list-generators" -> listGenerators(output, service);
				case "create-workspace" -> createWorkspace(output, service, approvalPrompt, invocation.options(), authorizations);
				default -> throw new IllegalArgumentException("Unknown bootstrap command: " + invocation.command());
			};
		} catch (IllegalArgumentException exception) {
			return fail(output, HeadlessExitCode.INVALID_ARGUMENTS, "HEADLESS_INVALID_ARGUMENTS",
					exception.getMessage());
		} catch (Exception | LinkageError exception) {
			return fail(output, HeadlessExitCode.INTERNAL_ERROR, "BOOTSTRAP_PRODUCT_START_FAILED",
					exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage());
		}
	}

	private static int help(PrintWriter output) {
		JsonObject response = envelope("bootstrap_help", "completed", HeadlessExitCode.SUCCESS);
		JsonObject data = new JsonObject();
		JsonArray commands = new JsonArray();
		commands.add("list-generators");
		commands.add("create-workspace");
		commands.add("authorize-task");
		commands.add("list-authorizations");
		commands.add("revoke-authorization");
		commands.add("allow-unattended-create");
		commands.add("revoke-unattended-create");
		commands.add("list-unattended-create");
		data.add("commands", commands);
		data.addProperty("createUsage",
				"bootstrap create-workspace --generator-id <id> --mod-name <name> --mod-id <id> "
						+ "--workspace-folder <path> [--package-name <package>] [--version <version>] [--import-archive <data-pack.zip>]"
						+ " [--task-authorization <id>] [--no-prompt true]");
		data.addProperty("importUsage", "--import-archive starts a data pack workspace (datapack-* generator) from an existing"
				+ " data pack ZIP: its data/ tree and pack.png are copied, and data.imported reports skipped entries, dropped"
				+ " pack.mcmeta fields and the content check.");
		data.addProperty("approval", "Use a local UI confirmation or a user-issued task authorization covering the target directory.");
		data.addProperty("nonInteractive", "External agents should pass --no-prompt true: missing authorization returns USER_APPROVAL_REQUIRED without opening a dialog.");
		data.addProperty("authorizationUsage", "bootstrap authorize-task --root <absolute-directory> --label <task> [--capabilities create,edit,build,test,run_client] [--ttl-seconds 7200]");
		data.addProperty("unattendedCreateUsage", "Test and CI machines only: bootstrap allow-unattended-create --root <absolute-directory> --label <text>"
				+ " lets create-workspace create workspaces under that directory without a prompt or task authorization, until"
				+ " bootstrap revoke-unattended-create --root <absolute-directory>. It covers creation only.");
		response.add("data", data);
		write(output, response);
		return HeadlessExitCode.SUCCESS.code();
	}

	private static int listGenerators(PrintWriter output, WorkspaceCreationService service) {
		JsonObject response = envelope("list_new_workspace_generators", "succeeded", HeadlessExitCode.SUCCESS);
		response.add("data", service.toProjection());
		write(output, response);
		return HeadlessExitCode.SUCCESS.code();
	}

	private static int createWorkspace(PrintWriter output, WorkspaceCreationService service,
			ApprovalPrompt approvalPrompt, Map<String, String> options, TaskAuthorizationStore authorizations) {
		String generatorId = required(options, "--generator-id");
		String modName = required(options, "--mod-name");
		String modId = required(options, "--mod-id");
		String workspaceFolder = required(options, "--workspace-folder");
		String packageName = options.get("--package-name");
		if (packageName == null || packageName.isBlank())
			packageName = WorkspaceCreationService.isResourcePackGenerator(generatorId)
					|| WorkspaceCreationService.isDataPackGenerator(generatorId) ? null
					: "net.mcreator." + modId.replaceAll("[^a-z0-9_]", "");
		String version = options.getOrDefault("--version", "1.0.0");
		java.nio.file.Path importArchive = options.containsKey("--import-archive")
				? java.nio.file.Path.of(options.get("--import-archive")).toAbsolutePath().normalize() : null;
		CreateRequest request = new CreateRequest(generatorId, modName, modId, packageName, workspaceFolder, version,
				importArchive == null ? null : importArchive.toString());

		List<String> diagnostics = service.validateCreation(request.generatorId(), request.modName(), request.modId(),
				request.packageName(), request.workspaceFolderPath(), false, importArchive);
		if (!diagnostics.isEmpty())
			return serviceFailure(output, diagnostics, HeadlessExitCode.VALIDATION_FAILED);

		boolean approved;
		JsonObject approval = new JsonObject();
		TaskAuthorizationStore.UnattendedCreate unattended = null;
		if (!options.containsKey("--task-authorization")) {
			unattended = authorizations.unattendedCreate(java.nio.file.Path.of(workspaceFolder).toAbsolutePath());
			// An imported ZIP must come from an allowed directory too, as with a task authorization.
			if (unattended.allowed() && importArchive != null) {
				var archive = authorizations.unattendedCreate(importArchive.getParent());
				if (!archive.allowed()) unattended = archive;
			}
		}
		if (unattended != null && unattended.allowed()) {
			approved = true;
			approval.addProperty("source", "unattended_create");
			approval.addProperty("root", unattended.root());
			approval.addProperty("label", unattended.label());
			approval.addProperty("policyFile", unattended.policyFile().toString());
		} else if (options.containsKey("--task-authorization")) {
			var decision = authorizations.authorize(
					options.get("--task-authorization"), java.nio.file.Path.of(workspaceFolder), Operation.CREATE_WORKSPACE);
			// A task's authority covers one root, so it may import only a ZIP inside that root.
			if (decision.allowed() && importArchive != null)
				decision = authorizations.authorize(options.get("--task-authorization"), importArchive.getParent(), Operation.CREATE_WORKSPACE);
			if (!decision.allowed()) return fail(output, HeadlessExitCode.PERMISSION_DENIED, decision.code(),
					"Task authority does not allow creating this workspace. Review the root, lifetime and create capability.");
			approved = true;
			approval.addProperty("source", "task_authorization");
			approval.addProperty("authorizationId", options.get("--task-authorization"));
		} else if (Boolean.parseBoolean(options.getOrDefault("--no-prompt", "false"))) {
			approved = false;
		} else {
			if (!GraphicsEnvironment.isHeadless())
				new PrintWriter(new java.io.FileOutputStream(java.io.FileDescriptor.err), true)
						.println("Copperbench 正在等待创建工作区的本机确认：" + workspaceFolder);
			approved = approvalPrompt.approve(request);
			if (approved) approval.addProperty("source", "local_confirmation");
		}
		if (!approved) {
			JsonObject response = envelope("create_workspace", "rejected", HeadlessExitCode.PERMISSION_DENIED);
			response.addProperty("code", "USER_APPROVAL_REQUIRED");
			response.add("diagnostics", diagnostics("USER_APPROVAL_REQUIRED",
					"Creating a workspace is a protected operation and requires local user confirmation."));
			JsonObject denial = new JsonObject();
			denial.addProperty("approvalRequired", true);
			denial.addProperty("protectedOperation", true);
			denial.addProperty("workspaceFolder", workspaceFolder);
			denial.addProperty("modName", modName);
			denial.addProperty("generatorId", generatorId);
			denial.addProperty("requiredCapability", "create");
			denial.addProperty("nextAction", "Ask the local user to grant this task in AI and MCP > Task authorization, then retry with --task-authorization <id>.");
			if (unattended != null) {
				denial.addProperty("unattendedCreate", unattended.code());
				denial.addProperty("unattendedCreateSetup", "On a test or CI machine, the local user can allow unattended creation under a directory with: "
						+ "bootstrap allow-unattended-create --root <absolute-directory> --label <text>.");
			}
			response.add("denial", denial);
			write(output, response);
			return HeadlessExitCode.PERMISSION_DENIED.code();
		}

		WorkspaceCreationService.CreationResult result = service.create(request.generatorId(), request.modName(),
				request.modId(), request.packageName(), request.workspaceFolderPath(), request.version(), false, importArchive);
		if (!result.complete()) {
			boolean validationFailure = result.diagnostics().stream().allMatch(BootstrapProductLauncher::validationCode);
			return serviceFailure(output, result.diagnostics(),
					validationFailure ? HeadlessExitCode.VALIDATION_FAILED : HeadlessExitCode.INTERNAL_ERROR, result.detail());
		}

		JsonObject response = envelope("create_workspace", "committed", HeadlessExitCode.SUCCESS);
		JsonObject data = new JsonObject();
		data.addProperty("workspaceFile", result.workspaceFile());
		data.addProperty("generatorId", result.generatorId());
		data.addProperty("modId", request.modId());
		data.add("approval", approval);
		if (result.imported() != null) data.add("imported", result.imported());
		response.add("data", data);
		write(output, response);
		return HeadlessExitCode.SUCCESS.code();
	}

	private static boolean confirmLocally(CreateRequest request) {
		if (GraphicsEnvironment.isHeadless())
			return false;
		String message = "<html><b>是否允许 Copperbench 创建此工作区？</b><br><br>"
				+ "生成器（Generator）：" + escapeHtml(request.generatorId()) + "<br>"
				+ "模组（Mod）：" + escapeHtml(request.modName()) + " (" + escapeHtml(request.modId()) + ")<br>"
				+ "文件夹（Folder）：" + escapeHtml(request.workspaceFolderPath()) + "<br>"
				+ (request.importArchivePath() == null ? "" : "导入数据包（Import）：" + escapeHtml(request.importArchivePath()) + "<br>")
				+ "<br>"
				+ "外部工具可能正在等待此次确认。确认后将在上述位置创建工作区文件。</html>";
        return LocalApprovalWindow.confirm(ProductIdentity.NAME + " 工作区创建确认", message);
	}

	private static String escapeHtml(String value) {
		return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	static Invocation parse(String[] arguments) {
		if (arguments == null || arguments.length == 0)
			throw new IllegalArgumentException("Usage: bootstrap <help|list-generators|create-workspace> [options]");
		String command = arguments[0];
		if ("--help".equals(command)) command = "help";
		if (!List.of("help", "list-generators", "create-workspace").contains(command))
			throw new IllegalArgumentException("Unknown bootstrap command: " + command);
		if (("help".equals(command) || "list-generators".equals(command)) && arguments.length != 1)
			throw new IllegalArgumentException(command + " does not accept options");

		Map<String, String> options = new LinkedHashMap<>();
		for (int index = 1; index < arguments.length; index += 2) {
			if (index + 1 >= arguments.length || !arguments[index].startsWith("--"))
				throw new IllegalArgumentException("Options must use --name value pairs");
			String option = arguments[index];
			if (!List.of("--generator-id", "--mod-name", "--mod-id", "--package-name", "--workspace-folder",
					"--version", "--import-archive", "--task-authorization", "--no-prompt").contains(option))
				throw new IllegalArgumentException("Unknown option: " + option);
			if (options.put(option, arguments[index + 1]) != null)
				throw new IllegalArgumentException("Duplicate option: " + option);
		}
		if (options.containsKey("--no-prompt") && !List.of("true", "false").contains(options.get("--no-prompt")))
			throw new IllegalArgumentException("--no-prompt must be true or false");
		return new Invocation(command, Map.copyOf(options));
	}

	private static String required(Map<String, String> options, String name) {
		String value = options.get(name);
		if (value == null || value.isBlank())
			throw new IllegalArgumentException("create-workspace requires " + name);
		return value;
	}

	private static int serviceFailure(PrintWriter output, List<String> codes, HeadlessExitCode exitCode) {
		return serviceFailure(output, codes, exitCode, null);
	}

	private static int serviceFailure(PrintWriter output, List<String> codes, HeadlessExitCode exitCode, String detail) {
		JsonObject response = envelope("create_workspace", "rejected", exitCode);
		if (!codes.isEmpty()) response.addProperty("code", codes.getFirst());
		JsonArray diagnostics = new JsonArray();
		for (String code : codes) diagnostics.add(diagnostic(code, message(code)));
		response.add("diagnostics", diagnostics);
		if (detail != null && !detail.isBlank()) response.addProperty("detail", detail);
		write(output, response);
		return exitCode.code();
	}

	private static boolean validationCode(String code) {
		return switch (code) {
			case "UNSUPPORTED_GENERATOR", "GENERATOR_RETIRED", "GENERATOR_NOT_INSTALLED", "MOD_NAME_INVALID", "MOD_ID_INVALID",
					"PACKAGE_NAME_INVALID", "WORKSPACE_FOLDER_REQUIRED", "WORKSPACE_FOLDER_OUTSIDE_ROOT",
					"WORKSPACE_FOLDER_NOT_EMPTY", "IMPORT_REQUIRES_DATA_PACK", "IMPORT_ARCHIVE_UNREADABLE",
					"IMPORT_ARCHIVE_NOT_DATA_PACK", "IMPORT_ARCHIVE_TOO_LARGE", "IMPORT_ARCHIVE_PATH_INVALID" -> true;
			default -> false;
		};
	}

	private static String message(String code) {
		return switch (code) {
			case "UNSUPPORTED_GENERATOR" -> "The selected generator is not supported.";
			case "GENERATOR_RETIRED" -> "This Minecraft version is retired and no longer offered for new workspaces. Choose Minecraft 26.2 or 26.3; existing workspaces still open.";
			case "GENERATOR_NOT_INSTALLED" -> "The selected generator plugin is not installed.";
			case "MOD_NAME_INVALID" -> "The mod name is invalid.";
			case "MOD_ID_INVALID" -> "The mod ID is invalid.";
			case "PACKAGE_NAME_INVALID" -> "The Java package name is invalid.";
			case "WORKSPACE_FOLDER_REQUIRED" -> "A workspace folder is required.";
			case "WORKSPACE_FOLDER_OUTSIDE_ROOT" -> "The workspace folder must be an absolute child directory without path redirects.";
			case "WORKSPACE_FOLDER_NOT_EMPTY" -> "The workspace folder is not empty.";
			case "WORKSPACE_SKELETON_SETUP_FAILED" -> "The generator could not prepare the workspace skeleton.";
			case "WORKSPACE_BASE_GENERATION_FAILED" -> "The generator could not materialize the initial workspace source base.";
			case "WORKSPACE_CLEANUP_FAILED" -> "The failed workspace could not be cleaned completely.";
			default -> "The workspace could not be created.";
		};
	}

	private static int fail(PrintWriter output, HeadlessExitCode exitCode, String code, String message) {
		JsonObject response = envelope("bootstrap_product_start", "failed", exitCode);
		response.addProperty("code", code);
		response.add("diagnostics", diagnostics(code, message));
		write(output, response);
		return exitCode.code();
	}

	private static JsonObject envelope(String operation, String status, HeadlessExitCode exitCode) {
		JsonObject response = new JsonObject();
		response.addProperty("schemaVersion", "1.0");
		response.addProperty("operation", operation);
		response.addProperty("status", status);
		response.addProperty("exitCode", exitCode.code());
		response.add("data", JsonNull.INSTANCE);
		response.add("diagnostics", new JsonArray());
		return response;
	}

	private static JsonArray diagnostics(String code, String message) {
		JsonArray diagnostics = new JsonArray();
		diagnostics.add(diagnostic(code, message));
		return diagnostics;
	}

	private static JsonObject diagnostic(String code, String message) {
		JsonObject diagnostic = new JsonObject();
		diagnostic.addProperty("code", code);
		diagnostic.addProperty("severity", "error");
		diagnostic.addProperty("message", message);
		return diagnostic;
	}

	private static void write(PrintWriter output, JsonObject response) {
		output.println(GSON.toJson(response));
		output.flush();
	}

	record Invocation(String command, Map<String, String> options) {
	}
}
