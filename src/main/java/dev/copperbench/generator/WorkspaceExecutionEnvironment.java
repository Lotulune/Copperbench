package dev.copperbench.generator;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.copperbench.generator.fabric.Fabric1211Generator;
import dev.copperbench.generator.neoforge.NeoForge1211Generator;
import dev.copperbench.platform.RuntimePlatform;
import dev.copperbench.tracks.VersionTrackCatalog;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/** Read-only execution configuration shared by task gateways and pre-session doctor. */
public final class WorkspaceExecutionEnvironment {
    private WorkspaceExecutionEnvironment() {}

    /** Describes a built-in backend without opening a workspace, starting tasks or creating files. */
    public static JsonObject describe(Path root, Path distribution, String generator) {
        return describe(root, distribution, generator, VersionTrackCatalog.official());
    }

    /**
     * Describes an exact registered backend, including targets outside the display tracks.
     * @param root workspace root, without opening it
     * @param distribution product distribution root
     * @param generator exact persisted generator ID
     * @param catalog registry with the caller's display selection
     * @return the backend environment, or an empty object for an unknown ID
     */
    public static JsonObject describe(Path root, Path distribution, String generator, VersionTrackCatalog catalog) {
        return catalog.findRegistration(generator).map(registration -> switch (registration.profile()) {
            case Fabric1211Generator.Profile profile -> fabric(root, distribution, profile);
            case NeoForge1211Generator.Profile profile -> neoForge(root, distribution, profile);
            case VersionTrackCatalog.PendingProfile profile -> {
                JsonObject pending = new JsonObject();
                pending.addProperty("generatorId", profile.generatorId());
                pending.addProperty("minecraftVersion", profile.minecraftVersion());
                pending.addProperty("reasonCode", "PREVIEW_NATIVE_OPERATION_UNVERIFIED");
                pending.addProperty("backendReady", false);
                yield pending;
            }
            default -> throw new IllegalArgumentException("Unsupported registered execution profile: " + generator);
        }).orElseGet(JsonObject::new);
    }

    /** Describes the Fabric profile used by the actual task backend. */
    public static JsonObject fabric(Path root, Path distribution, Fabric1211Generator.Profile profile) {
        JsonObject value = common(root, distribution, profile.generatorId(), profile.minecraftVersion(),
                profile.javaRelease(), profile.gradleWrapperZip());
        value.addProperty("loader", "fabric");
        value.addProperty("loaderVersion", profile.loaderVersion());
        value.addProperty("fabricApiVersion", profile.fabricApiVersion());
        value.addProperty("loomVersion", profile.loomVersion());
        value.add("testing", GameTestSupport.describe(root, new Fabric1211Generator(distribution, profile).gameTestEnvironment()));
        return value;
    }

    /** Describes the NeoForge profile used by the actual task backend. */
    public static JsonObject neoForge(Path root, Path distribution, NeoForge1211Generator.Profile profile) {
        JsonObject value = common(root, distribution, profile.generatorId(), profile.minecraftVersion(),
                profile.javaRelease(), profile.fabricProfile().gradleWrapperZip());
        value.addProperty("loader", "neoforge");
        value.addProperty("loaderVersion", profile.neoForgeVersion());
        value.addProperty("loaderDependency", profile.loaderDependency());
        value.add("testing", GameTestSupport.describe(root, new NeoForge1211Generator(distribution, profile).gameTestEnvironment()));
        return value;
    }

    /**
     * Describes an adopted Gradle project's execution (ADR-0020): its own wrapper and dependencies build it, and only
     * the isolated acceptance host uses the track's pinned coordinates.
     */
    public static JsonObject adoptedProject(Path root, Path distribution, String generator) {
        JsonObject value = describe(root, distribution, generator);
        if (!value.has("testing")) return value;
        JsonObject host = new JsonObject();
        for (String key : List.of("loaderVersion", "fabricApiVersion", "loomVersion", "loaderDependency"))
            if (value.has(key)) host.add(key, value.remove(key));
        value.addProperty("dependencySource", "project");
        JsonObject gradle = value.getAsJsonObject("gradle");
        host.add("gradleDistribution", gradle.remove("distribution"));
        String declared = wrapperDistribution(root);
        if (declared != null) gradle.addProperty("distribution", declared);
        if (dev.copperbench.core.workspace.project.GradleProjectSettings.read(root).environmentGradleHome()) {
            gradle.addProperty("userHome", dev.copperbench.core.workspace.project.GradleProjectSettings.environmentGradleUserHome().toString());
            gradle.addProperty("userHomeSource", "project_environment");
        }
        JsonObject tasks = gradle.getAsJsonObject("tasks");
        tasks.remove("runDatagen");
        tasks.remove("runGameTest");
        String module = null;
        try { module = dev.copperbench.core.workspace.project.GradleProjectDetector.inspect(root).module(); }
        catch (IOException unreadable) { }
        if (module != null) {
            value.addProperty("module", module);
            for (String task : List.copyOf(tasks.keySet())) tasks.addProperty(task, module + ":" + task);
        }
        String modulePrefix = module == null ? "" : module.substring(1).replace(':', '/') + "/";
        // The host loads only the tested JAR and the loader API; the project's other mods are listed explicitly (ADR-0021).
        JsonObject hostMods = new JsonObject();
        hostMods.addProperty("configurationField", GameTestHostMods.FIELD);
        JsonArray shapes = new JsonArray();
        shapes.add(com.google.gson.JsonParser.parseString("{\"maven\":\"group:artifact:version\",\"repository\":\"https://...\"}"));
        shapes.add(com.google.gson.JsonParser.parseString("{\"path\":\"libs/<mod>.jar\"}"));
        hostMods.add("entryShapes", shapes);
        hostMods.addProperty("transitive", false);
        host.add("hostMods", hostMods);
        JsonObject testing = value.getAsJsonObject("testing");
        testing.add("host", host);
        if ("configured".equals(testing.get("state").getAsString())) {
            try { testing.addProperty("sourceDirectory", GameTestSupport.configuration(root).sourceDirectory()); }
            catch (IOException changed) { testing.addProperty("state", "invalid_configuration"); }
        } else if ("not_configured".equals(testing.get("state").getAsString())) {
            // Preparing creates the packaged-JAR setup; the generated workspaces' default task does not apply.
            testing.remove("mode");
            testing.remove("minimumTests");
            testing.addProperty("sourceDirectory", modulePrefix + GameTestSupport.ADOPTED_DIRECTORY + "/java");
        }
        return value;
    }

    /** The archive name of the project's declared Gradle distribution; the host and any credentials stay out. */
    private static String wrapperDistribution(Path root) {
        Path file = root.resolve("gradle/wrapper/gradle-wrapper.properties");
        try {
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > 65536) return null;
            Properties properties = new Properties();
            try (var reader = Files.newBufferedReader(file)) { properties.load(reader); }
            String path = URI.create(properties.getProperty("distributionUrl", "")).getPath();
            String name = path == null ? "" : path.substring(path.lastIndexOf('/') + 1);
            return name.isBlank() ? null : name;
        } catch (IOException | IllegalArgumentException unreadable) {
            return null;
        }
    }

    private static JsonObject common(Path root, Path distribution, String generator, String minecraft,
            int release, String archive) {
        root = root.toAbsolutePath().normalize();
        JsonObject value = new JsonObject();
        value.addProperty("generatorId", generator);
        value.addProperty("minecraftVersion", minecraft);
        value.addProperty("workspaceRoot", root.toString());
        value.addProperty("sourceRoot", root.resolve("src/main/java").toString());
        value.addProperty("resourceRoot", root.resolve("src/main/resources").toString());
        JsonObject java = new JsonObject();
        java.addProperty("requiredRelease", release);
        // The legacy tracks use the bundled Java 21 runtime even when compiling for 17.
        java.addProperty("runtimeRelease", release <= 21 ? 21 : 25);
        try {
            Path home = BundledJdkLocator.locate(distribution, release).toAbsolutePath().normalize();
            java.addProperty("home", home.toString());
            java.addProperty("executable", home.resolve("bin").resolve(RuntimePlatform.current().javaExecutableName()).toString());
            java.addProperty("resolutionStatus", "available");
        } catch (BundledJdkLocator.MissingJdkException error) {
            java.addProperty("resolutionStatus", "missing");
            java.addProperty("reasonCode", error.diagnosticCode());
            JsonArray paths = new JsonArray();
            error.attempted().forEach(path -> paths.add(path.toString()));
            java.add("attempted", paths);
        }
        value.add("java", java);
        JsonObject gradle = new JsonObject();
        gradle.addProperty("distribution", archive);
        gradle.addProperty("windowsLauncher", root.resolve("gradlew.bat").toString());
        gradle.addProperty("posixLauncher", root.resolve("gradlew").toString());
        Path cache = net.mcreator.io.UserFolderManager.getGradleHome().toPath();
        gradle.addProperty("userHome", cache.toString());
        gradle.addProperty("userHomeSource", dev.copperbench.gradle.GradleCachePolicy.userHomeSource(
                System.getenv(), System.getProperty("copperbench.gradle.user.home")));
        gradle.addProperty("reuseExternalDistributions",
                dev.copperbench.gradle.GradleCachePolicy.reuseExternalDistributions(System.getenv()));
        // Client and server runs always use a single-use daemon; see Fabric1211ProcessRunner.daemonArguments.
        gradle.addProperty("reuseDaemon", dev.copperbench.gradle.GradleCachePolicy.reuseDaemon(System.getenv()));
        gradle.addProperty("daemonIdleTimeoutMillis",
                dev.copperbench.generator.fabric.Fabric1211ProcessRunner.DAEMON_IDLE_TIMEOUT.toMillis());
        String launcher = System.getenv("COPPERBENCH_STAGE5_GRADLE_EXECUTABLE");
        if (launcher != null && !launcher.isBlank()) gradle.addProperty("launcherOverride", launcher);
        JsonObject tasks = new JsonObject();
        for (String task : new String[] { "build", "runClient", "runServer", "runDatagen", "runGameTest" })
            tasks.addProperty(task, task);
        gradle.add("tasks", tasks);
        value.add("gradle", gradle);
        return value;
    }

    /**
     * The Gradle user home this workspace's tasks run with: the product's, or the environment's for an adopted project
     * that chose it (ADR-0020 decision 8).
     */
    public static Path taskGradleUserHome(Path root) {
        if (dev.copperbench.core.workspace.project.GradleProjectSettings.read(root).environmentGradleHome())
            return dev.copperbench.core.workspace.project.GradleProjectSettings.environmentGradleUserHome();
        return Path.of(gradleHome(System.getenv(), net.mcreator.io.UserFolderManager.getGradleHome().toPath()));
    }

    /** Resolves the same caller overrides and product cache default used by launched Gradle processes. */
    public static String gradleHome(Map<String, String> environment, Path productDefault) {
        return dev.copperbench.gradle.GradleCachePolicy.userHome(environment,
                System.getProperty("copperbench.gradle.user.home"), productDefault).toString();
    }
}
