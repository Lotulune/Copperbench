package dev.copperbench.headless;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import dev.copperbench.automation.security.TaskAuthorizationStore;
import dev.copperbench.core.contract.UiCore.Actor;

import javax.swing.JOptionPane;
import java.awt.GraphicsEnvironment;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.nio.file.Path;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A user-facing CLI pairing step; subsequent bootstrap/headless calls use the issued authorization ID. */
final class TaskAuthorizationLauncher {
    private TaskAuthorizationLauncher() {}

    static int run(String[] arguments, PrintWriter output) {
        var json = new GsonBuilder().disableHtmlEscaping().create();
        JsonObject result = new JsonObject(); result.addProperty("schemaVersion", "1.0");
        result.addProperty("operation", arguments[0]);
        try {
            Map<String, String> options = new LinkedHashMap<>();
            Set<String> allowed = Set.of("--root", "--label", "--capabilities", "--ttl-seconds", "--authorization-id");
            for (int i = 1; i < arguments.length; i += 2) {
                if (i + 1 >= arguments.length || !allowed.contains(arguments[i]) || options.put(arguments[i], arguments[i + 1]) != null)
                    throw new IllegalArgumentException("Use unique --name value options for root, label, capabilities, ttl-seconds or authorization-id");
            }
            TaskAuthorizationStore store = TaskAuthorizationStore.productDefault(Clock.systemUTC());
            switch (arguments[0]) {
                case "list-authorizations" -> result.add("data", json.toJsonTree(store.list(options.containsKey("--root") ? Path.of(options.get("--root")) : null)));
                case "revoke-authorization" -> result.add("data", store.revoke(required(options, "--authorization-id"), null));
                case "allow-unattended-create" -> {
                    Path root = absolute(required(options, "--root"));
                    new PrintWriter(new FileOutputStream(FileDescriptor.err), true).println(
                            "Copperbench will create workspaces under " + root + " without asking. Use this only on a test or CI machine.");
                    result.add("data", store.allowUnattendedCreate(root, required(options, "--label")));
                }
                case "revoke-unattended-create" -> result.add("data", store.revokeUnattendedCreate(absolute(required(options, "--root"))));
                case "list-unattended-create" -> result.add("data", store.unattendedCreateRoots());
                case "authorize-task" -> {
                    Path root = Path.of(required(options, "--root"));
                    if (!root.isAbsolute()) throw new IllegalArgumentException("--root must be an absolute directory");
                    root = dev.copperbench.generator.WorkspaceExecutionSnapshot.canonicalPath(root);
                    if (root.getParent() == null) throw new IllegalArgumentException("--root cannot be a filesystem root");
                    String label = required(options, "--label");
                    List<String> capabilities = options.containsKey("--capabilities")
                            ? List.of(options.get("--capabilities").split(",")) : TaskAuthorizationStore.DEFAULT_CAPABILITIES;
                    long ttl = Long.parseLong(options.getOrDefault("--ttl-seconds", "7200"));
                    if (GraphicsEnvironment.isHeadless()) throw new TaskAuthorizationStore.AuthorizationException(
                            "TASK_AUTHORIZATION_USER_ONLY", "Approve a task in the desktop AI and MCP page before running headless commands");
                    if (!TaskAuthorizationStore.CAPABILITIES.containsAll(capabilities) || ttl < 60 || ttl > 86400)
                        throw new IllegalArgumentException("Unknown capabilities or invalid lifetime");
                    new PrintWriter(new FileOutputStream(FileDescriptor.err), true).println(
                            "Copperbench is waiting for task approval. Root: " + root + "; capabilities: " + capabilities + "; lifetime: " + ttl + " seconds.");
                    String text = "任务：" + label + "\n授权目录（Root，包含子目录）：" + root
                            + "\n允许的操作（Capabilities）：" + capabilities.stream().map(TaskAuthorizationLauncher::capabilityLabel)
                                    .collect(java.util.stream.Collectors.joining("、"))
                            + "\n有效期（Lifetime）：" + ttl + " 秒"
                            + "\n\n是否允许此任务通过命令行（CLI）和 MCP 执行上述操作，直至授权到期或被撤销？"
                            + "\n仅授权所列目录和操作，不扩大 MCP 连接本身的权限。";
                    boolean approved = LocalApprovalWindow.confirm("Copperbench 任务授权", text);
                    boolean eula = false;
                    if (approved && capabilities.contains("run_server")) eula = LocalApprovalWindow.confirm("Copperbench 服务器授权",
                            "运行专用服务器需要接受 Minecraft 最终用户许可协议（EULA）：https://aka.ms/MinecraftEULA\n是否同意该协议，并将其用于此任务创建的服务器？");
                    result.add("data", store.issue(Actor.UI, approved, label, root, capabilities, ttl, eula));
                }
                default -> throw new IllegalArgumentException("Unknown authorization command");
            }
            result.addProperty("status", "completed"); result.addProperty("exitCode", 0);
        } catch (Exception exception) {
            boolean denied = exception instanceof TaskAuthorizationStore.AuthorizationException;
            result.addProperty("status", "rejected");
            result.addProperty("code", denied ? ((TaskAuthorizationStore.AuthorizationException) exception).code() : "TASK_AUTHORIZATION_INVALID");
            result.addProperty("message", exception.getMessage()); result.addProperty("exitCode", denied ? 3 : 4);
        }
        output.println(json.toJson(result)); output.flush(); return result.get("exitCode").getAsInt();
    }
    private static String capabilityLabel(String capability) {
        return switch (capability) {
            case "create" -> "创建工作区（create）";
            case "edit" -> "修改内容（edit）";
            case "build" -> "生成与构建（build）";
            case "test" -> "校验与测试（test）";
            case "run_client" -> "运行客户端（run_client）";
            case "run_server" -> "运行专用服务器（run_server）";
            case "restore" -> "恢复历史版本（restore）";
            default -> capability;
        };
    }

    private static Path absolute(String value) {
        Path root = Path.of(value);
        if (!root.isAbsolute()) throw new IllegalArgumentException("--root must be an absolute directory");
        return root;
    }

    private static String required(Map<String, String> options, String name) {
        String value = options.get(name);
        if (value == null || value.isBlank()) throw new IllegalArgumentException(name + " is required");
        return value;
    }
}
