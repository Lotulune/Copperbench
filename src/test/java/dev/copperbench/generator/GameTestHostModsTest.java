package dev.copperbench.generator;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class GameTestHostModsTest {
	@TempDir Path temp;

	@Test void readsProjectJarsAndMavenArtifactsAndRejectsEverythingElse() throws Exception {
		Path root = temp.resolve("project");
		var configuration = configure(root, "[{\"path\":\"libs/helper.jar\"},"
				+ "{\"maven\":\"me.example.cfg:config-fabric:15.0.140\",\"repository\":\"https://maven.example.me\"},"
				+ "{\"maven\":\"me.example:tool:1.2+mc1.21:fabric\",\"repository\":\"https://maven.example.me/releases/\"}]");
		assertEquals(List.of(new GameTestHostMods.Entry("libs/helper.jar", null, null),
				new GameTestHostMods.Entry(null, "me.example.cfg:config-fabric:15.0.140", "https://maven.example.me/"),
				new GameTestHostMods.Entry(null, "me.example:tool:1.2+mc1.21:fabric", "https://maven.example.me/releases/")),
				configuration.hostMods());
		assertEquals(URI.create("https://maven.example.me/me/example/cfg/config-fabric/15.0.140/config-fabric-15.0.140.module"),
				configuration.hostMods().get(1).moduleUri());
		assertNull(configuration.hostMods().get(2).moduleUri(), "a classifier names the file directly");
		assertEquals("tool-1.2+mc1.21-fabric.jar", configuration.hostMods().get(2).mavenFileName());
		assertEquals(3, GameTestSupport.describe(root, new com.google.gson.JsonObject()).get("hostMods").getAsInt());

		for (String invalid : List.of("{}", "[\"libs/helper.jar\"]", "[{\"path\":\"libs/helper.jar\",\"maven\":\"a:b:1\"}]",
				"[{\"maven\":\"a:b:1\"}]", "[{\"path\":\"libs/helper.zip\"}]", "[{\"path\":\"build/libs/other.jar\"}]",
				"[{\"path\":\"run/mods/other.jar\"}]", "[{\"path\":\"libs/a.jar\"},{\"path\":\"libs/a.jar\"}]",
				"[{\"maven\":\"a:b\",\"repository\":\"https://r.example\"}]", "[{\"maven\":\"a..b:c:1\",\"repository\":\"https://r.example\"}]",
				"[{\"maven\":\"a:b/../c:1\",\"repository\":\"https://r.example\"}]",
				"[{\"maven\":\"a:b:1\",\"repository\":\"http://r.example\"}]", "[{\"maven\":\"a:b:1\",\"repository\":\"https://user:secret@r.example\"}]",
				"[{\"maven\":\"a:b:1\",\"repository\":\"https://r.example/?token=1\"}]", "[{\"maven\":\"a:b:1\",\"repository\":\"\"}]")) {
			var failure = assertThrows(IOException.class, () -> configure(root, invalid), invalid);
			assertEquals("GAMETEST_CONFIGURATION_INVALID", ((GameTestSupport.TestSetupException) failure).code(), invalid);
		}
		assertEquals("GAMETEST_UNSAFE_PATH", assertThrows(GameTestSupport.TestSetupException.class,
				() -> configure(root, "[{\"path\":\"../outside.jar\"}]")).code());
		write(root.resolve(GameTestSupport.CONFIG_FILE), "{\"schemaVersion\":\"1.0\",\"mode\":\"workspace\",\"hostMods\":[{\"path\":\"libs/helper.jar\"}]}");
		assertTrue(assertThrows(GameTestSupport.TestSetupException.class, () -> GameTestSupport.configuration(root))
				.getMessage().contains("packaged_jar"));
	}

	@Test void downloadsTheRuntimeVariantGradleWouldPickOnceAndReusesTheVerifiedCacheOffline() throws Exception {
		var entry = new GameTestHostMods.Entry(null, "me.example.cfg:config-fabric:15.0.140", "https://maven.example.me/");
		Path served = temp.resolve("served/config-fabric-15.0.140-fabric.jar");
		jar(served, "fabric.mod.json", "cloth");
		// The layout Loom publishes: the runtime JAR carries a classifier, and a shadowed copy is a second runtime variant.
		String module = module(WorkspaceExecutionSnapshot.sha256(served), "shadowed");
		List<URI> fetched = new ArrayList<>();
		Path cache = temp.resolve("cache");
		var mods = new GameTestHostMods(() -> cache, (uri, target, max) -> {
			fetched.add(uri);
			if (uri.getPath().endsWith(".module")) Files.writeString(target, module);
			else Files.copy(served, target);
		});
		Path first = mods.resolve(temp, List.of(entry), "fabric", line -> {}).getFirst().file();
		assertEquals(List.of(entry.moduleUri(), entry.versionDirectory().resolve("config-fabric-15.0.140-fabric.jar")), fetched);
		assertEquals("config-fabric-15.0.140-fabric.jar", first.getFileName().toString());
		var receipt = JsonParser.parseString(Files.readString(first.resolveSibling("receipt.json"))).getAsJsonObject();
		assertEquals(WorkspaceExecutionSnapshot.sha256(first), receipt.get("sha256").getAsString());
		assertEquals(entry.maven(), receipt.get("coordinate").getAsString());

		var offline = new GameTestHostMods(() -> cache, (uri, target, max) -> { throw new java.net.ConnectException("offline"); });
		assertEquals(first, offline.resolve(temp, List.of(entry), "fabric", line -> {}).getFirst().file());

		// A cached file that no longer matches its receipt is fetched again, never used.
		jar(first, "fabric.mod.json", "tampered");
		mods.resolve(temp, List.of(entry), "fabric", line -> {});
		assertEquals(4, fetched.size());
		assertEquals(WorkspaceExecutionSnapshot.sha256(served), WorkspaceExecutionSnapshot.sha256(first));

		// Without module metadata the Maven layout names the JAR; a stated hash must match; ambiguity asks for a classifier.
		List<URI> plain = new ArrayList<>();
		new GameTestHostMods(() -> temp.resolve("plain"), (uri, target, max) -> {
			plain.add(uri);
			if (uri.getPath().endsWith(".module")) throw new java.io.FileNotFoundException(uri.toString());
			Files.copy(served, target);
		}).resolve(temp, List.of(entry), "fabric", line -> {});
		assertEquals(entry.versionDirectory().resolve("config-fabric-15.0.140.jar"), plain.getLast());
		for (String metadata : List.of(module("0".repeat(64), "shadowed"), module(WorkspaceExecutionSnapshot.sha256(served), "external"),
				"{\"variants\": [{\"attributes\": {\"org.gradle.usage\": \"java-runtime\"}, \"files\": [{\"name\": \"x.jar\", \"url\": \"../../other/x.jar\"}]}]}")) {
			var failure = assertThrows(GameTestSupport.TestSetupException.class, () -> new GameTestHostMods(() -> temp.resolve("other-" + UUID.randomUUID()),
					(uri, target, max) -> {
						if (uri.getPath().endsWith(".module")) Files.writeString(target, metadata);
						else Files.copy(served, target);
					}).resolve(temp, List.of(entry), "fabric", line -> {}));
			assertEquals("GAMETEST_HOST_MOD_UNAVAILABLE", failure.code(), metadata);
		}
		assertEquals("GAMETEST_HOST_MOD_UNAVAILABLE", assertThrows(GameTestSupport.TestSetupException.class,
				() -> new GameTestHostMods(() -> temp.resolve("empty"), (uri, target, max) -> { throw new java.net.ConnectException("offline"); })
						.resolve(temp, List.of(entry), "fabric", line -> {})).code());
		try (var leftovers = Files.list(temp.resolve("empty")).flatMap(directory -> {
			try { return Files.list(directory); } catch (IOException e) { throw new java.io.UncheckedIOException(e); }
		})) {
			assertEquals(List.of(), leftovers.toList(), "A failed download leaves no partial file");
		}
	}

	@Test void acceptsOnlyModJarsForTheHostLoaderAndNeverReplacesTheTestedJar() throws Exception {
		Path root = temp.resolve("project");
		jar(root.resolve("libs/library.jar"), "com/example/Library.class", "plain library");
		jar(root.resolve("libs/neo.jar"), "META-INF/neoforge.mods.toml", "modId=\"neo\"");
		write(root.resolve("libs/broken.jar"), "not a zip");
		var mods = new GameTestHostMods(() -> temp.resolve("cache"), (uri, target, max) -> fail("no download"));
		for (String path : List.of("libs/library.jar", "libs/neo.jar", "libs/broken.jar"))
			assertEquals("GAMETEST_HOST_MOD_INVALID", assertThrows(GameTestSupport.TestSetupException.class,
					() -> mods.resolve(root, List.of(new GameTestHostMods.Entry(path, null, null)), "fabric", line -> {})).code(), path);
		assertEquals("GAMETEST_HOST_MOD_MISSING", assertThrows(GameTestSupport.TestSetupException.class,
				() -> mods.resolve(root, List.of(new GameTestHostMods.Entry("libs/absent.jar", null, null)), "fabric", line -> {})).code());
		var neo = mods.resolve(root, List.of(new GameTestHostMods.Entry("libs/neo.jar", null, null)), "neoforge", line -> {});

		Path hostMods = temp.resolve("host/run/mods");
		jar(hostMods.resolve("neo.jar"), "META-INF/neoforge.mods.toml", "tested");
		assertEquals("GAMETEST_HOST_MOD_CONFLICT", assertThrows(GameTestSupport.TestSetupException.class,
				() -> GameTestHostMods.deploy(neo, hostMods)).code());
		Files.delete(hostMods.resolve("neo.jar"));
		var deployed = GameTestHostMods.deploy(neo, hostMods).getFirst();
		assertEquals(WorkspaceExecutionSnapshot.sha256(root.resolve("libs/neo.jar")), deployed.sha256());
		assertEquals("{\"source\":\"project\",\"path\":\"libs/neo.jar\",\"fileName\":\"neo.jar\",\"sha256\":\"" + deployed.sha256() + "\"}",
				deployed.toJson().toString());
	}

	@Test void downloadsThroughTheHttpsProxyGradleIsGiven() throws Exception {
		Path home = temp.resolve("gradle-home");
		assertNull(GameTestHostMods.gradleProxy(home));
		write(home.resolve("gradle.properties"), "systemProp.http.proxyHost=127.0.0.9\nsystemProp.https.proxyHost=127.0.0.1\n"
				+ "systemProp.https.proxyPort=3066\nsystemProp.https.nonProxyHosts=localhost|*.internal.example\n");
		var selector = GameTestHostMods.gradleProxy(home);
		assertEquals(List.of(new java.net.Proxy(java.net.Proxy.Type.HTTP, java.net.InetSocketAddress.createUnresolved("127.0.0.1", 3066))),
				selector.select(URI.create("https://maven.example.me/a.jar")));
		assertEquals(List.of(java.net.Proxy.NO_PROXY), selector.select(URI.create("https://repo.internal.example/a.jar")));
		assertEquals(List.of(java.net.Proxy.NO_PROXY), selector.select(URI.create("https://localhost/a.jar")));
		write(home.resolve("gradle.properties"), "systemProp.http.proxyHost=127.0.0.9\n");
		assertNull(GameTestHostMods.gradleProxy(home), "only the HTTPS proxy applies to https repositories");
	}

	/** Gradle module metadata with API, runtime and shadowed runtime variants, like Loom's publications. */
	private static String module(String runtimeSha256, String shadowBundling) {
		String variant = """
				{"name": "%s", "attributes": {"org.gradle.category": "library", "org.gradle.dependency.bundling": "%s", "org.gradle.usage": "%s"},
				 "files": [{"name": "%s", "url": "%s", "sha256": "%s"}]}""";
		return "{\"formatVersion\": \"1.1\", \"variants\": ["
				+ variant.formatted("apiElements", "external", "java-api", "config-fabric-15.0.140-fabric.jar", "config-fabric-15.0.140-fabric.jar", runtimeSha256) + ","
				+ variant.formatted("runtimeElements", "external", "java-runtime", "config-fabric-15.0.140-fabric.jar", "config-fabric-15.0.140-fabric.jar", runtimeSha256) + ","
				+ variant.formatted("shadowRuntimeElements", shadowBundling, "java-runtime", "config-fabric-15.0.140-shadow.jar", "config-fabric-15.0.140-shadow.jar", "1".repeat(64))
				+ "]}";
	}

	private static GameTestSupport.Configuration configure(Path root, String hostMods) throws Exception {
		write(root.resolve(GameTestSupport.CONFIG_FILE), "{\"schemaVersion\":\"1.0\",\"mode\":\"packaged_jar\",\"hostMods\":" + hostMods + "}");
		return GameTestSupport.configuration(root);
	}

	private static void write(Path path, String text) throws Exception {
		Files.createDirectories(path.getParent());
		Files.writeString(path, text);
	}

	private static void jar(Path path, String entry, String text) throws IOException {
		Files.createDirectories(path.getParent());
		try (var zip = new ZipOutputStream(Files.newOutputStream(path))) {
			zip.putNextEntry(new ZipEntry(entry));
			zip.write(text.getBytes(StandardCharsets.UTF_8));
			zip.closeEntry();
		}
	}
}
