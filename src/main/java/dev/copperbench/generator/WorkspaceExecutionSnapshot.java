package dev.copperbench.generator;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Freezes real workspace inputs without copying caches, credentials or player worlds. */
public final class WorkspaceExecutionSnapshot {
    private static final Set<String> EXCLUDED_ROOTS = Set.of(
            ".git", ".gradle", ".kotlin", ".copperbench", ".idea", ".vscode", "build", "out", "run", "runs",
            "logs", "node_modules", ".env");
    private static final Set<String> BUILD_LOGIC = Set.of("buildSrc", "build-logic");
    private static final Set<String> EXCLUDED_ANYWHERE = Set.of(".git", ".gradle", "node_modules");
    private static final Set<String> MODULE_OUTPUTS = Set.of("build", "out", "run", "runs", ".kotlin");
    private static final Set<String> LEGACY_RUNTIME_ENTRIES = Set.of("localHistory", "workspaceBackups", "userSettings");
    private static final int MAX_FILES = 100_000;
    private static final long MAX_BYTES = 2L * 1024 * 1024 * 1024;

    private WorkspaceExecutionSnapshot() {}

    public record FileEntry(String path, long bytes, String sha256) {}
    public record Snapshot(Path root, Path manifestPath, String sha256, List<FileEntry> files) {
        public JsonObject projection() {
            JsonObject result = new JsonObject();
            result.addProperty("sha256", sha256);
            result.addProperty("fileCount", files.size());
            result.addProperty("bytes", files.stream().mapToLong(FileEntry::bytes).sum());
            result.addProperty("manifestPath", manifestPath.toString());
            return result;
        }
    }

    public static final class SnapshotException extends IOException {
        private final String code;
        SnapshotException(String code, String message) { super(message); this.code = code; }
        public String code() { return code; }
    }

    public static Snapshot capture(Path source, Path target, UUID workspaceId, long revision, Clock clock,
            BooleanSupplier cancelled) throws IOException {
        try {
            return captureInputs(source, target, workspaceId, revision, clock, cancelled);
        } catch (java.nio.file.NoSuchFileException disappeared) {
            throw changed();
        }
    }

    private static Snapshot captureInputs(Path source, Path target, UUID workspaceId, long revision, Clock clock,
            BooleanSupplier cancelled) throws IOException {
        Path sourceRoot = source.toAbsolutePath().normalize();
        Path targetRoot = target.toAbsolutePath().normalize();
        if (sourceRoot.equals(targetRoot)) throw unsafe("Snapshot destination must differ from the workspace");
        rejectLinks(sourceRoot);
        rejectLinks(targetRoot);
        if (Files.exists(targetRoot, LinkOption.NOFOLLOW_LINKS))
            throw unsafe("Snapshot destination already exists");
        List<FileEntry> before = inventory(sourceRoot, cancelled);
        Files.createDirectories(targetRoot);
        for (FileEntry entry : before) {
            checkCancelled(cancelled);
            Path from = sourceRoot.resolve(entry.path());
            Path to = targetRoot.resolve(entry.path());
            rejectLinks(from);
            rejectLinks(to);
            Files.createDirectories(to.getParent());
            try (InputStream input = Files.newInputStream(from, LinkOption.NOFOLLOW_LINKS);
                 OutputStream output = Files.newOutputStream(to, StandardOpenOption.CREATE_NEW,
                         StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                byte[] buffer = new byte[64 * 1024];
                long copied = 0;
                for (int count; (count = input.read(buffer)) >= 0;) {
                    checkCancelled(cancelled);
                    copied += count;
                    if (copied > entry.bytes()) throw changed();
                    output.write(buffer, 0, count);
                }
                if (copied != entry.bytes()) throw changed();
            }
            if (!entry.sha256().equals(sha256(to))) throw changed();
            if (entry.path().equals("gradlew"))
                dev.copperbench.platform.ExecutableFilePermissions.ensureOwnerExecutable(to);
        }
        if (!before.equals(inventory(sourceRoot, cancelled))) throw changed();
        String fingerprint = manifestHash(before);
        JsonObject manifest = new JsonObject();
        manifest.addProperty("schemaVersion", "1.0");
        manifest.addProperty("workspaceId", workspaceId.toString());
        manifest.addProperty("revision", revision);
        manifest.addProperty("capturedAt", clock.instant().toString());
        manifest.addProperty("sha256", fingerprint);
        JsonArray files = new JsonArray();
        before.forEach(entry -> {
            JsonObject file = new JsonObject();
            file.addProperty("path", entry.path()); file.addProperty("bytes", entry.bytes());
            file.addProperty("sha256", entry.sha256()); files.add(file);
        });
        manifest.add("files", files);
        Path manifestPath = targetRoot.resolveSibling("source-manifest.json");
        rejectLinks(manifestPath);
        Files.writeString(manifestPath, new GsonBuilder().setPrettyPrinting().create().toJson(manifest) + "\n",
                StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        return new Snapshot(targetRoot, manifestPath, fingerprint, List.copyOf(before));
    }

    static List<FileEntry> inventory(Path root, BooleanSupplier cancelled) throws IOException {
        List<FileEntry> result = new ArrayList<>();
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return List.of();
        var deliveries = WorkspaceDeliveryOutputs.recorded(root);
        rejectLinks(root);
        long[] total = {0};
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes)
                    throws IOException {
                checkCancelled(cancelled);
                if (!directory.equals(root) && excluded(root, root.relativize(directory))) return FileVisitResult.SKIP_SUBTREE;
                if (attributes.isSymbolicLink()) throw unsafe("Snapshot input contains a symbolic link: " + directory);
                if (!directory.equals(root)) rejectLinkedEntry(directory, attributes);
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                checkCancelled(cancelled);
                Path relative = root.relativize(file);
                if (excluded(relative)) return FileVisitResult.CONTINUE;
                if (!attributes.isRegularFile() || attributes.isSymbolicLink())
                    throw unsafe("Snapshot input is not a regular file: " + relative);
                rejectLinkedEntry(file, attributes);
                String hash = null, ownedHash = deliveries.get(file.toAbsolutePath().normalize());
                if (ownedHash != null) {
                    hash = sha256(file);
                    if (hash.equals(ownedHash)) return FileVisitResult.CONTINUE;
                }
                total[0] += attributes.size();
                if (result.size() >= MAX_FILES || total[0] > MAX_BYTES)
                    throw new SnapshotException("WORKSPACE_SNAPSHOT_TOO_LARGE", "Snapshot exceeds 100,000 files or 2 GiB");
                result.add(new FileEntry(relative.toString().replace('\\', '/'), attributes.size(), hash == null ? sha256(file) : hash));
                return FileVisitResult.CONTINUE;
            }
        });
        result.sort(Comparator.comparing(FileEntry::path));
        return List.copyOf(result);
    }

    /** Observes bounded authored inputs without copying a workspace or claiming immutable execution. */
    public record InputIdentity(String sha256, int fileCount, long bytes) {}

    public static InputIdentity observeInputIdentity(Path root, BooleanSupplier cancelled) throws IOException {
        List<FileEntry> files = inventory(root.toAbsolutePath().normalize(), cancelled);
        return new InputIdentity(manifestHash(files), files.size(), files.stream().mapToLong(FileEntry::bytes).sum());
    }

    public static String fingerprint(Path root, BooleanSupplier cancelled) throws IOException {
        return observeInputIdentity(root, cancelled).sha256();
    }

    /**
     * Verifies a captured input fingerprint, rejecting inputs touched after capture before hashing content.
     * Timestamps only invalidate an observation; matching timestamps never establish content identity.
     */
    public static boolean matchesFingerprint(Path root, String expected, FileTime capturedAt,
            BooleanSupplier cancelled) throws IOException {
        Path normalized = root.toAbsolutePath().normalize();
        rejectLinks(normalized);
        var deliveries = WorkspaceDeliveryOutputs.recorded(normalized);
        boolean[] newer = {false};
        Files.walkFileTree(normalized, new SimpleFileVisitor<>() {
            @Override public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes)
                    throws IOException {
                checkCancelled(cancelled);
                if (!directory.equals(normalized) && excluded(normalized, normalized.relativize(directory)))
                    return FileVisitResult.SKIP_SUBTREE;
                if (!directory.equals(normalized)) rejectLinkedEntry(directory, attributes);
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                checkCancelled(cancelled);
                if (excluded(normalized.relativize(file))) return FileVisitResult.CONTINUE;
                if (!attributes.isRegularFile() || attributes.isSymbolicLink())
                    throw unsafe("Snapshot input is not a regular file: " + file);
                String ownedHash = deliveries.get(file.toAbsolutePath().normalize());
                if (ownedHash != null && ownedHash.equals(sha256(file)))
                    return FileVisitResult.CONTINUE;
                if (attributes.lastModifiedTime().compareTo(capturedAt) > 0) {
                    newer[0] = true;
                    return FileVisitResult.TERMINATE;
                }
                return FileVisitResult.CONTINUE;
            }
        });
        return !newer[0] && expected.equals(fingerprint(normalized, cancelled));
    }

    /**
     * Like {@link #excluded(Path)}, and also a module's {@code build}, {@code out}, {@code run}, {@code runs} or
     * {@code .kotlin} folder: one beside a {@code build.gradle} or {@code build.gradle.kts} below the root.
     */
    static boolean excluded(Path root, Path relative) {
        if (excluded(relative)) return true;
        for (int index = 1; index < relative.getNameCount(); index++) {
            if (!MODULE_OUTPUTS.contains(relative.getName(index).toString())) continue;
            Path module = root.resolve(relative.subpath(0, index));
            if (Files.isRegularFile(module.resolve("build.gradle"), LinkOption.NOFOLLOW_LINKS)
                    || Files.isRegularFile(module.resolve("build.gradle.kts"), LinkOption.NOFOLLOW_LINKS)) return true;
        }
        return false;
    }

    static boolean excluded(Path relative) {
        if (relative.getNameCount() == 0) return false;
        String first = relative.getName(0).toString();
        if (EXCLUDED_ROOTS.contains(first) || first.startsWith(".env.")) return true;
        // Gradle compiles these build-logic projects during every build; their output is not an authored input.
        if (BUILD_LOGIC.contains(first) && relative.getNameCount() > 1 && relative.getName(1).toString().equals("build")) return true;
        if (first.equals(".mcreator") && relative.getNameCount() > 1
                && LEGACY_RUNTIME_ENTRIES.contains(relative.getName(1).toString())) return true;
        for (Path component : relative) if (EXCLUDED_ANYWHERE.contains(component.toString())) return true;
        return false;
    }

    public static void rejectLinks(Path path) throws IOException {
        Path absolute = path.toAbsolutePath().normalize();
        boolean resolved = false;
        for (Path current = absolute; current != null; current = current.getParent()) {
            if (Files.isSymbolicLink(current)) throw unsafe("Symbolic links are not allowed: " + current);
            BasicFileAttributes attributes;
            try {
                attributes = Files.readAttributes(current, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            } catch (IOException missing) {
                continue;
            }
            // A link or junction at or above the deepest existing entry changes that entry's resolved path, so one
            // comparison covers every ancestor. Comparing each ancestor again repeated the per-component Windows
            // path resolution for every level, which dominated input fingerprints and task log writes.
            if (!resolved) {
                resolved = true;
                if (!current.toRealPath().equals(current.toRealPath(LinkOption.NOFOLLOW_LINKS)))
                    throw unsafe("A path redirects outside its declared location: " + current);
            }
            if (attributes.isOther()) throw unsafe("A path redirects outside its declared location: " + current);
        }
    }

    /**
     * Rejects a walked entry from the attributes {@link Files#walkFileTree} read without following links. The walk's
     * root and each entered directory were already checked, so only the entry itself can redirect.
     */
    static void rejectLinkedEntry(Path entry, BasicFileAttributes attributes) throws SnapshotException {
        if (attributes.isSymbolicLink()) throw unsafe("Symbolic links are not allowed: " + entry);
        if (attributes.isOther()) throw unsafe("A path redirects outside its declared location: " + entry);
    }

    /** Resolves ordinary Windows short-name aliases while rejecting symbolic links and junctions. */
    public static Path canonicalPath(Path path) throws IOException {
        Path absolute = path.toAbsolutePath().normalize();
        rejectLinks(absolute);
        Path existing = absolute;
        while (existing != null && !Files.exists(existing, LinkOption.NOFOLLOW_LINKS)) existing = existing.getParent();
        return existing == null ? absolute : existing.toRealPath(LinkOption.NOFOLLOW_LINKS).resolve(existing.relativize(absolute)).normalize();
    }

    public static String sha256(Path path) throws IOException {
        MessageDigest digest = digest();
        try (InputStream input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            byte[] buffer = new byte[64 * 1024];
            long bytes = 0;
            for (int count; (count = input.read(buffer)) >= 0;) {
                if (Thread.currentThread().isInterrupted()) throw new SnapshotException("WORKSPACE_SNAPSHOT_CANCELLED", "Snapshot hashing was cancelled");
                bytes += count;
                if (bytes > MAX_BYTES) throw new SnapshotException("WORKSPACE_SNAPSHOT_TOO_LARGE", "A hashed input exceeds 2 GiB");
                digest.update(buffer, 0, count);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static String manifestHash(List<FileEntry> files) {
        MessageDigest digest = digest();
        for (FileEntry file : files) digest.update((file.path() + "\0" + file.bytes() + "\0" + file.sha256() + "\n")
                .getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(digest.digest());
    }
    private static MessageDigest digest() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
    private static void checkCancelled(BooleanSupplier cancelled) throws SnapshotException {
        if (Thread.currentThread().isInterrupted() || cancelled.getAsBoolean())
            throw new SnapshotException("WORKSPACE_SNAPSHOT_CANCELLED", "Snapshot capture was cancelled");
    }
    private static SnapshotException unsafe(String message) {
        return new SnapshotException("WORKSPACE_SNAPSHOT_UNSAFE_PATH", message);
    }
    private static SnapshotException changed() {
        return new SnapshotException("WORKSPACE_SNAPSHOT_CHANGED", "Workspace files changed during snapshot capture; retry from current files");
    }
}
