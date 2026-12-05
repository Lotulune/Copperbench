package dev.copperbench.assets;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.copperbench.core.workspace.project.GradleProjectWorkspaceSession;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.FileVisitResult;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Read-only asset catalog and reference graph service for a workspace. In an adopted Gradle project whose mod is an
 * included module (ADR-0021), that module's {@code src/main/resources/assets} and {@code src/main/resources/data} are
 * asset roots as well as the root project's folders.
 */
public final class AssetWorkspaceService {
	private static final String RESOURCES = "src/main/resources/";
	private static final List<Path> ASSET_ROOTS = List.of(Path.of("assets"), Path.of("models"),
			Path.of("resourcepacks"), Path.of("src/main/resources/assets"), Path.of("src/main/assets"),
			Path.of("src/main/resources/data"), Path.of("src/main/data"));
	private static final Pattern BBMODEL = Pattern.compile("(?:models/|assets/|src/main/resources/assets/)[a-z0-9_./-]+\\.bbmodel");
	private static final Set<String> RESOURCE_PREFIXES = Set.of("textures/", "models/", "animations/", "sounds/",
			"lang/", "blockstates/", "items/", "font/", "shaders/");
	private static final Set<String> KNOWN_EXTENSIONS = Set.of(".json", ".png", ".jpg", ".jpeg", ".ogg", ".wav",
			".bbmodel", ".mcmeta", ".zip", ".lang");
	private static final Pattern URI = Pattern.compile("^[a-z][a-z0-9+.-]*://.*$", Pattern.CASE_INSENSITIVE);

	private final Path root;
	/** The mod module's folder with a trailing slash, such as {@code mod/}; empty when the root project is the mod. */
	private final String module;
	private final List<Path> assetRoots;

	public AssetWorkspaceService(Path workspaceRoot) {
		Objects.requireNonNull(workspaceRoot, "workspaceRoot");
		try {
			root = workspaceRoot.toRealPath();
		} catch (IOException exception) {
			throw new AssetPathViolationException("Asset workspace does not exist: " + workspaceRoot);
		}
		if (!Files.isDirectory(root))
			throw new AssetPathViolationException("Asset workspace is not a directory: " + workspaceRoot);
		String directory = GradleProjectWorkspaceSession.modModuleDirectory(root);
		module = directory.isEmpty() ? "" : directory + "/";
		List<Path> roots = new ArrayList<>(ASSET_ROOTS);
		if (!module.isEmpty()) {
			roots.add(Path.of(module + RESOURCES + "assets"));
			roots.add(Path.of(module + RESOURCES + "data"));
		}
		assetRoots = List.copyOf(roots);
	}

	public Path workspaceRoot() {
		return root;
	}

	/**
	 * The folder of the adopted project's included module that is the mod, such as {@code mod} (ADR-0021); empty
	 * when the root project is the mod and for generated workspaces.
	 */
	public String modModuleDirectory() {
		return module.isEmpty() ? "" : module.substring(0, module.length() - 1);
	}

	/** Where the mod's own game resources live: {@code src/main/resources/}, under the mod module when there is one. */
	public String modResourceRoot() {
		return module + RESOURCES;
	}

	/** Folders whose {@code assets/} tree supplies namespaced resources, searched after the referring file's own folder. */
	List<String> resourceRoots() {
		return module.isEmpty() ? List.of(RESOURCES, "src/main/", "") : List.of(module + RESOURCES, RESOURCES, "src/main/", "");
	}

	/** Whether a normalized workspace-relative path is inside an asset root, so the asset tools may index, import or move it. */
	boolean isKnownAssetPath(String relative) {
		return relative.startsWith("assets/") || relative.startsWith("models/")
				|| relative.startsWith("resourcepacks/") || relative.startsWith("src/main/resources/assets/")
				|| relative.startsWith("src/main/assets/") || relative.equals("pack.mcmeta")
				|| relative.equals("pack.png") || relative.equals("src/main/pack.mcmeta")
				|| relative.equals("src/main/pack.png") || isDataAsset(relative)
				|| !module.isEmpty() && (relative.startsWith(module + RESOURCES + "assets/")
						|| relative.startsWith(module + RESOURCES + "data/") && relative.toLowerCase(Locale.ROOT).endsWith(".nbt"));
	}

	/** Whether a Blockbench project may be kept at this path: under {@code models/}, {@code assets/} or a resources assets folder. */
	boolean isBbmodelPath(String relative) {
		String path = !module.isEmpty() && relative.startsWith(module + RESOURCES + "assets/") ? relative.substring(module.length()) : relative;
		return BBMODEL.matcher(path).matches();
	}

	/** Lists supported files from known asset roots in deterministic workspace-relative path order. */
	public List<AssetDescriptor> list() {
		List<AssetDescriptor> assets = new ArrayList<>();
		try {
			Files.walkFileTree(root, new SimpleFileVisitor<>() {
				@Override public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
					Path relative = root.relativize(directory);
					return directory.equals(root) || assetRoots.stream().anyMatch(assetRoot ->
							assetRoot.startsWith(relative) || relative.startsWith(assetRoot))
							? FileVisitResult.CONTINUE : FileVisitResult.SKIP_SUBTREE;
				}
				@Override public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
					if (isAssetPath(file) && Files.isRegularFile(file)) assets.add(descriptor(file));
					return FileVisitResult.CONTINUE;
				}
			});
			return assets.stream().sorted(Comparator.comparing(AssetDescriptor::relativePath)).toList();
		} catch (IOException exception) {
			throw new IllegalStateException("Asset workspace could not be scanned", exception);
		}
	}

	private boolean isAssetPath(Path path) {
		return isKnownAssetPath(root.relativize(path).toString().replace('\\', '/'));
	}

	/**
	 * Structure templates are the binary data files that have no editor of their own; data JSON stays source.
	 * This covers the root folders; {@link #isKnownAssetPath} adds the mod module's.
	 */
	static boolean isDataAsset(String relative) {
		return (relative.startsWith("src/main/resources/data/") || relative.startsWith("src/main/data/"))
				&& relative.toLowerCase(Locale.ROOT).endsWith(".nbt");
	}

	/** Alias used by query adapters that expose the catalog as an asset collection. */
	public List<AssetDescriptor> assets() {
		return list();
	}

	public List<AssetDescriptor> search(String query, AssetCategory category) {
		String normalizedQuery = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
		return list().stream().filter(asset -> category == null || asset.category() == category)
				.filter(asset -> normalizedQuery.isEmpty() || asset.relativePath().toLowerCase(Locale.ROOT).contains(normalizedQuery)
						|| asset.id().contains(normalizedQuery))
				.toList();
	}

	public List<AssetDescriptor> search(String query) {
		return search(query, null);
	}

	public Optional<AssetDescriptor> findById(String id) {
		if (id == null || id.isBlank())
			return Optional.empty();
		return list().stream().filter(asset -> asset.id().equals(id)).findFirst();
	}

	public Optional<AssetDescriptor> findByRelativePath(String relativePath) {
		String normalized = relativePath == null ? "" : relativePath.replace('\\', '/');
		return list().stream().filter(asset -> asset.relativePath().equals(normalized)).findFirst();
	}

	/** Resolves a task path only when it remains inside this workspace and points at a regular file. */
	public Path resolveAuthorizedPath(String relativePath) {
		if (relativePath == null || relativePath.isBlank())
			throw new AssetPathViolationException("Asset path must not be blank");
		Path requested;
		try {
			requested = Path.of(relativePath);
		} catch (RuntimeException exception) {
			throw new AssetPathViolationException("Asset path is invalid");
		}
		if (requested.isAbsolute())
			throw new AssetPathViolationException("Absolute asset paths are not authorized");
		Path normalized = root.resolve(requested).normalize();
		if (!normalized.startsWith(root))
			throw new AssetPathViolationException("Asset path escapes the workspace");
		try {
			Path real = normalized.toRealPath();
			if (!real.startsWith(root) || !Files.isRegularFile(real))
				throw new AssetPathViolationException("Asset path is not an authorized file");
			return real;
		} catch (IOException exception) {
			throw new AssetPathViolationException("Asset path does not exist");
		}
	}

	public Path resolveAsset(String relativePath) {
		return resolveAuthorizedPath(relativePath);
	}

	public AssetReferenceGraph referenceGraph() {
		LocalResourceIndex externalResources = LocalResourceIndex.discover(root);
		List<AssetDescriptor> assets = list();
		MinecraftModelResolver modelResolver = new MinecraftModelResolver(this, externalResources, assets);
		Map<String, JsonObject> models = new HashMap<>();
		Map<String, AssetDescriptor> byPath = new HashMap<>();
		for (AssetDescriptor asset : assets)
			byPath.put(asset.relativePath(), asset);
		List<AssetReference> references = new ArrayList<>();
		List<AssetDiagnostic> diagnostics = new ArrayList<>();
		for (AssetDescriptor source : assets) {
			if (!isStructured(source.relativePath()))
				continue;
			Path file = root.resolve(source.relativePath());
			try {
				JsonElement document = JsonParser.parseString(Files.readString(file));
				if (source.relativePath().toLowerCase(Locale.ROOT).endsWith(".bbmodel"))
					collectBbmodel(source, BbmodelDocument.parse(document.getAsJsonObject()), byPath, references, diagnostics);
				else if (MinecraftRenderReferences.isDocument(source.relativePath(), "items")
						|| MinecraftRenderReferences.isDocument(source.relativePath(), "blockstates")) {
					var collector = new MinecraftRenderReferences(source.relativePath(), reference -> addReference(source,
							new ReferenceCandidate(reference.value(), "models/", reference.pointer()), byPath,
							references, diagnostics, externalResources, modelResolver), diagnostics::add);
					if (MinecraftRenderReferences.isDocument(source.relativePath(), "items")) collector.item(document);
					else collector.blockstate(document);
				}
				else {
					if (MinecraftModelResolver.modelId(source.relativePath()) != null && document.isJsonObject())
						models.put(source.relativePath(), document.getAsJsonObject());
					collectStrings(document, null, "",
							candidate -> addReference(source, candidate, byPath, references, diagnostics, externalResources, modelResolver));
				}
			} catch (Exception exception) {
				diagnostics.add(new AssetDiagnostic("INVALID_ASSET_DOCUMENT", AssetDiagnostic.Severity.ERROR,
						source.relativePath(), null, "Asset document is not valid JSON"));
			}
		}
		Set<String> parentTemplates = new HashSet<>();
		Set<String> renderedModels = new HashSet<>();
		for (AssetReference reference : references) {
			if (reference.sourcePointer().equals("/parent")) parentTemplates.add(reference.targetPath());
			else if ("models/".equals(reference.expectedPrefix())) renderedModels.add(reference.targetPath());
		}
		for (var entry : models.entrySet()) {
			try {
				var inspected = modelResolver.inspect(MinecraftModelResolver.modelId(entry.getKey()), entry.getValue(),
						entry.getKey(), !parentTemplates.contains(entry.getKey()) || renderedModels.contains(entry.getKey()));
				for (var issue : inspected.issues()) {
					boolean alreadyReported = diagnostics.stream().anyMatch(existing -> existing.sourcePath().equals(entry.getKey())
							&& existing.code().equals(issue.code()) && existing.sourcePointer().equals(issue.pointer())
							&& Objects.equals(existing.targetPath(), issue.target()));
					if (!alreadyReported) diagnostics.add(new AssetDiagnostic(issue.code(), issue.unverified()
							? AssetDiagnostic.Severity.WARNING : AssetDiagnostic.Severity.ERROR, entry.getKey(), issue.target(),
							issue.message(), issue.pointer()));
				}
			} catch (IllegalArgumentException exception) {
				diagnostics.add(new AssetDiagnostic("INVALID_RESOURCE_NAME", AssetDiagnostic.Severity.ERROR,
						entry.getKey(), null, "Model path is not a valid Minecraft resource identifier"));
			}
		}
		references.sort(Comparator.comparing(AssetReference::sourcePath).thenComparing(AssetReference::targetPath));
		diagnostics.sort(Comparator.comparing(AssetDiagnostic::sourcePath).thenComparing(diagnostic ->
				diagnostic.targetPath() == null ? "" : diagnostic.targetPath()).thenComparing(AssetDiagnostic::code));
		return new AssetReferenceGraph(assets, references, diagnostics);
	}

	public AssetReferenceGraph buildReferenceGraph() {
		return referenceGraph();
	}

	List<AssetDiagnostic> bbmodelDiagnostics(AssetDescriptor source, BbmodelDocument model) {
		Map<String, AssetDescriptor> byPath = new HashMap<>();
		list().forEach(asset -> byPath.put(asset.relativePath(), asset));
		List<AssetDiagnostic> diagnostics = new ArrayList<>();
		collectBbmodel(source, model, byPath, new ArrayList<>(), diagnostics);
		return List.copyOf(diagnostics);
	}

	private void collectBbmodel(AssetDescriptor source, BbmodelDocument model, Map<String, AssetDescriptor> byPath,
			List<AssetReference> references, List<AssetDiagnostic> diagnostics) {
		for (var issue : model.issues()) diagnostics.add(new AssetDiagnostic(issue.code(),
				issue.code().endsWith("REVIEW_REQUIRED") ? AssetDiagnostic.Severity.WARNING : AssetDiagnostic.Severity.ERROR,
				source.relativePath(), issue.location(), "Blockbench structure requires review: " + issue.location()));
		for (var texture : model.textures()) {
			boolean embedded = texture.images().stream().anyMatch(image -> image.kind() == BbmodelDocument.ReferenceKind.EMBEDDED
					&& !image.value().equals("invalid"));
			boolean resolved = false;
			List<AssetDiagnostic> unresolved = new ArrayList<>();
			for (var image : texture.images()) {
				if (image.kind() == BbmodelDocument.ReferenceKind.EMBEDDED) continue;
				String targetPath;
				if (image.kind() == BbmodelDocument.ReferenceKind.EXTERNAL_URI) {
					unresolved.add(new AssetDiagnostic("EXTERNAL_ASSET_REFERENCE", AssetDiagnostic.Severity.WARNING,
							source.relativePath(), image.value(), "External image cannot be verified in this workspace"));
					continue;
				}
				try {
					if (image.kind() == BbmodelDocument.ReferenceKind.RESOURCE_ID)
						targetPath = normalizeReference(image.value(), source.relativePath(), "textures/");
					else {
						Path path = Path.of(image.value());
						if (!path.isAbsolute()) path = root.resolve(source.relativePath()).getParent().resolve(path);
						path = path.normalize();
						// Never read files outside the workspace, including through symlinks.
						if (!path.startsWith(root) || (Files.exists(path) && !path.toRealPath().startsWith(root))
								|| image.value().matches("^[a-zA-Z]:/.*") && !Path.of(image.value()).isAbsolute()) {
							unresolved.add(new AssetDiagnostic("EXTERNAL_ASSET_REFERENCE", AssetDiagnostic.Severity.WARNING,
									source.relativePath(), image.value(), "Texture file is outside the workspace; availability is unknown"));
							continue;
						}
						targetPath = root.relativize(path).toString().replace('\\', '/');
					}
				} catch (RuntimeException | IOException exception) {
					unresolved.add(new AssetDiagnostic("REFERENCE_PATH_ESCAPE", AssetDiagnostic.Severity.ERROR,
							source.relativePath(), image.value(), "Invalid Blockbench image path"));
					continue;
				}
				AssetDescriptor target = byPath.get(targetPath);
				if (target == null && image.kind() == BbmodelDocument.ReferenceKind.LOCAL_FILE
						&& Files.isRegularFile(root.resolve(targetPath))) target = descriptor(root.resolve(targetPath));
				if (target != null) {
					resolved = true;
					references.add(new AssetReference(source.id(), source.relativePath(), image.pointer(), image.value(),
							image.kind() == BbmodelDocument.ReferenceKind.RESOURCE_ID ? "textures/" : null,
							targetPath, target.id(), image.kind() == BbmodelDocument.ReferenceKind.RESOURCE_ID
							? AssetReference.ReferenceKind.RESOURCE_ID : AssetReference.ReferenceKind.FILE_PATH));
				} else {
					boolean external = image.kind() == BbmodelDocument.ReferenceKind.RESOURCE_ID
							&& !image.value().substring(0, image.value().indexOf(':')).equals(namespace(source.relativePath()))
							&& byPath.keySet().stream().noneMatch(path -> namespace(path).equals(
									image.value().substring(0, image.value().indexOf(':'))));
					unresolved.add(new AssetDiagnostic(external ? "EXTERNAL_ASSET_REFERENCE" : "MISSING_ASSET_REFERENCE",
							external ? AssetDiagnostic.Severity.WARNING : AssetDiagnostic.Severity.ERROR,
							source.relativePath(), targetPath, external ? "Resource namespace is not available locally"
							: "Referenced Blockbench image does not exist"));
				}
			}
			// A missing preferred path is recoverable when another path or the embedded fallback is available.
			for (var issue : unresolved) diagnostics.add(embedded || resolved
					? new AssetDiagnostic("BBMODEL_TEXTURE_FALLBACK_AVAILABLE", AssetDiagnostic.Severity.INFO,
						issue.sourcePath(), issue.targetPath(), "Texture has an available fallback; " + issue.message()) : issue);
		}
	}

	private AssetDescriptor descriptor(Path path) {
		try {
			return AssetDescriptor.fromFile(root, path);
		} catch (IOException exception) {
			throw new IllegalStateException("Asset metadata could not be read: " + path, exception);
		}
	}

	private static boolean isStructured(String path) {
		String lower = path.toLowerCase(Locale.ROOT);
		return lower.endsWith(".json") || lower.endsWith(".bbmodel") || lower.endsWith(".mcmeta");
	}

	private static void collectStrings(JsonElement value, String inheritedPrefix, String pointer,
			java.util.function.Consumer<ReferenceCandidate> consumer) {
		if (value == null || value.isJsonNull())
			return;
		if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
			consumer.accept(new ReferenceCandidate(value.getAsString(), inheritedPrefix, pointer));
			return;
		}
		if (value.isJsonArray()) {
			JsonArray array = value.getAsJsonArray();
			for (int index = 0; index < array.size(); index++)
				collectStrings(array.get(index), inheritedPrefix, pointer + "/" + index, consumer);
			return;
		}
		if (value.isJsonObject()) {
			JsonObject object = value.getAsJsonObject();
			object.entrySet().forEach(entry -> collectStrings(entry.getValue(),
					prefixForKey(entry.getKey(), inheritedPrefix), pointer + "/" + escapePointer(entry.getKey()), consumer));
		}
	}

	private static String prefixForKey(String key, String inheritedPrefix) {
		return switch (key.toLowerCase(Locale.ROOT)) {
			case "parent", "model" -> "models/";
			case "texture", "textures", "layer0", "layer1", "particle" -> "textures/";
			case "animation", "animations" -> "animations/";
			case "sound", "sounds" -> "sounds/";
			default -> inheritedPrefix;
		};
	}

	private static void addReference(AssetDescriptor source, ReferenceCandidate candidate,
			Map<String, AssetDescriptor> byPath,
			List<AssetReference> references, List<AssetDiagnostic> diagnostics, LocalResourceIndex externalResources,
			MinecraftModelResolver modelResolver) {
		String value = candidate.rawValue() == null ? "" : candidate.rawValue().trim();
		if (candidate.expectedPrefix() != null && value.contains(":") && !URI.matcher(value).matches()
				&& !value.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
			diagnostics.add(new AssetDiagnostic("INVALID_RESOURCE_NAME", AssetDiagnostic.Severity.ERROR,
					source.relativePath(), value, "Resource identifiers must use lowercase namespace:path syntax"));
			return;
		}
		if (!isReferenceCandidate(value, candidate.expectedPrefix()))
			return;
		String targetPath;
		try {
			targetPath = normalizeReference(value, source.relativePath(), candidate.expectedPrefix());
		} catch (AssetPathViolationException exception) {
			diagnostics.add(new AssetDiagnostic("REFERENCE_PATH_ESCAPE", AssetDiagnostic.Severity.ERROR,
					source.relativePath(), value, "Asset reference escapes the workspace"));
			return;
		}
		if ((MinecraftModelResolver.modelId(source.relativePath()) != null
				|| MinecraftRenderReferences.isDocument(source.relativePath(), "items")
				|| MinecraftRenderReferences.isDocument(source.relativePath(), "blockstates"))
				&& Set.of("models/", "textures/").contains(Objects.toString(candidate.expectedPrefix(), ""))) {
			try {
				var found = modelResolver.lookup(candidate.expectedPrefix().replace("/", ""), value, source.relativePath());
				references.add(new AssetReference(source.id(), source.relativePath(), candidate.pointer(), value,
						candidate.expectedPrefix(), found.path(), found.assetId(), AssetReference.ReferenceKind.RESOURCE_ID,
						found.state(), found.source(), found.version()));
				if (!found.resolved()) diagnostics.add(new AssetDiagnostic(found.state().equals("unverified")
						? "EXTERNAL_ASSET_REFERENCE_UNVERIFIED" : found.state().equals("invalid") ? "INVALID_ASSET_DOCUMENT" : "MISSING_ASSET_REFERENCE",
						found.state().equals("unverified") ? AssetDiagnostic.Severity.WARNING : AssetDiagnostic.Severity.ERROR,
						source.relativePath(), found.path(), "Resource is " + found.state() + " in " + found.source()
								+ " at " + candidate.pointer(), candidate.pointer()));
			} catch (IllegalArgumentException exception) {
				diagnostics.add(new AssetDiagnostic("INVALID_RESOURCE_NAME", AssetDiagnostic.Severity.ERROR,
						source.relativePath(), value, "Invalid Minecraft resource identifier at " + candidate.pointer(), candidate.pointer()));
			}
			return;
		}
		AssetDescriptor target = byPath.get(targetPath);
		if (target == null) {
			var resolved = externalResources.resolve(targetPath, namespace(source.relativePath()));
			references.add(new AssetReference(source.id(), source.relativePath(), candidate.pointer(), value,
					candidate.expectedPrefix(), targetPath, null, AssetReference.ReferenceKind.RESOURCE_ID,
					resolved.state(), resolved.source(), resolved.version()));
			if (resolved.state().equals("missing"))
				diagnostics.add(new AssetDiagnostic("MISSING_ASSET_REFERENCE", AssetDiagnostic.Severity.ERROR,
						source.relativePath(), targetPath, "Reference is absent from the available resource catalog: " + resolved.source()));
			else if (resolved.state().equals("unverified"))
				diagnostics.add(new AssetDiagnostic("EXTERNAL_ASSET_REFERENCE_UNVERIFIED", AssetDiagnostic.Severity.WARNING,
						source.relativePath(), targetPath, "External resource catalog is unavailable for " + resolved.version()
							+ "; resolve the workspace dependencies and check again. No download was attempted."));
			return;
		}
		AssetReference.ReferenceKind kind = value.indexOf(':') >= 0 ? AssetReference.ReferenceKind.RESOURCE_ID
				: AssetReference.ReferenceKind.JSON_STRING;
		references.add(new AssetReference(source.id(), source.relativePath(), candidate.pointer(), value,
				candidate.expectedPrefix(), targetPath, target.id(), kind));
	}

	private static String escapePointer(String value) {
		return value.replace("~", "~0").replace("/", "~1");
	}

	private static boolean isReferenceCandidate(String value, String expectedPrefix) {
		if (value.isBlank() || value.length() > 512 || value.contains(" ") || URI.matcher(value).matches())
			return false;
		String lower = value.toLowerCase(Locale.ROOT);
		if (lower.startsWith("#") || lower.equals("true") || lower.equals("false"))
			return false;
		if (lower.startsWith("../") || lower.startsWith("./") || lower.startsWith("/") || lower.contains(":"))
			return true;
		return expectedPrefix != null || RESOURCE_PREFIXES.stream().anyMatch(lower::startsWith)
				|| KNOWN_EXTENSIONS.stream().anyMatch(lower::endsWith);
	}

	static String normalizeReference(String value, String sourcePath, String expectedPrefix) {
		String candidate = value.replace('\\', '/');
		if (candidate.startsWith("/") || candidate.matches("^[a-zA-Z]:/.*"))
			throw new AssetPathViolationException("Absolute asset reference");
		if (candidate.equals("..") || candidate.startsWith("../") || candidate.contains("/../")
				|| candidate.contains("/./"))
			throw new AssetPathViolationException("Asset reference escapes workspace");
		if (candidate.contains(":") && !candidate.startsWith("assets/")) {
			int separator = candidate.indexOf(':');
			String namespace = candidate.substring(0, separator);
			String path = candidate.substring(separator + 1);
			if (expectedPrefix != null && !hasKnownPrefix(path))
				path = expectedPrefix + path;
			candidate = "assets/" + namespace + "/" + path;
		} else if (!candidate.startsWith("assets/")) {
			String namespace = namespace(sourcePath);
			if (expectedPrefix != null && !hasKnownPrefix(candidate))
				candidate = expectedPrefix + candidate;
			candidate = "assets/" + namespace + "/" + candidate;
		}
		String resourceRoot = resourceRoot(sourcePath);
		if (!resourceRoot.isEmpty() && candidate.startsWith("assets/"))
			candidate = resourceRoot + candidate;
		String lower = candidate.toLowerCase(Locale.ROOT);
		if (!hasExtension(lower)) {
			if (lower.contains("/textures/")) candidate += ".png";
			else if (lower.contains("/sounds/")) candidate += ".ogg";
			else candidate += ".json";
		}
		Path normalized = Path.of(candidate).normalize();
		if (normalized.isAbsolute() || normalized.startsWith(".."))
			throw new AssetPathViolationException("Asset reference escapes workspace");
		return normalized.toString().replace('\\', '/');
	}

	private static String namespace(String sourcePath) {
		String[] parts = sourcePath.split("/");
		for (int index = 0; index + 1 < parts.length; index++) {
			if (parts[index].equals("assets")) return parts[index + 1];
		}
		return "minecraft";
	}

	private static String resourceRoot(String sourcePath) {
		String[] parts = sourcePath.split("/");
		for (int index = 0; index < parts.length; index++) {
			if (parts[index].equals("assets")) {
				if (index == 0) return "";
				return String.join("/", java.util.Arrays.copyOfRange(parts, 0, index)) + "/";
			}
		}
		return "";
	}

	private static boolean hasExtension(String value) {
		return KNOWN_EXTENSIONS.stream().anyMatch(value::endsWith);
	}

	private static boolean hasKnownPrefix(String value) {
		String lower = value.toLowerCase(Locale.ROOT);
		return RESOURCE_PREFIXES.stream().anyMatch(lower::startsWith) || lower.startsWith("assets/");
	}

	private record ReferenceCandidate(String rawValue, String expectedPrefix, String pointer) {
	}
}
