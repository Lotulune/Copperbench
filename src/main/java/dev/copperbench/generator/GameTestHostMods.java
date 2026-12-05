package dev.copperbench.generator;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Mods a packaged-JAR acceptance host loads beside the tested JAR (ADR-0021 decision 1). Each one is listed in
 * {@code copperbench-tests.json} as a JAR inside the project or as a Maven coordinate with its repository. Nothing is
 * resolved transitively or read from the project's build, and the verification record names each file's source and
 * SHA-256.
 */
public final class GameTestHostMods {
	public static final String FIELD = "hostMods";
	static final int MAX_ENTRIES = 64;
	static final long MAX_BYTES = 256L * 1024 * 1024;
	private static final Pattern COORDINATE_PART = Pattern.compile("[A-Za-z0-9_][A-Za-z0-9_.+-]{0,127}");

	/** One configured entry: a project JAR ({@code path}) or a Maven artifact ({@code maven} and {@code repository}). */
	public record Entry(String path, String maven, String repository) {
		public String source() { return path != null ? "project" : "maven"; }
		public String label() { return path != null ? path : maven; }

		/** The repository folder that holds this version's files. */
		URI versionDirectory() {
			String[] parts = maven.split(":");
			return URI.create(repository + parts[0].replace('.', '/') + "/" + parts[1] + "/" + parts[2] + "/");
		}

		/** The Maven-layout file name; used with a classifier, or when the version publishes no Gradle module metadata. */
		String mavenFileName() {
			String[] parts = maven.split(":");
			return parts[1] + "-" + parts[2] + (parts.length == 4 ? "-" + parts[3] : "") + ".jar";
		}

		/** Gradle module metadata, which names the runtime file; a classifier selects a file directly, as in Gradle. */
		URI moduleUri() {
			String[] parts = maven.split(":");
			return parts.length == 4 ? null : versionDirectory().resolve(parts[1] + "-" + parts[2] + ".module");
		}
	}

	/** The repository file chosen for a Maven entry, and the SHA-256 its metadata states, if any. */
	record Artifact(URI uri, String fileName, String sha256) {}

	/** A configured mod's local file before it is copied into a host. */
	public record Resolved(Entry entry, Path file) {}

	/** A mod copied into the host's {@code run/mods}. */
	public record Deployed(Entry entry, Path path, String sha256) {
		public JsonObject toJson() {
			JsonObject value = new JsonObject();
			value.addProperty("source", entry.source());
			if (entry.path() != null) value.addProperty("path", entry.path());
			else { value.addProperty("coordinate", entry.maven()); value.addProperty("repository", entry.repository()); }
			value.addProperty("fileName", path.getFileName().toString());
			value.addProperty("sha256", sha256);
			return value;
		}
	}

	/**
	 * Downloads one repository file to a new local file, refusing more than {@code maxBytes}. A missing file is a
	 * {@link java.io.FileNotFoundException}.
	 */
	@FunctionalInterface public interface Fetcher {
		void fetch(URI uri, Path target, long maxBytes) throws IOException, InterruptedException;
	}

	private final Supplier<Path> cache;
	private final Fetcher fetcher;

	public GameTestHostMods(Supplier<Path> cache, Fetcher fetcher) {
		this.cache = Objects.requireNonNull(cache);
		this.fetcher = Objects.requireNonNull(fetcher);
	}

	/** Like {@link #system(Supplier)} with the product's Gradle user home. */
	public static GameTestHostMods system() {
		return system(() -> Path.of(WorkspaceExecutionEnvironment.gradleHome(System.getenv(),
				net.mcreator.io.UserFolderManager.getGradleHome().toPath())));
	}

	/**
	 * Downloads into the product's cache folder over HTTPS, through the HTTPS proxy that {@code gradleUserHome}'s
	 * {@code gradle.properties} gives Gradle, so a repository the project's build reaches is reached the same way. A
	 * cached file is reused without network access.
	 */
	public static GameTestHostMods system(Supplier<Path> gradleUserHome) {
		return new GameTestHostMods(() -> net.mcreator.io.UserFolderManager.getCacheFolder().toPath().resolve("gametest-host-mods"),
				(uri, target, maxBytes) -> download(uri, target, maxBytes, gradleProxy(gradleUserHome.get())));
	}

	/** {@code systemProp.https.proxyHost}, {@code proxyPort} and {@code nonProxyHosts} as Gradle reads them; null without a proxy. */
	static java.net.ProxySelector gradleProxy(Path gradleUserHome) {
		var properties = new java.util.Properties();
		Path file = gradleUserHome.resolve("gradle.properties");
		try {
			if (!Files.isRegularFile(file) || Files.size(file) > 1024 * 1024) return null;
			try (var reader = Files.newBufferedReader(file, StandardCharsets.ISO_8859_1)) { properties.load(reader); }
		} catch (IOException | IllegalArgumentException unreadable) {
			return null;
		}
		String host = properties.getProperty("systemProp.https.proxyHost", "").strip();
		if (host.isEmpty()) return null;
		int port;
		try { port = Integer.parseInt(properties.getProperty("systemProp.https.proxyPort", "443").strip()); }
		catch (NumberFormatException invalid) { return null; }
		List<Pattern> direct = java.util.Arrays.stream(properties.getProperty("systemProp.https.nonProxyHosts",
						properties.getProperty("systemProp.http.nonProxyHosts", "")).split("\\|"))
				.map(String::strip).filter(pattern -> !pattern.isEmpty())
				.map(pattern -> Pattern.compile(java.util.Arrays.stream(pattern.split("\\*", -1)).map(Pattern::quote)
						.collect(java.util.stream.Collectors.joining(".*")), Pattern.CASE_INSENSITIVE)).toList();
		var proxy = new java.net.Proxy(java.net.Proxy.Type.HTTP, java.net.InetSocketAddress.createUnresolved(host, port));
		return new java.net.ProxySelector() {
			@Override public List<java.net.Proxy> select(URI uri) {
				String target = uri.getHost() == null ? "" : uri.getHost();
				return direct.stream().anyMatch(pattern -> pattern.matcher(target).matches()) ? List.of(java.net.Proxy.NO_PROXY) : List.of(proxy);
			}

			@Override public void connectFailed(URI uri, java.net.SocketAddress address, IOException failure) {
			}
		};
	}

	static List<Entry> parse(Path root, JsonElement value) throws IOException {
		if (!value.isJsonArray()) throw new IllegalArgumentException("hostMods must be an array");
		JsonArray array = value.getAsJsonArray();
		if (array.size() > MAX_ENTRIES) throw new IllegalArgumentException("hostMods lists at most " + MAX_ENTRIES + " mods");
		List<Entry> entries = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		for (JsonElement element : array) {
			if (!element.isJsonObject()) throw new IllegalArgumentException(shape());
			JsonObject item = element.getAsJsonObject();
			Entry entry;
			if (item.keySet().equals(Set.of("path"))) entry = new Entry(projectPath(root, text(item, "path")), null, null);
			else if (item.keySet().equals(Set.of("maven", "repository")))
				entry = new Entry(null, coordinate(text(item, "maven")), repository(text(item, "repository")));
			else throw new IllegalArgumentException(shape());
			if (!seen.add(entry.source() + " " + entry.label())) throw new IllegalArgumentException("hostMods lists " + entry.label() + " twice");
			entries.add(entry);
		}
		return List.copyOf(entries);
	}

	/** Each entry's local file: project JARs from the frozen copy, Maven artifacts from the cache or their repository. */
	public List<Resolved> resolve(Path snapshot, List<Entry> entries, String loader, Consumer<String> log)
			throws IOException, InterruptedException {
		List<Resolved> resolved = new ArrayList<>();
		for (Entry entry : entries) {
			Path file;
			if (entry.path() != null) {
				file = GameTestSupport.safePath(snapshot, entry.path());
				if (!Files.isRegularFile(file)) throw new GameTestSupport.TestSetupException("GAMETEST_HOST_MOD_MISSING",
						"hostMods names " + entry.path() + ", which is not a file in the project");
			} else file = cached(entry, log);
			requireMod(file, loader, entry.label());
			resolved.add(new Resolved(entry, file));
		}
		return List.copyOf(resolved);
	}

	/** Copies resolved mods into {@code mods}; a name already there, such as the tested JAR's, is a conflict. */
	static List<Deployed> deploy(List<Resolved> resolved, Path mods) throws IOException {
		List<Deployed> deployed = new ArrayList<>();
		for (Resolved mod : resolved) {
			Path target = mods.resolve(mod.file().getFileName().toString());
			WorkspaceExecutionSnapshot.rejectLinks(target);
			if (Files.exists(target)) throw new GameTestSupport.TestSetupException("GAMETEST_HOST_MOD_CONFLICT",
					"hostMods entry " + mod.entry().label() + " would replace " + target.getFileName() + " in the host");
			Files.copy(mod.file(), target);
			String sha256 = WorkspaceExecutionSnapshot.sha256(target);
			if (!sha256.equals(WorkspaceExecutionSnapshot.sha256(mod.file())))
				throw new IOException("Deployed host mod differs from its source: " + mod.entry().label());
			deployed.add(new Deployed(mod.entry(), target, sha256));
		}
		return List.copyOf(deployed);
	}

	private Path cached(Entry entry, Consumer<String> log) throws IOException, InterruptedException {
		Path directory = cache.get().toAbsolutePath().normalize().resolve(key(entry.repository() + "\n" + entry.maven()));
		Path receipt = directory.resolve("receipt.json");
		WorkspaceExecutionSnapshot.rejectLinks(directory);
		Path reused = reusable(directory, receipt);
		if (reused != null) return reused;
		Files.createDirectories(directory);
		Path part = directory.resolve(".part-" + UUID.randomUUID());
		try {
			Artifact artifact = locate(entry, part);
			log.accept("Downloading host mod " + entry.maven() + " from " + artifact.uri());
			fetch(entry, artifact.uri(), part, MAX_BYTES);
			String sha256 = WorkspaceExecutionSnapshot.sha256(part);
			if (artifact.sha256() != null && !artifact.sha256().equalsIgnoreCase(sha256))
				throw new GameTestSupport.TestSetupException("GAMETEST_HOST_MOD_UNAVAILABLE", "The download of " + entry.maven()
						+ " does not match the SHA-256 in its Gradle module metadata");
			Path file = directory.resolve(artifact.fileName());
			Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
			JsonObject value = new JsonObject();
			value.addProperty("coordinate", entry.maven()); value.addProperty("repository", entry.repository());
			value.addProperty("uri", artifact.uri().toString()); value.addProperty("fileName", artifact.fileName());
			value.addProperty("sha256", sha256);
			Files.writeString(receipt, value + "\n", StandardCharsets.UTF_8);
			return file;
		} finally {
			Files.deleteIfExists(part);
		}
	}

	/** A cached download whose content still matches its receipt; anything else is downloaded again. */
	private static Path reusable(Path directory, Path receipt) throws IOException {
		if (!Files.isRegularFile(receipt)) return null;
		try {
			JsonObject recorded = com.google.gson.JsonParser.parseString(Files.readString(receipt)).getAsJsonObject();
			Path file = directory.resolve(fileName(recorded.get("fileName").getAsString()));
			return Files.isRegularFile(file) && recorded.get("sha256").getAsString().equals(WorkspaceExecutionSnapshot.sha256(file)) ? file : null;
		} catch (RuntimeException unreadable) {
			return null;
		}
	}

	/** Reads the version's Gradle module metadata, the way Gradle itself picks the file, before the Maven-layout name. */
	private Artifact locate(Entry entry, Path scratch) throws IOException, InterruptedException {
		URI module = entry.moduleUri();
		if (module != null) {
			try {
				fetch(entry, module, scratch, 4L * 1024 * 1024);
				return moduleArtifact(entry, Files.readString(scratch));
			} catch (java.io.FileNotFoundException absent) {
				// Published without Gradle module metadata: the Maven layout names the main JAR.
			} finally {
				Files.deleteIfExists(scratch);
			}
		}
		return new Artifact(entry.versionDirectory().resolve(entry.mavenFileName()), entry.mavenFileName(), null);
	}

	/**
	 * The one runtime library variant Gradle's Java consumers select: {@code java-runtime} usage, preferring
	 * {@code external} bundling over a shadowed copy. Its single JAR must sit in the same repository folder.
	 */
	static Artifact moduleArtifact(Entry entry, String json) throws IOException {
		List<JsonObject> runtime = new ArrayList<>();
		try {
			for (JsonElement element : com.google.gson.JsonParser.parseString(json).getAsJsonObject().getAsJsonArray("variants")) {
				JsonObject variant = element.getAsJsonObject();
				JsonObject attributes = variant.has("attributes") ? variant.getAsJsonObject("attributes") : new JsonObject();
				if ("java-runtime".equals(attribute(attributes, "org.gradle.usage")) && !variant.has("available-at")
						&& List.of("library", "").contains(attribute(attributes, "org.gradle.category")))
					runtime.add(variant);
			}
			if (runtime.size() > 1) runtime = runtime.stream()
					.filter(variant -> List.of("external", "").contains(attribute(variant.getAsJsonObject("attributes"), "org.gradle.dependency.bundling"))).toList();
			if (runtime.size() != 1) throw new GameTestSupport.TestSetupException("GAMETEST_HOST_MOD_UNAVAILABLE", entry.maven()
					+ " publishes " + runtime.size() + " runtime variants in its Gradle module metadata; add the JAR's classifier as group:artifact:version:classifier");
			List<JsonObject> jars = runtime.getFirst().getAsJsonArray("files").asList().stream().map(JsonElement::getAsJsonObject)
					.filter(file -> file.get("name").getAsString().endsWith(".jar")).toList();
			if (jars.size() != 1) throw new GameTestSupport.TestSetupException("GAMETEST_HOST_MOD_UNAVAILABLE", entry.maven()
					+ "'s runtime variant has " + jars.size() + " JAR files; add the JAR's classifier as group:artifact:version:classifier");
			// A plain file name keeps the download in this version's folder of the same repository.
			String url = fileName(jars.getFirst().get("url").getAsString()), name = fileName(jars.getFirst().get("name").getAsString());
			return new Artifact(entry.versionDirectory().resolve(url), name,
					jars.getFirst().has("sha256") ? jars.getFirst().get("sha256").getAsString() : null);
		} catch (RuntimeException invalid) {
			throw new GameTestSupport.TestSetupException("GAMETEST_HOST_MOD_UNAVAILABLE", entry.maven() + " has unreadable Gradle module metadata");
		}
	}

	private void fetch(Entry entry, URI uri, Path target, long maxBytes) throws IOException, InterruptedException {
		try {
			fetcher.fetch(uri, target, maxBytes);
		} catch (GameTestSupport.TestSetupException failure) {
			throw failure;
		} catch (java.io.FileNotFoundException missing) {
			if (uri.equals(entry.moduleUri())) throw missing;
			throw new GameTestSupport.TestSetupException("GAMETEST_HOST_MOD_UNAVAILABLE", entry.maven() + " was not found at " + uri);
		} catch (IOException failure) {
			throw new GameTestSupport.TestSetupException("GAMETEST_HOST_MOD_UNAVAILABLE", "Could not download " + entry.maven()
					+ " from " + uri + ": " + failure.getMessage());
		}
	}

	private static String attribute(JsonObject attributes, String name) {
		return attributes.has(name) ? attributes.get(name).getAsString() : "";
	}

	private static String fileName(String name) {
		if (!name.matches("[A-Za-z0-9_][A-Za-z0-9_.+-]{0,200}\\.jar")) throw new IllegalArgumentException("Unexpected JAR name " + name);
		return name;
	}

	private static String key(String value) {
		try {
			byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
			return java.util.HexFormat.of().formatHex(digest).substring(0, 32);
		} catch (java.security.NoSuchAlgorithmException missing) {
			throw new IllegalStateException(missing);
		}
	}

	private static void requireMod(Path file, String loader, String label) throws IOException {
		try (var jar = new java.util.zip.ZipFile(file.toFile())) {
			boolean mod = loader.equals("fabric") ? jar.getEntry("fabric.mod.json") != null
					: jar.getEntry("META-INF/neoforge.mods.toml") != null || jar.getEntry("META-INF/mods.toml") != null;
			if (!mod) throw new GameTestSupport.TestSetupException("GAMETEST_HOST_MOD_INVALID",
					"hostMods entry " + label + " is not a " + loader + " mod JAR");
		} catch (java.util.zip.ZipException invalid) {
			throw new GameTestSupport.TestSetupException("GAMETEST_HOST_MOD_INVALID", "hostMods entry " + label + " is not a JAR");
		}
	}

	private static void download(URI uri, Path target, long maxBytes, java.net.ProxySelector proxy) throws IOException, InterruptedException {
		var builder = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30)).followRedirects(HttpClient.Redirect.NORMAL);
		if (proxy != null) builder.proxy(proxy);
		try (HttpClient client = builder.build()) {
			HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofMinutes(5))
					.header("User-Agent", "Copperbench").GET().build();
			HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
			try (InputStream body = response.body()) {
				if (response.statusCode() == 404) throw new java.io.FileNotFoundException(uri.toString());
				if (response.statusCode() != 200) throw new GameTestSupport.TestSetupException("GAMETEST_HOST_MOD_UNAVAILABLE",
						"The repository answered HTTP " + response.statusCode() + " for " + uri);
				if (response.headers().firstValueAsLong("Content-Length").orElse(0) > maxBytes) throw tooLarge(uri);
				try (OutputStream output = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
					byte[] buffer = new byte[64 * 1024];
					long total = 0;
					for (int read; (read = body.read(buffer)) >= 0; ) {
						total += read;
						if (total > maxBytes) throw tooLarge(uri);
						output.write(buffer, 0, read);
					}
				}
			}
		}
	}

	private static GameTestSupport.TestSetupException tooLarge(URI uri) {
		return new GameTestSupport.TestSetupException("GAMETEST_HOST_MOD_UNAVAILABLE", uri + " is larger than 256 MiB");
	}

	private static String projectPath(Path root, String path) throws IOException {
		Path resolved = GameTestSupport.safePath(root, path);
		if (!path.toLowerCase(Locale.ROOT).endsWith(".jar")) throw new IllegalArgumentException("hostMods path " + path + " is not a .jar file");
		if (WorkspaceExecutionSnapshot.excluded(root.toAbsolutePath().normalize(), root.toAbsolutePath().normalize().relativize(resolved)))
			throw new IllegalArgumentException("hostMods path " + path + " is in a folder the frozen build does not copy (such as build, run or .gradle)");
		return path;
	}

	private static String coordinate(String value) {
		String[] parts = value.split(":", -1);
		if ((parts.length != 3 && parts.length != 4) || java.util.Arrays.stream(parts)
				.anyMatch(part -> !COORDINATE_PART.matcher(part).matches() || part.contains("..")))
			throw new IllegalArgumentException("hostMods maven must be group:artifact:version or group:artifact:version:classifier: " + value);
		return value;
	}

	private static String repository(String value) {
		URI uri;
		try { uri = new URI(value); }
		catch (java.net.URISyntaxException invalid) { throw new IllegalArgumentException("hostMods repository is not a URL: " + value); }
		if (value.length() > 512 || !"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getRawUserInfo() != null
				|| uri.getRawQuery() != null || uri.getRawFragment() != null)
			throw new IllegalArgumentException("hostMods repository must be an https URL without credentials, query or fragment: " + value);
		return value.endsWith("/") ? value : value + "/";
	}

	private static String text(JsonObject item, String key) {
		JsonElement value = item.get(key);
		if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString() || value.getAsString().isBlank())
			throw new IllegalArgumentException("hostMods " + key + " must be a non-empty string");
		return value.getAsString();
	}

	private static String shape() {
		return "Each hostMods entry is {\"path\": \"<JAR in the project>\"} or {\"maven\": \"group:artifact:version\", \"repository\": \"https://...\"}";
	}

}
