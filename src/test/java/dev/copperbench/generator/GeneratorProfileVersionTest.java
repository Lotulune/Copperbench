package dev.copperbench.generator;

import dev.copperbench.generator.fabric.Fabric1211Generator;
import dev.copperbench.generator.neoforge.NeoForge1211Generator;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Core-created workspaces and MCreator workspaces of one generator must build against the same loader. The Core
 * profiles pin their versions in Java, and the generator plugins keep theirs in {@code generator.yaml} and the
 * workspace base. MCreator 2026.3 moved NeoForge 1.21.1 from 21.1.232 to 21.1.265 in the plugin only, so the Linux
 * render check waited for the wrong loader version. This test names any profile that falls behind its plugin.
 */
class GeneratorProfileVersionTest {

	private static final Pattern BUILD_FILE_VERSION = Pattern.compile("(?m)^buildfileversion:\\s*(\\S+)\\s*$");
	private static final Pattern SYNC_TASK = Pattern.compile("(?m)^\\s+sync_task:\\s*(\\S+)\\s*$");
	private static final Pattern FABRIC_LOADER = Pattern.compile("net\\.fabricmc:fabric-loader:([^\"'\\s]+)");
	private static final Pattern LOOM = Pattern.compile(
			"id\\s+['\"](?:net\\.fabricmc\\.)?fabric-loom(?:-remap)?['\"]\\s+version\\s+['\"]([^'\"]+)['\"]");

	@Test void neoForgeProfilesMatchTheirGeneratorPlugins() throws Exception {
		List<NeoForge1211Generator.Profile> profiles = profiles(NeoForge1211Generator.Profile.class);
		assertTrue(profiles.contains(NeoForge1211Generator.Profile.NEOFORGE_1211));
		List<String> mismatches = new ArrayList<>();
		for (NeoForge1211Generator.Profile profile : profiles) {
			Path generator = generatorDirectory(profile.generatorId());
			compare(mismatches, profile.generatorId(), "NeoForge version (generator.yaml buildfileversion)",
					buildFileVersion(generator), profile.neoForgeVersion());
			String plugin = profile.modernDeferred() ? "net.neoforged.moddev" : "net.neoforged.gradle.userdev";
			compare(mismatches, profile.generatorId(), plugin + " version (workspacebase/build.gradle)",
					pluginVersion(workspaceBuild(generator), plugin), profile.moddevVersion());
			// Only a sync through the IDE model runs ModDevGradle's Eclipse sync tasks. Plain Gradle runs (the agent
			// path and the golden build) run just sync_task, so without it no Minecraft classes are indexed for imports.
			String syncTask = first(SYNC_TASK, Files.readString(generator.resolve("generator.yaml")));
			if (profile.modernDeferred() && !"createMinecraftArtifacts".equals(syncTask))
				mismatches.add(profile.generatorId() + ": generator.yaml gradle.sync_task is " + syncTask
						+ ", expected createMinecraftArtifacts");
		}
		assertTrue(mismatches.isEmpty(), String.join("\n", mismatches));
	}

	@Test void fabricProfilesMatchTheirGeneratorPlugins() throws Exception {
		List<Fabric1211Generator.Profile> profiles = profiles(Fabric1211Generator.Profile.class);
		assertTrue(profiles.contains(Fabric1211Generator.Profile.FABRIC_1211));
		List<String> mismatches = new ArrayList<>();
		for (Fabric1211Generator.Profile profile : profiles) {
			Path generator = generatorDirectory(profile.generatorId());
			String build = workspaceBuild(generator);
			compare(mismatches, profile.generatorId(), "Fabric API version (generator.yaml buildfileversion)",
					buildFileVersion(generator) + "+" + profile.minecraftVersion(), profile.fabricApiVersion());
			compare(mismatches, profile.generatorId(), "Fabric Loader version (workspacebase/build.gradle)",
					first(FABRIC_LOADER, build), profile.loaderVersion());
			String loom = first(LOOM, build);
			// Workspace bases that follow a Loom snapshot line are left out: Core pins a Loom release on purpose.
			if (loom == null || !loom.endsWith("-SNAPSHOT"))
				compare(mismatches, profile.generatorId(), "Loom version (workspacebase/build.gradle)", loom,
						profile.loomVersion());
		}
		assertTrue(mismatches.isEmpty(), String.join("\n", mismatches));
	}

	@Test void pluginVersionReadsTheDeclaredPlugin() {
		String build = """
				plugins {
				    id 'eclipse'
				    id 'net.neoforged.moddev' version '2.0.148'
				}
				""";
		assertEquals("2.0.148", pluginVersion(build, "net.neoforged.moddev"));
		assertNull(pluginVersion(build, "net.neoforged.gradle.userdev"));
		assertEquals("1.17.19", first(LOOM, "id 'net.fabricmc.fabric-loom-remap' version '1.17.19'"));
		assertEquals("1.7.4", first(LOOM, "id 'fabric-loom' version '1.7.4'"));
	}

	private static <T> List<T> profiles(Class<T> type) throws IllegalAccessException {
		List<T> profiles = new ArrayList<>();
		for (Field field : type.getDeclaredFields()) {
			int modifiers = field.getModifiers();
			if (Modifier.isStatic(modifiers) && Modifier.isFinal(modifiers) && field.getType() == type)
				profiles.add(type.cast(field.get(null)));
		}
		return profiles;
	}

	private static Path generatorDirectory(String generatorId) throws IOException {
		try (Stream<Path> plugins = Files.list(Path.of("plugins"))) {
			List<Path> matches = plugins.map(plugin -> plugin.resolve(generatorId))
					.filter(candidate -> Files.isRegularFile(candidate.resolve("generator.yaml"))).toList();
			assertEquals(1, matches.size(), "plugins/*/" + generatorId + "/generator.yaml: " + matches);
			return matches.getFirst();
		}
	}

	private static String buildFileVersion(Path generator) throws IOException {
		return first(BUILD_FILE_VERSION, Files.readString(generator.resolve("generator.yaml")));
	}

	private static String workspaceBuild(Path generator) throws IOException {
		return Files.readString(generator.resolve("workspacebase/build.gradle"));
	}

	private static String pluginVersion(String build, String pluginId) {
		return first(Pattern.compile("id\\s+['\"]" + Pattern.quote(pluginId) + "['\"]\\s+version\\s+['\"]([^'\"]+)['\"]"),
				build);
	}

	private static String first(Pattern pattern, String text) {
		Matcher matcher = pattern.matcher(text);
		return matcher.find() ? matcher.group(1) : null;
	}

	private static void compare(List<String> mismatches, String generatorId, String what, String plugin, String profile) {
		if (!Objects.equals(plugin, profile))
			mismatches.add(generatorId + ": " + what + " is " + plugin + " in the plugin but " + profile + " in the Core profile");
	}
}
