package dev.copperbench.platform;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.*;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Which reported descendants a launched process owns, and so may terminate. */
class OwnedProcessTreeTest {
    private static final Instant ROOT_STARTED = Instant.parse("2026-12-11T17:29:00Z");
    private final FakeProcess root = new FakeProcess(1000, ROOT_STARTED, null);

    @Test void realChildrenAndGrandchildrenAreOwnedWhateverTheSnapshotOrder() {
        FakeProcess child = new FakeProcess(1004, at(1), root);
        FakeProcess grandchild = new FakeProcess(1008, at(2), child);
        assertEquals(Map.of(child, at(1), grandchild, at(2)), owned(List.of(grandchild, child), Map.of(), Map.of()));
    }

    @Test void aProcessWhoseDeadParentsPidTheLauncherReusedIsNotOwned() {
        // Seen on Windows CI: an older process whose exited parent had the launcher's PID, and its later child.
        FakeProcess stale = new FakeProcess(1012, ROOT_STARTED.minus(Duration.ofHours(1)), root);
        FakeProcess staleChild = new FakeProcess(1016, at(5), stale);
        FakeProcess child = new FakeProcess(1004, at(1), root);
        assertEquals(Map.of(child, at(1)), owned(List.of(stale, staleChild, child), Map.of(), Map.of()));
    }

    @Test void thisJvmAndItsAncestorsAreNeverOwned() {
        // A clock step can make this JVM look younger than the launcher; its PID still rules it out.
        FakeProcess jvm = new FakeProcess(2000, at(10), root);
        FakeProcess jvmChild = new FakeProcess(2004, at(11), jvm);
        FakeProcess ancestor = new FakeProcess(2008, at(12), root);
        Map<Long, Optional<Instant>> lineage = Map.of(jvm.pid(), Optional.of(at(10)), ancestor.pid(), Optional.empty());
        assertEquals(Map.of(), owned(List.of(jvm, jvmChild, ancestor), Map.of(), lineage));
    }

    @Test void aChildThatReusedAnExitedAncestorsPidIsStillOwned() {
        FakeProcess child = new FakeProcess(2008, at(1), root);
        Map<Long, Optional<Instant>> lineage = Map.of(child.pid(), Optional.of(ROOT_STARTED.minus(Duration.ofDays(1))));
        assertEquals(Map.of(child, at(1)), owned(List.of(child), Map.of(), lineage));
    }

    @Test void unknownStartsAndUnverifiableParentsAreNotOwned() {
        FakeProcess unknownStart = new FakeProcess(1020, null, root);
        FakeProcess childOfUnknown = new FakeProcess(1024, at(3), unknownStart);
        FakeProcess noParent = new FakeProcess(1028, at(1), null);
        FakeProcess parent = new FakeProcess(1036, at(4), root);
        FakeProcess olderThanItsParent = new FakeProcess(1032, at(1), parent);
        FakeProcess unknownParentStart = new FakeProcess(1040, at(6), new FakeProcess(parent.pid(), null, root));
        assertEquals(Map.of(parent, at(4)), owned(List.of(unknownStart, childOfUnknown, noParent, parent, olderThanItsParent,
                unknownParentStart), Map.of(), Map.of()));
    }

    @Test void childrenOfAnAlreadyOwnedProcessAreOwnedButKnownProcessesAreNotReturnedAgain() {
        FakeProcess wrapper = new FakeProcess(1040, at(1), root);
        FakeProcess child = new FakeProcess(1044, at(2), new FakeProcess(wrapper.pid(), at(1), root));
        FakeProcess reusedWrapperPid = new FakeProcess(1048, at(3), new FakeProcess(wrapper.pid(), at(2), root));
        assertEquals(Map.of(child, at(2)), owned(List.of(wrapper, child, reusedWrapperPid), Map.of(wrapper, at(1)), Map.of()));
    }

    @Test void theRunningJvmIsNotOwnedEvenWhenItsParentIsTheLauncher() {
        ProcessHandle self = ProcessHandle.current();
        ProcessHandle parent = self.parent().orElseThrow();
        Instant parentStarted = parent.info().startInstant().orElseThrow();
        Map<Long, Optional<Instant>> lineage = OwnedProcessTree.lineage(self);
        assertTrue(lineage.containsKey(self.pid()) && lineage.containsKey(parent.pid()));
        assertEquals(Set.of(self), OwnedProcessTree.owned(parent.pid(), parentStarted, List.of(self), Map.of(), Map.of()).keySet(),
                "Control: start and parent checks alone accept this JVM under its own parent");
        assertEquals(Map.of(), OwnedProcessTree.owned(parent.pid(), parentStarted, List.of(self), Map.of(), lineage));
    }

    @Test void afterTheRootExitsProcessesStartedByAnOwnedSurvivorAreOwned(@TempDir Path directory) throws Exception {
        Process root = Fixture.command("root", directory).start();
        OwnedProcessTree tree = new OwnedProcessTree(root);
        try {
            long child = awaitPid(directory.resolve("child.pid"));
            tree.collect();
            assertTrue(pids(tree.liveDescendants()).contains(child), "child of the running root");
            Files.writeString(directory.resolve("root.exit"), "");
            assertTrue(root.waitFor(20, TimeUnit.SECONDS));
            Files.writeString(directory.resolve("child.spawn"), "");
            long grandchild = awaitPid(directory.resolve("grandchild.pid"));
            tree.collect();
            Set<Long> live = pids(tree.liveDescendants());
            assertTrue(live.containsAll(Set.of(child, grandchild)), "survivor and its later child: " + live);
            assertFalse(pids(tree.descendants().keySet()).contains(ProcessHandle.current().pid()));
        } finally {
            tree.liveDescendants().forEach(ProcessHandle::destroyForcibly);
            root.destroyForcibly();
            for (ProcessHandle process : tree.descendants().keySet()) process.onExit().get(20, TimeUnit.SECONDS);
        }
    }

    private static long awaitPid(Path file) throws Exception {
        for (long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30); !Files.exists(file); Thread.sleep(50))
            if (System.nanoTime() > deadline) fail("fixture did not write " + file.getFileName());
        return Long.parseLong(Files.readString(file).trim());
    }

    private static Set<Long> pids(Collection<ProcessHandle> processes) {
        return processes.stream().map(ProcessHandle::pid).collect(Collectors.toSet());
    }

    /** Runs as its own JVM: a root that starts a child, a child that starts a grandchild on request, a sleeper. */
    public static final class Fixture {
        public static void main(String[] args) throws Exception {
            Path directory = Path.of(args[1]);
            switch (args[0]) {
                case "root" -> { start("child", directory, "child.pid"); await(directory.resolve("root.exit")); }
                case "child" -> { await(directory.resolve("child.spawn")); start("sleep", directory, "grandchild.pid"); Thread.sleep(60_000); }
                default -> Thread.sleep(60_000);
            }
        }

        static ProcessBuilder command(String mode, Path directory) throws Exception {
            // Fixture JVMs get only the test classes, so use nothing from the main source set here.
            String java = Path.of(System.getProperty("java.home"), "bin",
                    System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java").toString();
            String classes = Path.of(Fixture.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
            return new ProcessBuilder(java, "-cp", classes, Fixture.class.getName(), mode, directory.toString())
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD);
        }

        private static void start(String mode, Path directory, String pidFile) throws Exception {
            Process process = command(mode, directory).start();
            Path temporary = directory.resolve(pidFile + ".tmp");
            Files.writeString(temporary, Long.toString(process.pid()));
            Files.move(temporary, directory.resolve(pidFile), StandardCopyOption.ATOMIC_MOVE);
        }

        private static void await(Path file) throws InterruptedException {
            for (long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60); !Files.exists(file) && System.nanoTime() < deadline; )
                Thread.sleep(50);
        }
    }

    private Map<ProcessHandle, Instant> owned(List<ProcessHandle> snapshot, Map<ProcessHandle, Instant> known,
            Map<Long, Optional<Instant>> lineage) {
        return OwnedProcessTree.owned(root.pid(), ROOT_STARTED, snapshot, known, lineage);
    }

    private static Instant at(long seconds) { return ROOT_STARTED.plusSeconds(seconds); }

    /** Never terminates anything: selection must only read PIDs, parents and start instants. */
    private record FakeProcess(long pid, Instant started, ProcessHandle parentProcess) implements ProcessHandle {
        @Override public Optional<ProcessHandle> parent() { return Optional.ofNullable(parentProcess); }
        @Override public Stream<ProcessHandle> children() { return Stream.empty(); }
        @Override public Stream<ProcessHandle> descendants() { return Stream.empty(); }
        @Override public Info info() {
            return new Info() {
                @Override public Optional<String> command() { return Optional.empty(); }
                @Override public Optional<String> commandLine() { return Optional.empty(); }
                @Override public Optional<String[]> arguments() { return Optional.empty(); }
                @Override public Optional<Instant> startInstant() { return Optional.ofNullable(started); }
                @Override public Optional<Duration> totalCpuDuration() { return Optional.empty(); }
                @Override public Optional<String> user() { return Optional.empty(); }
            };
        }
        @Override public CompletableFuture<ProcessHandle> onExit() { return new CompletableFuture<>(); }
        @Override public boolean supportsNormalTermination() { return true; }
        @Override public boolean destroy() { throw new AssertionError("selection terminated " + pid); }
        @Override public boolean destroyForcibly() { throw new AssertionError("selection terminated " + pid); }
        @Override public boolean isAlive() { return true; }
        @Override public int compareTo(ProcessHandle other) { return Long.compare(pid, other.pid()); }
    }
}
