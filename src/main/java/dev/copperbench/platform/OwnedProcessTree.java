/* Copyright (C) 2026 Copperbench contributors. SPDX-License-Identifier: GPL-3.0-only */

package dev.copperbench.platform;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

/**
 * The processes that a process started by this JVM owns, and so may be terminated with it: the root and the
 * descendants that {@link #collect()} records. A recorded descendant stays recorded after its parent exits.
 *
 * <p>On Windows, {@link ProcessHandle#descendants()} matches the parent PID that each process recorded when it
 * started. It compares start instants to skip a process whose exited parent had a PID that was later reused. When
 * the process it starts from has exited, it no longer has that start instant, and it skips the check for direct
 * children. Such a snapshot can list an unrelated process, this JVM or one of its ancestors, together with their
 * descendants. This class records only processes it can show that the root owns.
 */
public final class OwnedProcessTree {
    private final Process root;
    private final Optional<Instant> rootStarted;
    private final Map<ProcessHandle, Instant> descendants = new ConcurrentHashMap<>();

    /**
     * Creates the tree of a process this JVM has just started.
     *
     * @param root the started process; its start instant is read now
     */
    public OwnedProcessTree(Process root) {
        this.root = Objects.requireNonNull(root);
        rootStarted = root.toHandle().info().startInstant();
    }

    /**
     * Records the owned processes in fresh descendant snapshots. While the root runs, the snapshot starts at the
     * root. After the root exits, a snapshot starts at each recorded descendant that still runs, so processes that
     * those descendants start later are found too. A snapshot is used only if the process it starts from still runs
     * once the snapshot is complete. Without the root's start instant no parent can be checked, so nothing is
     * recorded and only the root itself is owned.
     */
    public void collect() {
        if (rootStarted.isEmpty()) return;
        if (root.isAlive()) recordFrom(root.toHandle(), root::isAlive);
        else descendants.forEach((process, started) -> {
            if (sameLiveProcess(process, started)) recordFrom(process, () -> sameLiveProcess(process, started));
        });
    }

    private void recordFrom(ProcessHandle source, BooleanSupplier sourceAlive) {
        List<ProcessHandle> snapshot = source.descendants().toList();
        if (!sourceAlive.getAsBoolean()) return;
        owned(root.pid(), rootStarted.get(), snapshot, descendants, Lineage.PROCESSES).forEach(descendants::putIfAbsent);
    }

    /**
     * Returns the recorded descendants with their start instants, including those that have exited.
     *
     * @return an unmodifiable live view
     */
    public Map<ProcessHandle, Instant> descendants() { return Collections.unmodifiableMap(descendants); }

    /**
     * Returns the recorded descendants that still run as the same process.
     *
     * @return the running descendants
     */
    public List<ProcessHandle> liveDescendants() {
        return descendants.entrySet().stream().filter(entry -> sameLiveProcess(entry.getKey(), entry.getValue()))
                .map(Map.Entry::getKey).toList();
    }

    /**
     * Tells whether a handle still names the running process that started at the given instant.
     *
     * @param process the handle
     * @param started the start instant recorded for it
     * @return whether that process still runs
     */
    public static boolean sameLiveProcess(ProcessHandle process, Instant started) {
        return process.isAlive() && process.info().startInstant().filter(started::equals).isPresent();
    }

    /**
     * Selects the processes in a descendant snapshot that the root owns. A process qualifies only if all of these
     * hold:
     * <ul>
     *   <li>its start instant is known and not earlier than the root's;</li>
     *   <li>it is neither this JVM nor one of its ancestors;</li>
     *   <li>its live parent is the root or an owned process, and that parent started no later than it did.</li>
     * </ul>
     * A process with an unknown start instant or a parent that cannot be checked is left out. It is never
     * terminated, and the next snapshot checks it again.
     *
     * @param rootPid the root's PID
     * @param rootStarted the root's start instant
     * @param snapshot processes reported as descendants of the root or of an owned process
     * @param known processes already owned, with their start instants
     * @param lineage PIDs of this JVM and its ancestors, with their start instants when known
     * @return the newly owned processes and their start instants
     */
    static Map<ProcessHandle, Instant> owned(long rootPid, Instant rootStarted, Collection<ProcessHandle> snapshot,
            Map<ProcessHandle, Instant> known, Map<Long, Optional<Instant>> lineage) {
        record Candidate(ProcessHandle process, Instant started, ProcessHandle parent) { }
        List<Candidate> pending = new ArrayList<>();
        for (ProcessHandle candidate : snapshot) {
            if (known.containsKey(candidate)) continue;
            Optional<Instant> startedAt = candidate.info().startInstant();
            if (startedAt.isEmpty() || startedAt.get().isBefore(rootStarted) || inLineage(candidate.pid(), startedAt.get(), lineage)) continue;
            candidate.parent().ifPresent(parent -> pending.add(new Candidate(candidate, startedAt.get(), parent)));
        }
        Map<ProcessHandle, Instant> accepted = new LinkedHashMap<>();
        // Parents are usually listed before their children; repeat until no further process can be accepted.
        for (boolean progress = true; progress; ) {
            progress = false;
            for (Iterator<Candidate> iterator = pending.iterator(); iterator.hasNext(); ) {
                Candidate candidate = iterator.next();
                Optional<Instant> parentStarted = candidate.parent().info().startInstant();
                if (parentStarted.isEmpty()) { iterator.remove(); continue; }
                long parentPid = candidate.parent().pid();
                boolean ownedParent = parentPid == rootPid ? parentStarted.get().equals(rootStarted)
                        : ownedAs(known, parentPid, parentStarted.get()) || ownedAs(accepted, parentPid, parentStarted.get());
                if (!ownedParent) continue;
                if (!candidate.started().isBefore(parentStarted.get())) accepted.put(candidate.process(), candidate.started());
                iterator.remove(); progress = true;
            }
        }
        return accepted;
    }

    private static boolean ownedAs(Map<ProcessHandle, Instant> owned, long pid, Instant started) {
        return owned.entrySet().stream().anyMatch(entry -> entry.getKey().pid() == pid && entry.getValue().equals(started));
    }

    private static boolean inLineage(long pid, Instant started, Map<Long, Optional<Instant>> lineage) {
        Optional<Instant> known = lineage.get(pid);
        return known != null && (known.isEmpty() || known.get().equals(started));
    }

    /** PIDs of a process and its ancestors, with their start instants when known. */
    static Map<Long, Optional<Instant>> lineage(ProcessHandle process) {
        Map<Long, Optional<Instant>> result = new HashMap<>();
        Optional<ProcessHandle> next = Optional.of(process);
        while (next.isPresent() && result.size() < 256 && !result.containsKey(next.get().pid())) {
            result.put(next.get().pid(), next.get().info().startInstant());
            next = next.get().parent();
        }
        return Map.copyOf(result);
    }

    /** This JVM and its ancestors: never owned, whatever parent PID a process recorded. */
    private static final class Lineage {
        static final Map<Long, Optional<Instant>> PROCESSES = lineage(ProcessHandle.current());
    }
}
