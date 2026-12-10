package dev.copperbench.generator;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Task records name the process that owns them; history reads settle records whose owner process ended. */
class WorkspaceTaskRecordOwnershipTest {
    @TempDir Path root;
    private final UUID workspace = UUID.randomUUID();
    private final List<Process> children = new ArrayList<>();

    @AfterEach void stopChildren() throws Exception {
        for (Process child : children) {
            child.getOutputStream().close();
            if (!child.waitFor(10, TimeUnit.SECONDS)) child.destroyForcibly();
        }
    }

    @Test void everySnapshotNamesTheCurrentProcessAsItsOwner() throws Exception {
        UUID id = UUID.randomUUID();
        WorkspaceTaskRecords.save(root, workspace, task(id, "running"), List.of(), List.of());
        JsonObject owner = raw(id).getAsJsonObject("owner");
        assertEquals(ProcessHandle.current().pid(), owner.get("pid").getAsLong());
        ProcessHandle.current().info().startInstant().ifPresent(started ->
                assertEquals(started.toString(), owner.get("processStartedAt").getAsString()));
        assertFalse(raw(id).getAsJsonObject("task").has("owner"), "The owner stays out of the wire task");
    }

    @Test void runningRecordWhoseOwnerProcessEndedIsSettledOnDisk() throws Exception {
        Process ended = child();
        Instant started = ended.info().startInstant().orElseThrow();
        ended.getOutputStream().close();
        assertTrue(ended.waitFor(20, TimeUnit.SECONDS));
        assertTrue(ProcessHandle.of(ended.pid()).isEmpty(), "fixture owner must be gone");
        UUID id = UUID.randomUUID();
        JsonObject log = new JsonObject(); log.addProperty("sequence", 1); log.addProperty("text", "client rendering");
        write(id, task(id, "running"), owner(ended.pid(), started), List.of(log));
        FileTime observed = FileTime.from(Instant.parse("2026-12-09T13:26:19Z"));
        Files.setLastModifiedTime(path(id), observed);

        JsonObject restored = WorkspaceTaskRecords.read(root, workspace, id).orElseThrow();
        JsonObject task = restored.getAsJsonObject("task");
        assertEquals("failed", task.get("state").getAsString());
        assertEquals("unconfirmed_after_session_loss", task.get("resultObservation").getAsString());
        assertEquals("task.interrupted_unconfirmed", task.getAsJsonObject("stage").get("key").getAsString());
        assertFalse(task.get("cancellable").getAsBoolean());
        assertTrue(task.get("completedAt").isJsonNull(), "The end of the owner is not an observed completion time");
        assertEquals(1, task.getAsJsonObject("diagnostics").get("warning").getAsInt());
        JsonObject diagnostic = restored.getAsJsonArray("diagnostics").get(0).getAsJsonObject();
        assertEquals("TASK_OWNER_PROCESS_ENDED", diagnostic.get("code").getAsString());
        assertEquals("warning", diagnostic.get("severity").getAsString());
        assertEquals("diagnostic.task_owner_process_ended", diagnostic.getAsJsonObject("message").get("key").getAsString());
        assertEquals(ended.pid(), diagnostic.getAsJsonObject("message").getAsJsonObject("args").get("ownerPid").getAsLong());
        assertTrue(diagnostic.get("path").isJsonNull());
        assertEquals("open_logs", diagnostic.getAsJsonArray("actions").get(0).getAsJsonObject().get("kind").getAsString());

        JsonObject persisted = raw(id);
        assertEquals("failed", persisted.getAsJsonObject("task").get("state").getAsString());
        assertEquals("unconfirmed_after_session_loss", persisted.getAsJsonObject("task").get("resultObservation").getAsString());
        assertFalse(persisted.getAsJsonObject("task").has("restoredFromHistory"), "Read-time flags are not persisted");
        JsonObject settled = persisted.getAsJsonObject("reconciliation");
        assertEquals("owner_process_ended", settled.get("reason").getAsString());
        assertEquals("not_running", settled.get("ownerObservation").getAsString());
        assertEquals("running", settled.get("previousState").getAsString());
        assertEquals("task.run_client.rendering", settled.getAsJsonObject("previousStage").get("key").getAsString());
        assertEquals(ProcessHandle.current().pid(), settled.getAsJsonObject("reconciledBy").get("pid").getAsLong());
        assertEquals(ended.pid(), persisted.getAsJsonObject("owner").get("pid").getAsLong(), "The original owner is retained");
        assertEquals("client rendering", persisted.getAsJsonArray("logs").get(0).getAsJsonObject().get("text").getAsString());
        assertEquals(observed, Files.getLastModifiedTime(path(id)), "History order keeps the last owner observation");

        String once = Files.readString(path(id));
        assertEquals("failed", WorkspaceTaskRecords.recent(root, workspace).getFirst().get("state").getAsString());
        WorkspaceTaskRecords.read(root, workspace, id).orElseThrow();
        assertEquals(once, Files.readString(path(id)), "A settled record is not rewritten again");
    }

    @Test void reusedPidIsNotMistakenForTheOwner() throws Exception {
        Process unrelated = child();
        Instant started = unrelated.info().startInstant().orElseThrow();
        UUID id = UUID.randomUUID();
        write(id, task(id, "running"), owner(unrelated.pid(), started.minus(Duration.ofHours(1))), List.of());

        JsonObject restored = WorkspaceTaskRecords.read(root, workspace, id).orElseThrow();
        assertEquals("TASK_OWNER_PROCESS_ENDED", restored.getAsJsonArray("diagnostics").get(0).getAsJsonObject().get("code").getAsString());
        assertEquals("pid_reused", raw(id).getAsJsonObject("reconciliation").get("ownerObservation").getAsString());
        assertTrue(unrelated.isAlive(), "Settling a record never touches the process now holding that PID");
    }

    @Test void liveOwnerIsNeitherSettledOnDiskNorTouched() throws Exception {
        Process owner = child();
        UUID id = UUID.randomUUID();
        write(id, task(id, "running"), owner(owner.pid(), owner.info().startInstant().orElseThrow()), List.of());
        String before = Files.readString(path(id));

        JsonObject restored = WorkspaceTaskRecords.read(root, workspace, id).orElseThrow();
        assertEquals("unconfirmed_after_session_loss", restored.getAsJsonObject("task").get("resultObservation").getAsString(),
                "Another process cannot confirm this task's result");
        assertTrue(restored.getAsJsonArray("diagnostics").isEmpty());
        assertEquals(1, WorkspaceTaskRecords.recent(root, workspace).size());
        assertEquals(before, Files.readString(path(id)));
        assertTrue(owner.isAlive());
    }

    @Test void recordOwnedByThisProcessIsLeftToItsGateway() throws Exception {
        UUID id = UUID.randomUUID();
        WorkspaceTaskRecords.save(root, workspace, task(id, "running"), List.of(), List.of());
        String before = Files.readString(path(id));
        assertEquals("failed", WorkspaceTaskRecords.read(root, workspace, id).orElseThrow().getAsJsonObject("task").get("state").getAsString());
        WorkspaceTaskRecords.recent(root, workspace);
        assertEquals(before, Files.readString(path(id)));
    }

    @Test void recordWithoutOwnerIdentityKeepsTheReadOnlyProjection() throws Exception {
        UUID id = UUID.randomUUID();
        write(id, task(id, "running"), null, List.of());
        String before = Files.readString(path(id));
        JsonObject restored = WorkspaceTaskRecords.read(root, workspace, id).orElseThrow();
        assertEquals("unconfirmed_after_session_loss", restored.getAsJsonObject("task").get("resultObservation").getAsString());
        assertTrue(restored.getAsJsonArray("diagnostics").isEmpty());
        assertEquals(before, Files.readString(path(id)));
    }

    @Test void ownerWithUnknownStartTimeIsNotTreatedAsEnded() throws Exception {
        Process owner = child();
        UUID id = UUID.randomUUID();
        write(id, task(id, "queued"), owner(owner.pid(), null), List.of());
        String before = Files.readString(path(id));
        WorkspaceTaskRecords.read(root, workspace, id).orElseThrow();
        assertEquals(before, Files.readString(path(id)));
        assertTrue(owner.isAlive());
    }

    @Test void terminalRecordsAreNeverRewritten() throws Exception {
        Process ended = child();
        Instant started = ended.info().startInstant().orElseThrow();
        ended.getOutputStream().close();
        assertTrue(ended.waitFor(20, TimeUnit.SECONDS));
        UUID id = UUID.randomUUID();
        write(id, task(id, "succeeded"), owner(ended.pid(), started), List.of());
        String before = Files.readString(path(id));
        assertEquals("succeeded", WorkspaceTaskRecords.read(root, workspace, id).orElseThrow().getAsJsonObject("task").get("state").getAsString());
        assertEquals(before, Files.readString(path(id)));
    }

    /** Windows refuses to replace a file another handle has open; the 2026-12-09 acceptance logged this once. */
    @Test void snapshotWaitsForAReaderThatHoldsTheRecordOpen() throws Exception {
        UUID id = UUID.randomUUID();
        JsonObject task = task(id, "running");
        WorkspaceTaskRecords.save(root, workspace, task, List.of(), List.of());
        InputStream reader = Files.newInputStream(path(id));
        Thread release = Thread.ofVirtual().start(() -> {
            try { Thread.sleep(200); reader.close(); } catch (Exception e) { throw new IllegalStateException(e); }
        });
        task.addProperty("progress", 0.35);
        WorkspaceTaskRecords.save(root, workspace, task, List.of(), List.of());
        release.join();
        assertEquals(0.35, raw(id).getAsJsonObject("task").get("progress").getAsDouble());
        try (var files = Files.list(path(id).getParent())) {
            assertEquals(List.of(id + ".json"), files.map(file -> file.getFileName().toString()).toList(),
                    "No temporary snapshot is left behind");
        }
    }

    @Test void historyListingDuringProgressSnapshotsDoesNotLoseThem() throws Exception {
        UUID id = UUID.randomUUID();
        JsonObject task = task(id, "running");
        WorkspaceTaskRecords.save(root, workspace, task, List.of(), List.of());
        List<Throwable> failures = new CopyOnWriteArrayList<>();
        Thread writer = Thread.ofPlatform().start(() -> {
            try {
                for (int step = 1; step <= 150; step++) {
                    task.addProperty("progress", step / 150.0);
                    WorkspaceTaskRecords.save(root, workspace, task, List.of(), List.of());
                }
            } catch (Throwable failure) { failures.add(failure); }
        });
        while (writer.isAlive()) assertEquals(1, WorkspaceTaskRecords.recent(root, workspace).size());
        writer.join();
        assertEquals(List.of(), failures);
        assertEquals(1.0, raw(id).getAsJsonObject("task").get("progress").getAsDouble());
    }

    private Process child() throws Exception {
        Path classes = Path.of(StdinWaiter.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Process process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", classes.toString(), StdinWaiter.class.getName())
                // JVM notices such as "Picked up JAVA_TOOL_OPTIONS" go to standard error.
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        children.add(process);
        assertEquals("ready\n", new String(process.getInputStream().readNBytes(6), StandardCharsets.UTF_8));
        return process;
    }

    private JsonObject task(UUID id, String state) {
        JsonObject task = new JsonObject();
        task.addProperty("id", id.toString()); task.addProperty("kind", "run_client"); task.addProperty("state", state);
        task.addProperty("cancellable", state.equals("running")); task.addProperty("progress", 0.7);
        JsonObject stage = new JsonObject(); stage.addProperty("key", "task.run_client.rendering");
        stage.addProperty("fallback", "Client graphics initialized");
        JsonObject args = new JsonObject(); args.addProperty("backend", "Ownership fixture"); stage.add("args", args);
        task.add("stage", stage);
        task.addProperty("startedAt", "2026-12-09T13:25:39.619522800Z");
        if (state.equals("succeeded")) task.addProperty("completedAt", "2026-12-09T13:30:00Z");
        else task.add("completedAt", com.google.gson.JsonNull.INSTANCE);
        JsonObject counts = new JsonObject(); counts.addProperty("error", 0); counts.addProperty("warning", 0); counts.addProperty("info", 0);
        task.add("diagnostics", counts);
        task.addProperty("backendIdentity", "Ownership fixture");
        return task;
    }

    private static JsonObject owner(long pid, Instant started) {
        JsonObject owner = new JsonObject(); owner.addProperty("pid", pid);
        if (started != null) owner.addProperty("processStartedAt", started.toString());
        return owner;
    }

    /** A record persisted by another process, written without this process's save path. */
    private void write(UUID id, JsonObject task, JsonObject owner, List<JsonObject> logs) throws Exception {
        JsonObject record = new JsonObject(); record.addProperty("workspaceId", workspace.toString());
        if (owner != null) record.add("owner", owner);
        record.add("task", task); record.add("diagnostics", new JsonArray());
        JsonArray entries = new JsonArray(); logs.forEach(entries::add); record.add("logs", entries);
        Files.createDirectories(path(id).getParent());
        Files.writeString(path(id), record.toString(), StandardCharsets.UTF_8);
    }

    private Path path(UUID id) { return root.resolve(".copperbench/task-records/" + id + ".json"); }

    private JsonObject raw(UUID id) throws Exception { return JsonParser.parseString(Files.readString(path(id))).getAsJsonObject(); }

    public static final class StdinWaiter {
        public static void main(String[] args) throws Exception {
            System.out.print("ready\n"); System.out.flush();
            while (System.in.read() >= 0) { /* Exit only when the test closes standard input. */ }
        }
    }
}
