package dev.copperbench.generator;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;

import static org.junit.jupiter.api.Assertions.*;

/** Real Gradle, no Minecraft download: exercise the receipt action with a cache-enabled project. */
class GradleArchiveOutputIntegrationTest {
    @TempDir Path temporary;

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void repeatedExportsCaptureFreshArchivesWhenTheProjectEnablesConfigurationCache(boolean shortAlias) throws Exception {
        Path project = Files.createDirectories(temporary.resolve("archive project with spaces"));
        if (shortAlias) {
            org.junit.jupiter.api.Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"), "Windows 8.3 alias case");
            ProcessBuilder probe = new ProcessBuilder("pwsh", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-Command",
                    "$ErrorActionPreference = 'Stop'; (New-Object -ComObject Scripting.FileSystemObject).GetFolder($env:COPPERBENCH_TEST_SHORT_ROOT).ShortPath")
                    .redirectErrorStream(true);
            probe.environment().put("COPPERBENCH_TEST_SHORT_ROOT", project.toString());
            Process process = probe.start();
            if (!process.waitFor(30, TimeUnit.SECONDS)) { process.destroyForcibly(); fail("Windows short-path probe timed out"); }
            String output = new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).strip();
            assertEquals(0, process.exitValue(), output);
            Path alias = Path.of(output);
            org.junit.jupiter.api.Assumptions.assumeFalse(alias.toString().equalsIgnoreCase(project.toRealPath().toString()), "8.3 names unavailable on this volume");
            assertTrue(Files.isSameFile(alias, project));
            project = alias;
        }
        Files.writeString(project.resolve("settings.gradle"), "rootProject.name = 'archive-receipt-regression'\n");
        Files.writeString(project.resolve("gradle.properties"), "org.gradle.configuration-cache=true\n");
        Files.writeString(project.resolve("build.gradle"), """
                plugins { id 'base' }
                tasks.register('jar', Jar) {
                    from 'payload'
                    archiveFileName = 'declared.jar'
                    destinationDirectory = layout.buildDirectory.dir('cloud-archives')
                }
                tasks.named('build') { dependsOn 'jar' }
                """);
        Path input = Files.createDirectories(project.resolve("payload")).resolve("content.txt");
        String previousHash = null;
        for (String contents : List.of("first payload", "second changed payload")) {
            Files.writeString(input, contents);
            var request = GradleArchiveOutput.prepare(project, UUID.randomUUID(), List.of("jar"));
            runGradle(project, request.arguments(List.of("build")), request.receipt().getParent().resolve("gradle.log"));
            var artifact = request.artifact();
            assertEquals(project.resolve("build/cloud-archives/declared.jar"), artifact.path());
            assertFalse(Files.exists(project.resolve("build/libs")));
            assertNotEquals(previousHash, artifact.sha256(), "A later export must not reuse an older archive receipt");
            try (JarFile jar = new JarFile(artifact.path().toFile())) {
                assertEquals(contents, new String(jar.getInputStream(jar.getJarEntry("content.txt")).readAllBytes(),
                        java.nio.charset.StandardCharsets.UTF_8));
            }
            assertEquals("org.gradle.configuration-cache=true\n", Files.readString(project.resolve("gradle.properties")),
                    "The export must not change the project's configuration-cache preference");
            previousHash = artifact.sha256();
        }
    }

    /** A mod that is an included module: the receipt names that module's archive, not one the root declares. */
    @org.junit.jupiter.api.Test void aModuleArchiveIsRecordedFromThatModulesBuild() throws Exception {
        Path project = Files.createDirectories(temporary.resolve("multi"));
        Files.writeString(project.resolve("settings.gradle"), "rootProject.name = 'multi'\ninclude 'lib', 'mod'\n");
        Files.writeString(project.resolve("build.gradle"), "plugins { id 'base' }\ntasks.register('jar', Jar) { from 'settings.gradle'; archiveFileName = 'root.jar' }\n");
        Files.createDirectories(project.resolve("lib"));
        Files.writeString(project.resolve("lib/build.gradle"), "plugins { id 'base' }\n");
        Files.createDirectories(project.resolve("mod/payload"));
        Files.writeString(project.resolve("mod/payload/content.txt"), "module payload");
        Files.writeString(project.resolve("mod/build.gradle"), """
                plugins { id 'base' }
                tasks.register('jar', Jar) { from 'payload'; archiveFileName = 'mod.jar'; destinationDirectory = layout.buildDirectory.dir('libs') }
                tasks.named('build') { dependsOn 'jar' }
                """);
        var request = GradleArchiveOutput.prepare(project, UUID.randomUUID(), List.of("jar"), ":mod");
        runGradle(project, request.arguments(List.of(":mod:build")), request.receipt().getParent().resolve("gradle.log"));
        var artifact = request.artifact();
        assertEquals(project.resolve("mod/build/libs/mod.jar"), artifact.path());
        assertFalse(Files.exists(project.resolve("build")), "only the mod module's build ran");
        // Delivery accepts the archive from that module's build folder, and only from there.
        com.google.gson.JsonObject output = new com.google.gson.JsonObject();
        output.addProperty("output", "dist/other.jar");
        assertThrows(java.io.IOException.class, () -> WorkspaceDeliveryOutputs.prepare(project, output).publish(artifact.path(), artifact.sha256()));
        output.addProperty("output", "dist/mod.jar");
        assertEquals(project.resolve("dist/mod.jar"), WorkspaceDeliveryOutputs.prepare(project, output)
                .publish(artifact.path(), artifact.sha256(), request.buildDirectory()));
        assertThrows(IllegalArgumentException.class, () -> GradleArchiveOutput.prepare(project, UUID.randomUUID(), List.of("jar"), "mod/../x"));
    }

    private void runGradle(Path project, List<String> arguments, Path log) throws Exception {
        Path installation = Path.of(System.getProperty("copperbench.test.gradleHome"));
        assertTrue(Files.isDirectory(installation.resolve("lib")), "Use the Gradle test task's running distribution");
        boolean windows = System.getProperty("os.name").startsWith("Windows");
        List<String> command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin",
                windows ? "java.exe" : "java").toString(), "-cp", installation.resolve("lib") + java.io.File.separator + "*",
                "org.gradle.launcher.GradleMain", "--offline", "--no-daemon", "--max-workers=1",
                "--gradle-user-home", temporary.resolve("gradle-user").toString()));
        command.addAll(arguments);
        Process process = new ProcessBuilder(command).directory(project.toFile()).redirectErrorStream(true)
                .redirectOutput(log.toFile()).start();
        // A --no-daemon build can still fork a single-use daemon. It may outlive the client and keep Gradle's native
        // libraries in the temporary user home loaded, so the @TempDir cleanup failed on Windows (Nightly 2026-11-11).
        // Record the process tree while the client runs and wait for all of it before returning.
        java.util.Set<ProcessHandle> tree = new java.util.HashSet<>();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(180);
        while (!process.waitFor(100, TimeUnit.MILLISECONDS)) {
            process.descendants().forEach(tree::add);
            if (System.nanoTime() > deadline) {
                tree.forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
                fail("Archive receipt regression timed out; log: " + Files.readString(log));
            }
        }
        for (ProcessHandle child : tree) {
            try { child.onExit().get(60, TimeUnit.SECONDS); }
            catch (java.util.concurrent.TimeoutException stillRunning) { child.destroyForcibly(); }
        }
        assertEquals(0, process.exitValue(), () -> {
            try { return Files.readString(log); }
            catch (Exception error) { return error.toString(); }
        });
    }
}
