package dev.copperbench.generator;

import com.google.gson.*;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Durable task observations, excluding request payloads and authorization grants. Each snapshot names the process
 * that wrote it; a reader settles a queued or running record once that process has ended.
 */
final class WorkspaceTaskRecords {
    private static final Logger LOG = LogManager.getLogger(WorkspaceTaskRecords.class);
    /** Bounds the wait for another handle on a record file; see {@link #replace(Path, Path)}. */
    private static final Duration REPLACE_BUDGET = Duration.ofSeconds(2);
    /**
     * Linux derives a start time from the boot time in whole seconds, so two readings of one process can differ after
     * a clock step. A reused PID cannot fall inside this window: the owner ran long enough to write a task record.
     */
    private static final Duration OWNER_START_TOLERANCE = Duration.ofSeconds(1);
    private static final JsonObject CURRENT_OWNER = currentOwner();

    private WorkspaceTaskRecords() {}

    static void save(Path root, UUID workspaceId, JsonObject task, List<JsonObject> logs, List<JsonObject> diagnostics) throws IOException {
        UUID id = UUID.fromString(task.get("id").getAsString());
        Path path = path(root, id); WorkspaceExecutionSnapshot.rejectLinks(path);
        Files.createDirectories(path.getParent());
        JsonObject record = new JsonObject(); record.addProperty("workspaceId", workspaceId.toString());
        record.add("owner", CURRENT_OWNER.deepCopy());
        record.add("task", task.deepCopy());
        record.add("diagnostics", dev.copperbench.core.contract.UiCore.wireGson().toJsonTree(diagnostics));
        JsonArray entries = new JsonArray();
        for (JsonObject entry : logs.stream().skip(Math.max(0, logs.size() - 10000)).toList()) {
            entries.add(safeLog(entry));
        }
        record.add("logs", entries);
        write(path, id, record);
    }

    private static void write(Path path, UUID id, JsonObject record) throws IOException {
        // A private temporary name per write: snapshots of one task may come from more than one thread.
        Path temporary = path.resolveSibling(id + "." + UUID.randomUUID() + ".tmp"); WorkspaceExecutionSnapshot.rejectLinks(temporary);
        boolean replaced = false;
        try {
            Files.writeString(temporary, record.toString(), StandardCharsets.UTF_8);
            replace(temporary, path);
            replaced = true;
        } finally {
            if (!replaced) try { Files.deleteIfExists(temporary); } catch (IOException ignored) { /* Not a record file; history ignores it. */ }
        }
    }

    /**
     * On Windows, replacing a file fails with AccessDeniedException while another handle has it open, even a Java NIO
     * reader that shares delete access. Such handles are short-lived: history readers in this process (every workspace
     * summary lists recent records), or a file scanner inspecting a fresh snapshot. Retry briefly instead of dropping
     * the snapshot. An interrupt does not cut the retry short, because the snapshot taken on cancellation is written by
     * the interrupted worker; the interrupt is restored afterwards.
     */
    private static void replace(Path temporary, Path path) throws IOException {
        long deadline = System.nanoTime() + REPLACE_BUDGET.toNanos();
        long delayMillis = 2;
        boolean interrupted = false;
        try {
            while (true) {
                try {
                    try { Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
                    catch (AtomicMoveNotSupportedException e) { Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING); }
                    return;
                } catch (FileSystemException busy) {
                    boolean transientLock = busy instanceof AccessDeniedException || busy.getClass() == FileSystemException.class;
                    if (!transientLock || System.nanoTime() + Duration.ofMillis(delayMillis).toNanos() > deadline) throw busy;
                }
                try { Thread.sleep(delayMillis); } catch (InterruptedException e) { interrupted = true; }
                delayMillis = Math.min(delayMillis * 2, 100);
            }
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    /** Append while a task is running so abrupt host exit does not discard output since its last stage change. */
    static void appendLog(Path root, UUID id, JsonObject entry) throws IOException {
        Path file = logPath(root, id); WorkspaceExecutionSnapshot.rejectLinks(file);
        Files.createDirectories(file.getParent());
        Files.writeString(file, safeLog(entry) + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    private static JsonObject safeLog(JsonObject entry) {
        JsonObject safe = entry.deepCopy();
        if (safe.has("text")) safe.addProperty("text", dev.copperbench.automation.audit.SensitiveDataRedactor
                .redact(safe.get("text").getAsString())
                .replaceAll("(?i)(authorization\\b[\\\"']?\\s*[=:]\\s*)[^\\r\\n]+", "$1[REDACTED]"));
        return safe;
    }

    private static void restoreLogs(Path root, UUID id, JsonObject record) {
        // Bound reads independently of the duration or verbosity of the original task.
        try {
            Path file = logPath(root, id); WorkspaceExecutionSnapshot.rejectLinks(file);
            if (!Files.isRegularFile(file)) return;
            byte[] tail;
            boolean partial;
            try (var input = new java.io.RandomAccessFile(file.toFile(), "r")) {
                long start = Math.max(0, input.length() - 8 * 1024 * 1024);
                partial = start > 0;
                input.seek(start); tail = new byte[(int) (input.length() - start)]; input.readFully(tail);
            }
            String text = new String(tail, StandardCharsets.UTF_8);
            if (partial) text = text.substring(text.indexOf('\n') + 1);
            var entries = new java.util.TreeMap<Long, JsonObject>();
            if (record.has("logs")) for (var raw : record.getAsJsonArray("logs")) {
                JsonObject entry = raw.getAsJsonObject(); entries.put(entry.get("sequence").getAsLong(), entry);
            }
            for (String line : text.split("\n")) {
                try {
                    JsonObject entry = JsonParser.parseString(line).getAsJsonObject();
                    entries.put(entry.get("sequence").getAsLong(), safeLog(entry));
                } catch (RuntimeException ignored) { /* An interrupted final append must not discard earlier records. */ }
            }
            JsonArray logs = new JsonArray();
            entries.values().stream().skip(Math.max(0, entries.size() - 10000)).forEach(logs::add);
            record.add("logs", logs);
        } catch (IOException | RuntimeException ignored) { /* Atomic task snapshot remains usable without its journal. */ }
    }

    static Optional<JsonObject> read(Path root, UUID workspaceId, UUID id) {
        return read(root, workspaceId, id, true);
    }

    private static Optional<JsonObject> read(Path root, UUID workspaceId, UUID id, boolean includeLogs) {
        try {
            Path path = path(root, id); WorkspaceExecutionSnapshot.rejectLinks(path);
            if (!Files.isRegularFile(path) || Files.size(path) > 16 * 1024 * 1024) return Optional.empty();
            JsonObject record = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
            if (!workspaceId.toString().equals(record.get("workspaceId").getAsString())) return Optional.empty();
            JsonObject task = record.getAsJsonObject("task");
            if (!id.toString().equals(task.get("id").getAsString())) return Optional.empty();
            if (Set.of("queued", "running").contains(task.get("state").getAsString())) {
                // A live job is answered from memory, so this view never confirms a result. Only an ended owner
                // makes the record itself final; a live or unidentified owner may still write its own result.
                OwnerState owner = ownerState(record.get("owner"));
                if (owner == OwnerState.NOT_RUNNING || owner == OwnerState.PID_REUSED) settle(path, id, record, owner);
                else markUnconfirmed(task);
            }
            if (includeLogs) restoreLogs(root, id, record);
            task.addProperty("restoredFromHistory", true);
            return Optional.of(record);
        } catch (IOException | RuntimeException ignored) { return Optional.empty(); }
    }

    private static void markUnconfirmed(JsonObject task) {
        task.addProperty("state", "failed"); task.addProperty("resultObservation", "unconfirmed_after_session_loss");
        task.addProperty("cancellable", false);
        JsonObject stage = new JsonObject(); stage.addProperty("key", "task.interrupted_unconfirmed");
        stage.addProperty("fallback", "Previous session ended without an observed terminal result; inspect logs before rerunning.");
        task.add("stage", stage);
    }

    /**
     * Records that the owner process ended before it observed a result, keeping its last observation. The result
     * stays unconfirmed: the owner's end does not show how the task, or a process it started, ended. Nothing here
     * signals or stops a process.
     */
    private static void settle(Path path, UUID id, JsonObject record, OwnerState owner) {
        JsonObject task = record.getAsJsonObject("task");
        JsonObject reconciliation = new JsonObject();
        reconciliation.addProperty("reason", "owner_process_ended");
        reconciliation.addProperty("ownerObservation", owner == OwnerState.PID_REUSED ? "pid_reused" : "not_running");
        reconciliation.add("previousState", task.get("state").deepCopy());
        if (task.has("stage")) reconciliation.add("previousStage", task.get("stage").deepCopy());
        reconciliation.addProperty("reconciledAt", Instant.now().toString());
        reconciliation.add("reconciledBy", CURRENT_OWNER.deepCopy());
        markUnconfirmed(task);
        JsonArray diagnostics = record.has("diagnostics") && record.get("diagnostics").isJsonArray()
                ? record.getAsJsonArray("diagnostics") : new JsonArray();
        long ownerPid = record.getAsJsonObject("owner").get("pid").getAsLong();
        diagnostics.add(ownerEndedDiagnostic(id, task, ownerPid));
        record.add("diagnostics", diagnostics);
        task.add("diagnostics", counts(diagnostics));
        record.add("reconciliation", reconciliation);
        try {
            FileTime observed = Files.getLastModifiedTime(path);
            write(path, id, record);
            // History lists records by their last owner observation, not by when a reader settled them.
            Files.setLastModifiedTime(path, observed);
            LOG.info("Settled task record {}: owner process {} {}; result unconfirmed", id, ownerPid,
                    reconciliation.get("ownerObservation").getAsString());
        } catch (IOException | RuntimeException exception) {
            LOG.warn("Could not persist the settled task record {}; it is reported unconfirmed", id, exception);
        }
    }

    private static JsonObject ownerEndedDiagnostic(UUID id, JsonObject task, long ownerPid) {
        JsonObject args = new JsonObject();
        args.addProperty("task", task.has("kind") ? task.get("kind").getAsString() : "task");
        if (task.has("backendIdentity")) args.add("backend", task.get("backendIdentity").deepCopy());
        args.addProperty("ownerPid", ownerPid);
        JsonObject message = new JsonObject();
        message.addProperty("key", "diagnostic.task_owner_process_ended");
        message.addProperty("fallback", "The Copperbench process (PID {ownerPid}) that ran this {task} task ended before it"
                + " recorded a result. The result is unconfirmed; inspect the logs before rerunning.");
        message.add("args", args);
        JsonObject label = new JsonObject();
        label.addProperty("key", "action.open_logs");
        label.addProperty("fallback", "View task logs");
        JsonObject payload = new JsonObject(); payload.addProperty("taskId", id.toString());
        JsonObject logs = new JsonObject();
        logs.addProperty("id", "open_task_logs");
        logs.add("label", label);
        logs.addProperty("kind", "open_logs");
        logs.addProperty("target", id.toString());
        logs.add("payload", payload);
        JsonArray actions = new JsonArray(); actions.add(logs);
        JsonObject diagnostic = new JsonObject();
        diagnostic.addProperty("code", "TASK_OWNER_PROCESS_ENDED");
        diagnostic.addProperty("severity", "warning");
        diagnostic.add("message", message);
        diagnostic.add("path", JsonNull.INSTANCE);
        diagnostic.add("elementId", JsonNull.INSTANCE);
        diagnostic.addProperty("recoverable", true);
        diagnostic.add("actions", actions);
        return diagnostic;
    }

    private static JsonObject counts(JsonArray diagnostics) {
        JsonObject counts = new JsonObject();
        for (String severity : List.of("error", "warning", "info")) counts.addProperty(severity, 0);
        for (JsonElement raw : diagnostics) {
            String severity = raw.isJsonObject() && raw.getAsJsonObject().has("severity")
                    ? raw.getAsJsonObject().get("severity").getAsString() : "error";
            if (counts.has(severity)) counts.addProperty(severity, counts.get(severity).getAsInt() + 1);
        }
        return counts;
    }

    private enum OwnerState { LIVE, UNKNOWN, NOT_RUNNING, PID_REUSED }

    /** Compares a record's owner with the live process table; reading process information never affects that process. */
    private static OwnerState ownerState(JsonElement recorded) {
        try {
            if (recorded == null || !recorded.isJsonObject() || !recorded.getAsJsonObject().has("pid")) return OwnerState.UNKNOWN;
            JsonObject owner = recorded.getAsJsonObject();
            long pid = owner.get("pid").getAsLong();
            if (pid <= 0) return OwnerState.UNKNOWN;
            Optional<ProcessHandle> process = ProcessHandle.of(pid).filter(ProcessHandle::isAlive);
            if (process.isEmpty()) return OwnerState.NOT_RUNNING;
            Optional<Instant> started = process.get().info().startInstant();
            if (!owner.has("processStartedAt") || started.isEmpty()) return OwnerState.UNKNOWN;
            Instant ownerStarted = Instant.parse(owner.get("processStartedAt").getAsString());
            return Duration.between(ownerStarted, started.get()).abs().compareTo(OWNER_START_TOLERANCE) <= 0
                    ? OwnerState.LIVE : OwnerState.PID_REUSED;
        } catch (RuntimeException malformed) { return OwnerState.UNKNOWN; }
    }

    private static JsonObject currentOwner() {
        ProcessHandle self = ProcessHandle.current();
        JsonObject owner = new JsonObject();
        owner.addProperty("pid", self.pid());
        self.info().startInstant().ifPresent(started -> owner.addProperty("processStartedAt", started.toString()));
        return owner;
    }

    static List<JsonObject> recent(Path root, UUID workspaceId) {
        Path directory = path(root, new UUID(0, 0)).getParent();
        try {
            WorkspaceExecutionSnapshot.rejectLinks(directory);
            if (!Files.isDirectory(directory)) return List.of();
            try (var paths = Files.list(directory)) {
                return paths.filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)
                                && p.getFileName().toString().matches("[0-9a-fA-F-]{36}\\.json"))
                        .sorted(Comparator.comparingLong((Path p) -> p.toFile().lastModified()).reversed())
                        .limit(100).map(p -> {
                            try { return read(root, workspaceId, UUID.fromString(p.getFileName().toString().substring(0, 36)), false); }
                            catch (IllegalArgumentException e) { return Optional.<JsonObject>empty(); }
                        }).flatMap(Optional::stream).map(record -> record.getAsJsonObject("task")).toList();
            }
        } catch (IOException | RuntimeException ignored) { return List.of(); }
    }

    private static Path path(Path root, UUID id) { return root.toAbsolutePath().normalize().resolve(".copperbench/task-records/" + id + ".json"); }
    private static Path logPath(Path root, UUID id) { return path(root, id).resolveSibling(id + ".logs.jsonl"); }
}
