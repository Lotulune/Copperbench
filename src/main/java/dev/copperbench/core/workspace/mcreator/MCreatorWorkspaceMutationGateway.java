package dev.copperbench.core.workspace.mcreator;

import com.google.gson.*;
import dev.copperbench.core.application.WorkspaceMutationGateway;
import dev.copperbench.core.application.BlockFieldContract;
import dev.copperbench.core.application.ElementFieldException;
import dev.copperbench.core.application.ElementMappingSupport;
import dev.copperbench.core.application.LootTableFieldContract;
import dev.copperbench.core.application.GenericFieldInputContract;
import dev.copperbench.core.application.WorkspacePlanArtifact;
import dev.copperbench.core.application.WorkspaceSourceConflictException;
import dev.copperbench.core.contract.UiCore.Operation;
import dev.copperbench.core.workspace.WorkspaceState;
import dev.copperbench.core.workspace.WorkspaceState.Element;
import dev.copperbench.release.GeneratorElementCapabilityCatalog;
import net.mcreator.element.BaseType;
import net.mcreator.element.util.GEValidator;
import net.mcreator.element.GeneratableElement;
import net.mcreator.element.ModElementType;
import net.mcreator.element.ModElementTypeLoader;
import net.mcreator.element.parts.AIPathNodeType;
import net.mcreator.element.parts.AchievementEntry;
import net.mcreator.element.parts.IWorkspaceDependent;
import net.mcreator.element.parts.ItemUseAnimation;
import net.mcreator.element.parts.MItemBlock;
import net.mcreator.element.parts.MapColor;
import net.mcreator.element.parts.NoteBlockInstrument;
import net.mcreator.element.parts.Sound;
import net.mcreator.element.parts.TextureHolder;
import net.mcreator.element.parts.procedure.RetvalProcedure;
import net.mcreator.element.types.Block;
import net.mcreator.element.types.Achievement;
import net.mcreator.element.types.CustomElement;
import net.mcreator.element.types.Function;
import net.mcreator.element.types.Item;
import net.mcreator.element.types.LootTable;
import net.mcreator.element.types.Procedure;
import net.mcreator.element.types.Projectile;
import net.mcreator.element.types.Recipe;
import net.mcreator.generator.GeneratorTemplate;
import net.mcreator.generator.mapping.MappableElement;
import net.mcreator.workspace.Workspace;
import net.mcreator.workspace.WorkspaceFileManager;
import net.mcreator.workspace.elements.ModElement;

import java.io.IOException;
import java.io.File;
import java.awt.Color;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/** Transaction participant for all first-party Java elements backed by the upstream model classes. */
public final class MCreatorWorkspaceMutationGateway implements WorkspaceMutationGateway {

	@Override public Map<String, byte[]> versionCopyBaseline(JsonObject document, Map<String, JsonObject> definitions) throws Exception {
		return MCreatorVersionCopy.baseline(workspace, document, definitions);
	}

	@Override public void generateVersionCopy(Path workspaceFile) throws Exception {
		MCreatorVersionCopy.generate(workspaceFile);
	}

	@Override public JsonObject previewGeneration(WorkspaceState state) {
		String generatorId = workspace.getWorkspaceSettings().getCurrentGenerator();
		if (dev.copperbench.tracks.VersionTrackCatalog.official().findGenerator(generatorId).isEmpty()
				&& !dev.copperbench.generator.datapack.DataPackWorkspaceTaskGateway.GENERATOR_IDS.contains(generatorId))
			return dev.copperbench.core.application.GenerationPreflight.unknown(state, "GENERATOR_UNSUPPORTED");
		return MCreatorGenerationPlan.inspect(workspace, MCreatorGenerationPreparation.managedElements(workspace))
				.preview(state, MCreatorGenerationPreparation.needsDependencies(workspace));
	}

	public static final String ELEMENT_ID_METADATA = "dev.copperbench.elementId";
	public static final String ELEMENT_VALUES_METADATA = "dev.copperbench.values";
	static final String CODE_FILES_METADATA = "dev.copperbench.codeFiles";
	private static final String EMPTY_PROCEDURE_XML = "<xml xmlns=\"https://developers.google.com/blockly/xml\">"
			+ "<block type=\"event_trigger\" deletable=\"false\" x=\"40\" y=\"40\">"
			+ "<field name=\"trigger\">no_ext_trigger</field></block></xml>";
	private static final String EMPTY_ADVANCEMENT_TRIGGER_XML =
            dev.copperbench.core.application.SpecializedFieldContract.DEFAULT_ADVANCEMENT_TRIGGER_XML;
	private static final Gson GENERIC_FIELD_GSON = dev.copperbench.core.application.ElementFieldCodec.gson();

	private final Workspace workspace;
	private final UUID workspaceId;
	private final List<WorkspaceMutationObserver> observers;

	private List<Path> plannedRollbackPaths(WorkspaceState before, WorkspaceState after) {
		Set<Path> paths = new LinkedHashSet<>();
		if (workspace.getGenerator() != null && workspace.getGenerator().getGeneratorConfiguration() != null) {
			// Evaluate no conditions here: the first element of a type can enable shared files
			// that do not exist yet (e.g. Fabric Models, DispenseBehaviors and SheepMixin).
			workspace.getGenerator().getPotentialBaseGeneratorFiles().stream().map(File::toPath)
					.map(path -> path.toAbsolutePath().normalize()).forEach(paths::add);
			if (workspace.getMetadata("files") instanceof List<?> tracked)
				for (Object relative : tracked)
					paths.add(workspace.getWorkspaceFolder().toPath().resolve(relative.toString())
							.toAbsolutePath().normalize());
		}

		for (Element element : after.elements()) {
			Element previous = before.element(element.id());
			if (previous != null && sameContent(previous, element)) continue;
			// Path prediction constructs definitions too; reject invalid input before that conversion.
			validateSupportedChanges(previous, element);
			ModElement existing = find(element.id());
			if ("code".equals(element.type())) {
				Path primary;
				if (existing == null) {
					primary = plannedCodePrimary(element);
				} else {
					List<Path> managed = managedCodeBundlePaths(existing,
							workspace.getWorkspaceFolder().toPath().toAbsolutePath().normalize());
					primary = primaryCodeSource(existing, managed);
				}
				paths.add(primary.toAbsolutePath().normalize());
				for (CodeBundleFile file : codeBundleFiles(element.values(), primary.getParent(), primary).values())
					paths.add(file.path().toAbsolutePath().normalize());
			} else if (!element.ownership().equals("manual")) {
				paths.addAll(predictedGeneratedPaths(element));
			}
		}
		return List.copyOf(paths);
	}

	private List<Path> predictedGeneratedPaths(Element element) {
		if (workspace.getGenerator() == null || workspace.getGenerator().getGeneratorConfiguration() == null)
			return List.of();
		ModElement detached = new ModElement(workspace, element.name(), modElementType(element.type()));
		detached.setCodeLock(element.ownership().equals("manual"));
		GeneratableElement definition = newDefinition(detached, element);
		var paths = new java.util.ArrayList<>(workspace.getGenerator().getModElementGeneratorTemplatesList(definition).stream()
				.map(GeneratorTemplate::getFile)
				.map(File::toPath)
				.map(path -> path.toAbsolutePath().normalize())
				.toList());
		paths.addAll(finalizedResourcePaths(definition));
		return paths.stream().distinct().toList();
	}

	private static List<Path> associatedPaths(ModElement element) {
		var paths = new java.util.ArrayList<>(element.getAssociatedFiles().stream().map(File::toPath)
				.map(path -> path.toAbsolutePath().normalize()).toList());
		if (Set.of("specialentity", "livingentity").contains(element.getTypeString()))
			paths.addAll(finalizedResourcePaths(element.getGeneratableElement()));
		return paths.stream().distinct().toList();
	}

	/** Upstream finalizers write these resources outside the template file list. */
	private static List<Path> finalizedResourcePaths(GeneratableElement definition) {
		if (definition instanceof net.mcreator.element.types.SpecialEntity boat) {
			var element = boat.getModElement();
			return List.of(element.getFolderManager().getTexturesFolder(net.mcreator.ui.workspace.resources.TextureType.OTHER)
					.toPath().resolve("entity/" + (boat.isBoatChestVariant() ? "chest_boat/" : "boat/")
							+ element.getRegistryName() + ".png").toAbsolutePath().normalize());
		}
		if (definition instanceof net.mcreator.element.types.LivingEntity entity && entity.hasSpawnEgg
				&& (entity.spawnEggTexture == null || entity.spawnEggTexture.isEmpty())
				&& java.lang.module.ModuleDescriptor.Version.parse(entity.getModElement().getGeneratorConfiguration().getGeneratorMinecraftVersion())
				.compareTo(java.lang.module.ModuleDescriptor.Version.parse("1.21.5")) >= 0)
			return List.of(entity.getModElement().getFolderManager().getTextureFile(
					entity.getModElement().getRegistryName() + "_spawn_egg_generated",
					net.mcreator.ui.workspace.resources.TextureType.ITEM).toPath().toAbsolutePath().normalize());
		return List.of();
	}

	private void assertPlannedGeneratedPathAvailable(Path path, Element owner, WorkspaceState after,
			Path workspaceRoot) {
		Path normalized = path.toAbsolutePath().normalize();
		if (!Files.exists(normalized)) return;
		String key = pathKey(normalized);
		for (ModElement current : workspace.getModElements()) {
			if (!ownedPathKeys(current, workspaceRoot).contains(key)) continue;
			UUID currentId = currentElementId(current);
			if (currentId.equals(owner.id()) || after.element(currentId) == null) return;
			throw new IllegalStateException("Generated path is already owned by element '" + current.getName()
					+ "': " + displayPath(workspaceRoot, normalized));
		}
		throw new IllegalStateException("Generated path already exists outside Copperbench ownership: "
				+ displayPath(workspaceRoot, normalized));
	}

	private Set<String> ownedPathKeys(ModElement element, Path workspaceRoot) {
		Set<String> result = new LinkedHashSet<>();
		for (File file : element.getAssociatedFiles()) result.add(pathKey(file.toPath()));
		for (Path path : managedCodeBundlePaths(element, workspaceRoot)) result.add(pathKey(path));
		return result;
	}

	private UUID currentElementId(ModElement element) {
		Object stored = element.getMetadata(ELEMENT_ID_METADATA);
		if (stored != null) {
			try {
				return UUID.fromString(String.valueOf(stored));
			} catch (IllegalArgumentException ignored) {
				// Fall back to the deterministic legacy identity below.
			}
		}
		return MCreatorWorkspaceStateMapper.elementId(workspaceId, element);
	}

	private static String displayPath(Path workspaceRoot, Path path) {
		Path normalized = path.toAbsolutePath().normalize();
		return normalized.startsWith(workspaceRoot) ? workspaceRoot.relativize(normalized).toString() : normalized.toString();
	}

	public MCreatorWorkspaceMutationGateway(Workspace workspace, UUID workspaceId) {
		this(workspace, workspaceId, List.of());
	}

	public MCreatorWorkspaceMutationGateway(Workspace workspace, UUID workspaceId,
			List<WorkspaceMutationObserver> observers) {
		this.workspace = workspace;
		this.workspaceId = workspaceId;
		this.observers = List.copyOf(observers);
	}

	@Override public List<dev.copperbench.procedure.ProcedureIr.ValidationIssue> procedureContextIssues(dev.copperbench.procedure.ProcedureIr ir) {
		return MCreatorProcedureContextValidation.validate(workspace, ir);
	}

	@Override public JsonArray procedureTriggerCatalog() {
		return MCreatorProcedureContextValidation.catalog(workspace);
	}

	@Override public JsonArray canonicalizeReferences(String elementType, JsonObject values, JsonObject previousValues) {
		// A value of the wrong type has nothing to look up, so its own error comes first.
		var typeIssue = dev.copperbench.core.application.SpecializedFieldContract.validate(elementType, values);
		if (typeIssue != null)
			throw new ElementFieldException(typeIssue.code(), typeIssue.path(), null, typeIssue.message());
		ProcedureReferences.require(workspace, elementType, values);
		JsonArray rewrites = new JsonArray();
		for (var rewrite : ElementReferenceCanonicalizer.canonicalize(workspace, elementType, values, previousValues)) {
			JsonObject entry = new JsonObject();
			entry.addProperty("path", rewrite.path());
			entry.addProperty("from", rewrite.from());
			entry.addProperty("to", rewrite.to());
			rewrites.add(entry);
		}
		return rewrites;
	}

	@Override public JsonObject elementIdentity(Element element) {
		ModElement existing = find(element.id());
		JsonObject identity = new JsonObject();
		if (existing == null) return identity;
		identity.addProperty("internalName", existing.getName());
		identity.addProperty("registryName", existing.getRegistryName());
		identity.addProperty("source", "generator_definition");
		if (!existing.isCodeLocked() && Set.of("block", "item").contains(existing.getTypeString())) {
			String namespace = workspace.getWorkspaceSettings().getModID();
			identity.addProperty("namespace", namespace);
			identity.addProperty("resourceId", namespace + ":" + existing.getRegistryName());
		}
		return identity;
	}

	@Override public JsonObject elementConfiguration(Element element) {
		JsonObject result = new JsonObject();
		if (!element.type().equals("block") || element.ownership().equals("manual")) return result;
		ModElement existing = find(element.id());
		if (existing == null) return result;
		result.addProperty("generationState", MCreatorGenerationPreparation.deferred(workspace) ? "pending" : "ready");
		Path path = workspace.getFolderManager().getModElementsDir().toPath().resolve(existing.getName() + ".mod.json");
		try {
			JsonObject definition = JsonParser.parseString(Files.readString(path)).getAsJsonObject().getAsJsonObject("definition");
			JsonObject declared = BlockFieldContract.merged(element.values());
			JsonObject effective = element.values().deepCopy();
			JsonArray differences = new JsonArray();
			for (String name : BlockFieldContract.DEFINITION_FIELDS) {
				JsonElement actual = definition.has(name) ? definition.get(name) : JsonNull.INSTANCE;
				if (declared.has(name) && !sameBlockValue(name, declared.get(name), actual)) {
					JsonObject difference = new JsonObject();
					difference.addProperty("path", BlockFieldContract.path(element.values(), name));
					difference.add("declared", declared.get(name).deepCopy());
					difference.add("effective", actual.deepCopy());
					differences.add(difference);
				}
				if (effective.has("fields") && effective.get("fields").isJsonObject() && effective.getAsJsonObject("fields").has(name))
					effective.getAsJsonObject("fields").add(name, actual.deepCopy());
				if ((effective.has(name) || !declared.has(name)) && (!actual.isJsonNull() || declared.has(name)))
					effective.add(name, actual.deepCopy());
			}
			if (declared.has("displayName") && !declared.get("displayName").equals(definition.get("name"))) {
				JsonObject difference = new JsonObject();
				difference.addProperty("path", "/displayName");
				difference.add("declared", declared.get("displayName").deepCopy());
				difference.add("effective", definition.get("name").deepCopy());
				differences.add(difference);
			}
			effective.add("displayName", definition.get("name").deepCopy());
			result.addProperty("status", differences.isEmpty() ? "consistent" : "drift");
			result.addProperty("sourceFingerprint", configurationFingerprint(existing));
			result.add("differences", differences);
			result.add("declaredValues", element.values().deepCopy());
			result.add("effectiveValues", effective);
		} catch (IOException | RuntimeException exception) {
			result.addProperty("status", "unverified");
			result.addProperty("reason", "The durable block definition could not be compared; inspect it before editing.");
		}
		return result;
	}

	private static boolean sameBlockValue(String name, JsonElement left, JsonElement right) {
		try {
			var type = BlockFieldContract.field(name).getGenericType();
			return GENERIC_FIELD_GSON.toJsonTree(GENERIC_FIELD_GSON.fromJson(left, type))
					.equals(GENERIC_FIELD_GSON.toJsonTree(GENERIC_FIELD_GSON.fromJson(right, type)));
		} catch (RuntimeException exception) { return false; }
	}

	private String configurationFingerprint(ModElement element) throws IOException {
		List<Path> paths = new java.util.ArrayList<>(associatedPaths(element));
		paths.add(workspace.getFolderManager().getModElementsDir().toPath().resolve(element.getName() + ".mod.json"));
		StringBuilder content = new StringBuilder();
		for (Path path : paths.stream().distinct().sorted().toList())
			content.append(path.toAbsolutePath().normalize()).append('\n')
					.append(Files.isRegularFile(path) ? fingerprint(path) : "missing").append('\n');
		return fingerprint(content.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
	}

	private boolean reconciliationRequested(Element previous, Element next) {
		return next.values().has("configurationResolution") && (previous == null
				|| !sameJsonMember(previous.values(), next.values(), "configurationResolution"));
	}

	private void validateReconciliation(ModElement existing, Element previous, Element next) {
		if (!reconciliationRequested(previous, next)) return;
		if (existing == null || existing.isCodeLocked() || !next.type().equals("block"))
			throw new IllegalStateException("Configuration reconciliation requires a generated block.");
		JsonObject resolution = next.values().getAsJsonObject("configurationResolution");
		String mode = string(resolution, "mode", "");
		if (!Set.of("adopt_definition", "reapply_declared").contains(mode))
			throw new IllegalArgumentException("Unknown configuration resolution mode");
		try {
			String expected = string(resolution, "sourceFingerprint", "");
			String actual = configurationFingerprint(existing);
			if (!expected.equals(actual)) throw new WorkspaceSourceConflictException("/configurationResolution",
					"elements/" + existing.getName() + ".mod.json", expected, actual);
		} catch (IOException exception) { throw new IllegalStateException("Cannot verify configuration sources", exception); }
		if (mode.equals("adopt_definition")) {
			JsonObject actual = elementConfiguration(previous).getAsJsonObject("effectiveValues");
			JsonObject target = next.values().deepCopy();
			target.remove("configurationResolution"); actual.remove("configurationResolution");
			if (!target.equals(actual)) throw new IllegalArgumentException("Adopt-definition values must match the reviewed effective values.");
		}
	}

	@Override public void validateWorkspacePlan(WorkspaceState before, WorkspaceState after) {
		Map<String, PlannedSourceOwner> claims = new LinkedHashMap<>();
		Path workspaceRoot = workspace.getWorkspaceFolder().toPath().toAbsolutePath().normalize();
		for (Element element : after.elements()) {
			ModElement existing = find(element.id());
			validateSupportedChanges(before.element(element.id()), element);
			validateReconciliation(existing, before.element(element.id()), element);
			Element previousDefinition = before.element(element.id());
			if (previousDefinition != null && !previousDefinition.values().equals(element.values())
					&& !reconciliationRequested(previousDefinition, element)
					&& "drift".equals(string(elementConfiguration(previousDefinition), "status", "")))
				throw new ElementFieldException("CONFIGURATION_DRIFT", "/configuration", element.id(),
						"Review adopt_definition or reapply_declared before editing this block.");
			if (!"code".equals(element.type())) {
				List<Path> planned = element.ownership().equals("manual") && existing != null
						? associatedPaths(existing) : predictedGeneratedPaths(element);
				if (planned.isEmpty() && existing != null) planned = associatedPaths(existing);
				for (Path path : planned) {
					assertPlannedGeneratedPathAvailable(path, element, after, workspaceRoot);
					claimPlannedPath(claims, workspaceRoot, element, path);
				}
				continue;
			}

			Path primary;
			if (existing != null) {
				List<Path> managed = managedCodeBundlePaths(existing, workspaceRoot);
				for (File file : existing.getAssociatedFiles()) {
					Path path = file.toPath().toAbsolutePath().normalize();
					if (managed.stream().noneMatch(managedPath -> pathKey(managedPath).equals(pathKey(path))))
						claimPlannedPath(claims, workspaceRoot, element, path);
				}
				primary = primaryCodeSource(existing, managed);
				Element previous = before.element(element.id());
				if (previous != null) validateCodeSourceChanges(previous, element, primary);
			} else {
				primary = plannedCodePrimary(element);
				assertUnmanagedSourcePathFree(primary, workspaceRoot);
				claimPlannedPath(claims, workspaceRoot, element, primary);
			}

			Map<String, CodeBundleFile> plannedBundle = codeBundleFiles(element.values(), primary.getParent(), primary);
			Map<String, CodeBundleFile> previousBundle = existing == null || before.element(element.id()) == null ? Map.of()
					: codeBundleFiles(before.element(element.id()).values(), primary.getParent(), primary);
			for (var entry : plannedBundle.entrySet()) {
				if (!previousBundle.containsKey(entry.getKey()))
					assertUnmanagedSourcePathFree(entry.getValue().path(), workspaceRoot);
				CodeBundleFile file = entry.getValue();
				claimPlannedPath(claims, workspaceRoot, element, file.path());
			}
		}
		ProcedureReferences.require(after, changedElements(before, after), this::find);
	}

	@Override public boolean workspacePlanArtifactsAlreadyApplied(List<WorkspacePlanArtifact> artifacts) throws Exception {
		if (artifacts == null || artifacts.isEmpty()) return true;
		Path workspaceRoot = workspace.getWorkspaceFolder().toPath().toAbsolutePath().normalize();
		for (WorkspacePlanArtifact artifact : artifacts) {
			Path target = artifact.resolve(workspaceRoot);
			assertArtifactTargetSafe(workspaceRoot, target);
			if (!Files.isRegularFile(target) || !artifact.sha256().equals(fingerprint(target))) return false;
		}
		return true;
	}

	@Override public void validateWorkspacePlan(WorkspaceState before, WorkspaceState after,
			List<WorkspacePlanArtifact> artifacts) throws Exception {
		validateWorkspacePlan(before, after);
		if (artifacts == null || artifacts.isEmpty()) return;
		Path workspaceRoot = workspace.getWorkspaceFolder().toPath().toAbsolutePath().normalize();
		Set<String> plannedPaths = new LinkedHashSet<>();
		for (Path path : plannedRollbackPaths(before, after)) plannedPaths.add(pathKey(path));
		for (WorkspacePlanArtifact artifact : artifacts) {
			Path target = artifact.resolve(workspaceRoot);
			assertArtifactTargetSafe(workspaceRoot, target);
			if (plannedPaths.contains(pathKey(target)))
				throw new IllegalStateException("Template asset path conflicts with generated workspace output: "
						+ displayPath(workspaceRoot, target));
			if (!Files.exists(target)) continue;
			if (!Files.isRegularFile(target) || !artifact.sha256().equals(fingerprint(target)))
				throw new IllegalStateException("Template asset path already exists with different content: "
						+ displayPath(workspaceRoot, target));
		}
	}

	private Path plannedCodePrimary(Element element) {
		if (workspace.getGenerator() == null || workspace.getGenerator().getSourceRoot() == null)
			throw new IllegalStateException("A generator source root is required to validate code ownership");
		return workspace.getGenerator().getSourceRoot().toPath().toAbsolutePath().normalize()
				.resolve(workspace.getWorkspaceSettings().getModElementsPackage().replace('.', File.separatorChar))
				.resolve(element.name() + ".java").normalize();
	}

	private void assertUnmanagedSourcePathFree(Path path, Path workspaceRoot) {
		if (!Files.exists(path)) return;
		Path normalized = path.toAbsolutePath().normalize();
		String displayPath = normalized.startsWith(workspaceRoot)
				? workspaceRoot.relativize(normalized).toString() : normalized.toString();
		throw new IllegalStateException("Source path already exists outside the planned element ownership: " + displayPath);
	}

	private Path primaryCodeSource(ModElement modElement, List<Path> managedBundlePaths) {
		return modElement.getAssociatedFiles().stream()
				.map(File::toPath)
				.map(path -> path.toAbsolutePath().normalize())
				.filter(path -> path.getFileName().toString().endsWith(".java"))
				.filter(path -> managedBundlePaths.stream()
						.noneMatch(managed -> pathKey(managed).equals(pathKey(path))))
				.findFirst()
				.orElseThrow(() -> new IllegalStateException(
						"The code element has no primary generated Java source: " + modElement.getName()));
	}

	private void claimPlannedPath(Map<String, PlannedSourceOwner> claims, Path workspaceRoot, Element owner,
			Path path) {
		Path normalized = path.toAbsolutePath().normalize();
		String key = pathKey(normalized);
		PlannedSourceOwner previous = claims.putIfAbsent(key, new PlannedSourceOwner(owner.id(), owner.name()));
		if (previous == null || previous.elementId().equals(owner.id())) return;
		String displayPath = normalized.startsWith(workspaceRoot)
				? workspaceRoot.relativize(normalized).toString() : normalized.toString();
		throw new IllegalStateException("Managed source path conflict between elements '" + previous.name()
				+ "' and '" + owner.name() + "': " + displayPath);
	}

	@Override public void persist(WorkspaceState before, WorkspaceState after, Operation operation,
			Element affectedElement) throws Exception {
		ModElement existing = find(affectedElement.id());
		Element previous = before.element(affectedElement.id());
		if (operation != Operation.DELETE_MOD_ELEMENT)
			ProcedureReferences.require(after, List.of(affectedElement), this::find);
		String storedName = existing == null ? affectedElement.name() : existing.getName();
		List<Path> pendingPaths = plannedRollbackPaths(before, after);
		FileSnapshot snapshot = FileSnapshot.capture(workspace, storedName, existing, pendingPaths);
		try {
			MCreatorGenerationPreparation.verifyPending(workspace);
			switch (operation) {
				case CREATE_MOD_ELEMENT -> create(affectedElement);
				case UPDATE_MOD_ELEMENT, BIND_BLOCKBENCH_MODEL, SET_MOD_ELEMENT_SOURCE_MANAGEMENT, UPDATE_PROCEDURE ->
						update(existing, previous, affectedElement);
				case DELETE_MOD_ELEMENT -> {
					delete(existing, true);
					generateWorkspaceBaseIfReady();
				}
				default -> throw new IllegalArgumentException("Operation is not a content mutation: " + operation);
			}
			if ("code".equals(affectedElement.type()) && after.element(affectedElement.id()) != null)
				after.replaceElement(affectedElement);
			MCreatorGenerationPreparation.recordPending(workspace, pendingPaths, List.of(affectedElement.name()));
			workspace.getFileManager().saveWorkspaceDirectlyAndWait();
			for (WorkspaceMutationObserver observer : observers)
				observer.afterMutation(workspace, before, after, operation, affectedElement);
			workspace.getFileManager().advanceProductRevision(before.id(), before.revision());
		} catch (Exception exception) {
			if (operation == Operation.CREATE_MOD_ELEMENT && existing == null) {
				try {
					cleanupFailedCreate(find(affectedElement.id()));
				} catch (Exception cleanupFailure) {
					exception.addSuppressed(cleanupFailure);
				}
			}
			try {
				snapshot.restore();
				workspace.reloadFromFileSystem();
			} catch (Exception rollbackFailure) {
				exception.addSuppressed(rollbackFailure);
			}
			throw exception;
		}
	}

	private List<Path> plannedSingleElementRollbackPaths(ModElement existing, Element affectedElement) {
		if (existing == null || !"code".equals(affectedElement.type())) return List.of();
		Path workspaceRoot = workspace.getWorkspaceFolder().toPath().toAbsolutePath().normalize();
		List<Path> managed = managedCodeBundlePaths(existing, workspaceRoot);
		Path primary = null;
		for (File associated : existing.getAssociatedFiles()) {
			Path candidate = associated.toPath().toAbsolutePath().normalize();
			if (!candidate.getFileName().toString().endsWith(".java")) continue;
			if (managed.stream().anyMatch(path -> pathKey(path).equals(pathKey(candidate)))) continue;
			primary = candidate;
			break;
		}
		if (primary == null) return List.of();
		return codeBundleFiles(affectedElement.values(), primary.getParent(), primary).values().stream()
				.map(CodeBundleFile::path)
				.toList();
	}

	private void cleanupFailedCreate(ModElement failed) throws IOException {
		if (failed == null) return;
		Path workspaceRoot = workspace.getWorkspaceFolder().toPath().toAbsolutePath().normalize();
		Set<String> protectedPaths = new LinkedHashSet<>();
		for (ModElement other : workspace.getModElements()) {
			if (other == failed) continue;
			for (File file : other.getAssociatedFiles()) protectedPaths.add(pathKey(file.toPath()));
			for (Path path : managedCodeBundlePaths(other, workspaceRoot)) protectedPaths.add(pathKey(path));
		}
		for (File file : failed.getAssociatedFiles()) {
			Path path = file.toPath().toAbsolutePath().normalize();
			if (!path.startsWith(workspaceRoot) || protectedPaths.contains(pathKey(path))) continue;
			Files.deleteIfExists(path);
		}
	}

	@Override public void persistWorkspacePlan(WorkspaceState before, WorkspaceState after, List<Operation> operations)
			throws Exception {
		persistWorkspacePlan(before, after, operations, List.of());
	}

	@Override public void persistWorkspacePlan(WorkspaceState before, WorkspaceState after, List<Operation> operations,
			List<WorkspacePlanArtifact> artifacts) throws Exception {
		List<Path> plannedPaths = new java.util.ArrayList<>(plannedRollbackPaths(before, after));
		if (artifacts != null) for (WorkspacePlanArtifact artifact : artifacts)
			plannedPaths.add(artifact.resolve(workspace.getWorkspaceFolder().toPath()));
		FileSnapshot snapshot = FileSnapshot.capturePlan(workspace, before, after, workspaceId,
				plannedPaths);
		JsonObject priorRegistries = before.registries(), registries = after.registries();
		try {
			MCreatorGenerationPreparation.verifyPending(workspace);
			if (!priorRegistries.equals(registries)) {
				boolean retireTags = (operations.contains(Operation.RENAME_REGISTRY_ENTRY)
						|| operations.contains(Operation.DELETE_REGISTRY_ENTRY) || operations.contains(Operation.UPDATE_REGISTRY_ENTRY))
						&& !priorRegistries.get("tags").equals(registries.get("tags"));
				Set<Path> oldTags = retireTags ? registryGeneratedFiles(false) : Set.of();
				MCreatorWorkspaceRegistryMapper.synchronize(workspace, registries);
				if (!oldTags.isEmpty()) reconcileRegistryFiles(snapshot, oldTags, registryGeneratedFiles(false));
			}

			Map<UUID, Element> beforeElements = new LinkedHashMap<>();
			for (Element element : before.elements()) beforeElements.put(element.id(), element);
			Map<UUID, Element> afterElements = new LinkedHashMap<>();
			for (Element element : after.elements()) afterElements.put(element.id(), element);

			for (Element element : beforeElements.values())
				if (!afterElements.containsKey(element.id())) delete(find(element.id()), false);
			List<UUID> awaitingProcedures = new java.util.ArrayList<>();
			for (Element element : afterElements.values()) {
				Element previous = beforeElements.get(element.id());
				if ((previous == null || !sameContent(previous, element))
						&& ProcedureReferences.names(element.type(), element.values()).stream()
								.anyMatch(name -> !workspace.containsModElement(name)))
					awaitingProcedures.add(element.id());
				if (previous == null) create(element);
				else if (!sameContent(previous, element)) update(find(element.id()), previous, element);
				if ("code".equals(element.type()) && after.element(element.id()) != null)
					after.replaceElement(element);
			}
			// The templates leave out a trigger whose procedure does not exist yet, so an element the plan lists
			// before its procedure is generated again now that the whole plan is in the workspace.
			for (UUID elementId : awaitingProcedures) {
				ModElement element = find(elementId);
				if (!element.isCodeLocked()) generateRegisteredSources(element.getGeneratableElement());
			}
			// Deletes remove element-owned files and localization/tag links immediately, but generator-owned
			// base registries/imports are shared across the workspace. Refresh them once from the final plan
			// state so a delete-only plan cannot leave imports or registrations pointing at removed elements.
			generateWorkspaceBaseIfReady();
			if (artifacts != null) for (WorkspacePlanArtifact artifact : artifacts)
				writePlanArtifact(artifact);
			MCreatorGenerationPreparation.recordPending(workspace, plannedPaths,
					changedElements(before, after).stream().map(Element::name).toList());

			workspace.getFileManager().saveWorkspaceDirectlyAndWait();
			workspace.getFileManager().advanceProductRevision(before.id(), before.revision(), registries);
		} catch (Exception exception) {
			try {
				snapshot.restore();
				workspace.reloadFromFileSystem();
			} catch (Exception rollbackFailure) {
				exception.addSuppressed(rollbackFailure);
			}
			throw exception;
		}
	}


	private static void assertArtifactTargetSafe(Path workspaceRoot, Path target) throws IOException {
		Path root = workspaceRoot.toAbsolutePath().normalize();
		Path normalized = target.toAbsolutePath().normalize();
		if (!normalized.startsWith(root)) throw new IOException("Template asset path escapes the workspace");
		Path rootReal = root.toRealPath();
		Path ancestor = normalized.getParent();
		while (ancestor != null && !Files.exists(ancestor)) ancestor = ancestor.getParent();
		if (ancestor != null && !ancestor.toRealPath().startsWith(rootReal))
			throw new IOException("Template asset path traverses a link outside the workspace");
	}

	private void writePlanArtifact(WorkspacePlanArtifact artifact) throws IOException {
		Path workspaceRoot = workspace.getWorkspaceFolder().toPath().toAbsolutePath().normalize();
		Path target = artifact.resolve(workspaceRoot);
		assertArtifactTargetSafe(workspaceRoot, target);
		if (Files.isRegularFile(target) && artifact.sha256().equals(fingerprint(target))) return;
		Files.createDirectories(target.getParent());
		Path temporary = Files.createTempFile(target.getParent(), ".copperbench-template-", ".tmp");
		try {
			Files.write(temporary, artifact.content());
			try {
				Files.move(temporary, target, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
						java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			} catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
				Files.move(temporary, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			}
		} finally {
			Files.deleteIfExists(temporary);
		}
		if (!artifact.sha256().equals(fingerprint(target)))
			throw new IOException("Template asset verification failed after write: "
					+ displayPath(workspaceRoot, target));
	}
	private static List<Element> changedElements(WorkspaceState before, WorkspaceState after) {
		return after.elements().stream().filter(element -> before.element(element.id()) == null
				|| !sameContent(before.element(element.id()), element)).toList();
	}

	private static boolean sameContent(Element left, Element right) {
		return left.type().equals(right.type()) && left.name().equals(right.name())
				&& left.displayName().equals(right.displayName()) && left.state().equals(right.state())
				&& left.ownership().equals(right.ownership()) && left.values().equals(right.values());
	}

	@Override public void persistRestoredRevision(WorkspaceState restored, long newRevision) throws Exception {
		workspace.getFileManager().synchronizeProductRevision(workspaceId, newRevision);
	}

	@Override public Map<String, String> workspaceSourceOwnership() {
		Path root = workspace.getWorkspaceFolder().toPath().toAbsolutePath().normalize();
		Map<String, String> ownership = new LinkedHashMap<>();
		java.util.function.BiConsumer<Path, String> add = (path, mode) -> {
			Path absolute = path.toAbsolutePath().normalize();
			if (absolute.startsWith(root)) ownership.merge(root.relativize(absolute).toString().replace('\\', '/'), mode,
					(left, right) -> left.equals("generated") || right.equals("generated") ? "generated" : "manual");
		};
		if (workspace.getMetadata("files") instanceof List<?> files)
			for (Object relative : files) add.accept(root.resolve(relative.toString()), "generated");
		if (workspace.getGenerator() != null && workspace.getGenerator().getGeneratorConfiguration() != null) {
			workspace.getGenerator().getModBaseGeneratorTemplatesList().forEach(template -> add.accept(template.getFile().toPath(), "generated"));
			AtomicInteger templateId = new AtomicInteger();
			// Since MCreator 2026.3 global template conditions see the elements of their type or base type.
			List<GeneratableElement> generatable = workspace.getModElements().stream()
					.map(ModElement::getGeneratableElement).filter(java.util.Objects::nonNull).toList();
			for (ModElementType<?> type : workspace.getGenerator().getGeneratorConfiguration().getGeneratorStats().getSupportedModElementTypes()) {
				List<GeneratableElement> ofType = generatable.stream()
						.filter(element -> element.getModElement().getType().equals(type)).toList();
				workspace.getGenerator().getGlobalTemplatesListForModElementType(type, () -> ofType, templateId)
						.forEach(template -> add.accept(template.getFile().toPath(), "generated"));
			}
			for (BaseType type : BaseType.values()) {
				List<GeneratableElement> providing = generatable.stream()
						.filter(element -> element.getModElement().getBaseTypesProvided(element).contains(type)).toList();
				workspace.getGenerator().getGlobalTemplatesListForDefinition(
						workspace.getGenerator().getGeneratorConfiguration().getDefinitionsProvider().getBaseTypeDefinition(type),
						type.getPluralName(), () -> providing, templateId)
						.forEach(template -> add.accept(template.getFile().toPath(), "generated"));
			}
			// Localization generation empties this exact generator-owned folder, including files not in language_map.
			Map<?, ?> language = workspace.getGeneratorConfiguration().getLanguageFileSpecification();
			if ("json".equals(language.get("format")) || "keyvalue".equals(language.get("format"))) {
				Path languageRoot = workspace.getGenerator().getLangFilesRoot().toPath().toAbsolutePath().normalize();
				if (languageRoot.startsWith(root)) ownership.put(root.relativize(languageRoot).toString().replace('\\', '/') + "/", "generated");
			}
			if (!workspace.getGeneratorConfiguration().getTagsSpecification().isEmpty())
				for (var tag : workspace.getTagElements().keySet()) {
					File path = net.mcreator.generator.TagsUtils.getTagFileFor(workspace, tag);
					if (path != null) add.accept(path.toPath(), "generated");
				}
		}
		for (ModElement element : workspace.getModElements()) {
			String mode = element.isCodeLocked() || element.getTypeString().equals("code") ? "manual" : "generated";
			associatedPaths(element).forEach(path -> add.accept(path, mode));
		}
		return Map.copyOf(ownership);
	}

	@Override public void persistWorkspaceData(WorkspaceState before, WorkspaceState after, Operation operation)
			throws Exception {
		FileSnapshot snapshot = FileSnapshot.capturePlan(workspace, before, after, workspaceId,
				plannedRollbackPaths(before, after));
		JsonObject registries = after.registries();
		boolean registriesChanged = !before.registries().equals(registries);
		Set<Path> registryFiles = registriesChanged ? registryGeneratedFiles(true) : Set.of();
		snapshot.include(workspace, registryFiles);
		try {
			if (registriesChanged) MCreatorWorkspaceRegistryMapper.synchronize(workspace, registries);
			for (Element element : after.elements()) {
				Element previous = before.element(element.id());
				if (previous != null && !previous.values().equals(element.values()))
					update(find(element.id()), previous, element);
			}
			if (registriesChanged) {
				// Language, tag and variable files are generated from these registries, and a build of a prepared
				// workspace does not regenerate them. Refresh them now, as an element plan does.
				reconcileRegistryFiles(snapshot, registryFiles, registryGeneratedFiles(true));
				try {
					generateWorkspaceBaseIfReady();
				} finally {
					for (Path created : registryGeneratedFiles(true))
						if (!registryFiles.contains(created)) snapshot.includeCreated(created);
				}
			}
			workspace.getFileManager().saveWorkspaceDirectlyAndWait();
			workspace.getFileManager().advanceProductRevision(before.id(), before.revision(), registries);
		} catch (Exception exception) {
			try {
				snapshot.restore();
				workspace.reloadFromFileSystem();
			} catch (Exception rollbackFailure) {
				exception.addSuppressed(rollbackFailure);
			}
			throw exception;
		}
	}

	private void create(Element element) {
		validateSupportedChanges(null, element);
		if (workspace.getModElementByName(element.name()) != null)
			throw new IllegalStateException("Element already exists in upstream workspace: " + element.name());
		if ("code".equals(element.type())) {
			Path workspaceRoot = workspace.getWorkspaceFolder().toPath().toAbsolutePath().normalize();
			Path primary = plannedCodePrimary(element);
			assertUnmanagedSourcePathFree(primary, workspaceRoot);
			for (CodeBundleFile file : codeBundleFiles(element.values(), primary.getParent(), primary).values())
				assertUnmanagedSourcePathFree(file.path(), workspaceRoot);
		} else if (!element.ownership().equals("manual")) {
			Path workspaceRoot = workspace.getWorkspaceFolder().toPath().toAbsolutePath().normalize();
			for (Path path : predictedGeneratedPaths(element)) assertUnmanagedSourcePathFree(path, workspaceRoot);
		}

		ModElement modElement = new ModElement(workspace, element.name(), modElementType(element.type()));
		storeProductMetadata(modElement, element);
		GeneratableElement definition = newDefinition(modElement, element);
		workspace.addModElement(modElement);
		persistGeneratedElement(modElement, null, element, definition);
	}

	private void update(ModElement modElement, Element previous, Element element) {
		validateSupportedChanges(previous, element);
		if (modElement == null)
			throw new IllegalStateException("Element is missing from upstream workspace: " + element.id());
		GeneratableElement definition = modElement.getGeneratableElement();
		if (definition == null || !element.type().equals(modElement.getTypeString()))
			throw new IllegalStateException("Element type does not match the upstream definition: " + element.id());
		validateReconciliation(modElement, previous, element);
		if (reconciliationRequested(previous, element)) {
			modElement.putMetadata("dev.copperbench.previousDeclaredValues",
					WorkspaceFileManager.gson.fromJson(previous.values(), Object.class));
			if (element.values().getAsJsonObject("configurationResolution").get("mode").getAsString().equals("adopt_definition")) {
				storeProductMetadata(modElement, element);
				workspace.markDirty();
				return;
			}
		} else if (previous != null && element.type().equals("block") && !modElement.isCodeLocked()
				&& "drift".equals(string(elementConfiguration(previous), "status", ""))) {
			throw new ElementFieldException("CONFIGURATION_DRIFT", "/configuration", element.id(),
					"Review adopt_definition or reapply_declared before editing this block.");
		}
		if (!element.type().equals("code") && !element.ownership().equals("manual"))
			validateGeneratedUpdatePaths(modElement, element);
		storeProductMetadata(modElement, element);
		updateDefinition(definition, element);
		if (!element.type().equals("code")) modElement.setCodeLock(element.ownership().equals("manual"));
		workspace.markDirty();
		persistGeneratedElement(modElement, previous, element, definition);
	}

	private void validateGeneratedUpdatePaths(ModElement owner, Element element) {
		Path workspaceRoot = workspace.getWorkspaceFolder().toPath().toAbsolutePath().normalize();
		Set<String> current = new LinkedHashSet<>();
		for (Path path : associatedPaths(owner)) current.add(pathKey(path));
		for (Path path : predictedGeneratedPaths(element)) {
			assertCodePathAvailable(owner, path);
			if (!current.contains(pathKey(path)) && Files.exists(path))
				throw new IllegalStateException("Generated path already exists outside this element's ownership: "
						+ displayPath(workspaceRoot, path));
		}
	}

	private void persistGeneratedElement(ModElement modElement, Element previous, Element element,
			GeneratableElement definition) {
		validateCreatorTextures(definition, element);
		if (definition instanceof CustomElement) {
			persistCustomCode(modElement, previous, element, definition);
			generateWorkspaceBaseIfReady();
			return;
		}
		workspace.getModElementManager().storeModElement(definition);
		generateRegisteredSources(definition);
		if (definition instanceof Block block) verifyBlockDefinition(block, element);
	}

	private void generateRegisteredSources(GeneratableElement definition) {
		if (!generatorWorkspaceReady())
			return;
		String generatorId = workspace.getWorkspaceSettings().getCurrentGenerator();
		String type = definition.getModElement().getType().getRegistryName();
		var decision = GeneratorElementCapabilityCatalog.decision(generatorId, type);
		if (!decision.generatable())
			return;
        var scopeIssue = dev.copperbench.core.application.PreviewElementFields.validateGeneration(generatorId, type,
                dev.copperbench.core.application.ElementFieldCodec.gson().toJsonTree(definition).getAsJsonObject());
        if (scopeIssue != null) throw new ElementFieldException(scopeIssue.code(), scopeIssue.path(), null, scopeIssue.message());
        if (definition instanceof Recipe recipe && dev.copperbench.tracks.VersionTrackCatalog.official().requiresPreview(generatorId)) {
            for (Field field : Recipe.class.getFields()) {
                try {
                    if (field.get(recipe) instanceof net.mcreator.element.parts.MItemBlock reference)
                        validatePreviewRecipeReference(reference, "/" + field.getName());
                    else if (field.get(recipe) instanceof net.mcreator.element.parts.MItemBlock[] references)
                        for (int index = 0; index < references.length; index++)
                            validatePreviewRecipeReference(references[index], "/" + field.getName() + "/" + index);
                } catch (IllegalAccessException error) { throw new IllegalStateException(error); }
            }
        }
		try {
			GEValidator.validateAndTryToCorrect(definition, null);
		} catch (GEValidator.ValidationException | AssertionError exception) {
			throw new IllegalStateException("Upstream element validation failed for "
					+ definition.getModElement().getName(), exception);
		}
		if (MCreatorGenerationPreparation.deferred(workspace)) return;
		try {
			generateWorkspaceBaseIfReady();
			if (!workspace.getGenerator().generateElement(definition)) {
				workspace.getGenerator().removeElementFilesAndWorkspaceLinks(definition);
				throw new IllegalStateException("Upstream source generation failed for "
						+ definition.getModElement().getName());
			}
			// The first base generation intentionally runs before element generation so upstream element
			// templates can resolve existing base classes. A newly created element's own Java class does
			// not exist in the import tree until generateElement() writes it, though. Refresh the base once
			// more so shared registries/init files can import that new class before the next real Gradle build.
			generateWorkspaceBaseIfReady();
		} catch (RuntimeException exception) {
			try {
				workspace.getGenerator().removeElementFilesAndWorkspaceLinks(definition);
			} catch (RuntimeException cleanup) {
				exception.addSuppressed(cleanup);
			}
			throw exception;
		}
	}

	/** Generator-owned files rendered from workspace registries: existing language files and current tag files. */
	private Set<Path> registryGeneratedFiles(boolean includeLanguage) throws IOException {
		Set<Path> files = new LinkedHashSet<>();
		if (workspace.getGenerator() == null || workspace.getGeneratorConfiguration() == null) return files;
		Path root = workspace.getWorkspaceFolder().toPath().toAbsolutePath().normalize();
		// Data- and resource-pack generators declare no language files; getLangFilesRoot() then has no root to resolve.
		boolean hasLanguageFiles = workspace.getGeneratorConfiguration().getLanguageFileSpecification().get("root_folder") != null;
		File languageRoot = includeLanguage && hasLanguageFiles ? workspace.getGenerator().getLangFilesRoot() : null;
		if (languageRoot != null && languageRoot.isDirectory()) {
			Path language = languageRoot.toPath().toAbsolutePath().normalize();
			if (language.startsWith(root)) try (var listed = Files.list(language)) {
				listed.filter(Files::isRegularFile).map(path -> path.toAbsolutePath().normalize()).forEach(files::add);
			}
		}
		if (!workspace.getGeneratorConfiguration().getTagsSpecification().isEmpty())
			for (var tag : workspace.getTagElements().keySet()) {
				File file = net.mcreator.generator.TagsUtils.getTagFileFor(workspace, tag);
				if (file != null && file.toPath().toAbsolutePath().normalize().startsWith(root))
					files.add(file.toPath().toAbsolutePath().normalize());
			}
		return files;
	}

	/** Only paths formerly owned by the registry can disappear; hand-written neighbours are untouched. */
	private void reconcileRegistryFiles(FileSnapshot snapshot, Set<Path> before, Set<Path> after) throws IOException {
		Path root = workspace.getWorkspaceFolder().toPath().toAbsolutePath().normalize();
		for (Path added : after) if (!before.contains(added)) FileSnapshot.capture(snapshot.files(), root, added);
		for (Path retired : before) if (!after.contains(retired)) {
			FileSnapshot.capture(snapshot.files(), root, retired);
			Files.deleteIfExists(retired);
		}
	}

	private void generateWorkspaceBaseIfReady() {
		if (generatorWorkspaceReady() && !MCreatorGenerationPreparation.deferred(workspace)
				&& !workspace.getGenerator().generateBase())
			throw new IllegalStateException("Upstream workspace base generation failed");
	}

	private boolean generatorWorkspaceReady() {
		if (workspace.getGenerator() == null || workspace.getGenerator().getGeneratorConfiguration() == null)
			return false;
		java.io.File sourceRoot = workspace.getGenerator().getSourceRoot();
		return sourceRoot != null && sourceRoot.isDirectory();
	}

	private ModElementType<?> modElementType(String type) {
		ModElementType<?> result = switch (type) {
			case "block" -> ModElementType.BLOCK;
			case "item" -> ModElementType.ITEM;
			case "recipe" -> ModElementType.RECIPE;
			case "procedure" -> ModElementType.PROCEDURE;
			case "function" -> ModElementType.FUNCTION;
			case "loottable" -> ModElementType.LOOTTABLE;
			case "achievement" -> ModElementType.ADVANCEMENT;
			default -> ModElementTypeLoader.getModElementType(type);
		};
		if (result == null)
			throw new IllegalStateException("Element type is not registered: " + type);
		return result;
	}

	private GeneratableElement newDefinition(ModElement modElement, Element element) {
		element = withMergedValues(element);
		return switch (element.type()) {
			case "block" -> newBlock(modElement, element);
			case "item" -> newItem(modElement, element);
			case "recipe" -> newRecipe(modElement, element);
			case "procedure" -> {
				Procedure procedure = new Procedure(modElement);
				procedure.procedurexml = procedureXml(element.values());
				yield procedure;
			}
			case "projectile" -> newProjectile(modElement, element);
			case "function" -> newFunction(modElement, element);
			case "loottable" -> newLootTable(modElement, element);
			case "achievement" -> newAchievement(modElement, element);
			default -> newGenericDefinition(modElement, element);
		};
	}

	private GeneratableElement newGenericDefinition(ModElement modElement, Element element) {
		try {
			Class<? extends GeneratableElement> storageClass = modElementType(element.type()).getModElementStorageClass();
			GeneratableElement definition = dev.copperbench.core.application.ElementFieldContract.modelledCreator(element.type())
					? dev.copperbench.core.application.StructuredElementDefaults.forType(element.type(), modElement, workspace, element.displayName())
					: storageClass.getConstructor(ModElement.class).newInstance(modElement);
			applyGenericValues(definition, element);
			return definition;
		} catch (ReflectiveOperationException exception) {
			throw new IllegalStateException("Unable to instantiate upstream element type: " + element.type(), exception);
		}
	}

	private void validateCreatorTextures(GeneratableElement definition, Element element) {
		if (definition instanceof net.mcreator.element.types.Tool tool) {
			tool.texture = canonicalTexture(tool.texture);
			validateTexture(tool.texture == null ? "" : tool.texture.getRawTextureName(), "texture",
					net.mcreator.ui.workspace.resources.TextureType.ITEM, true, element);
		} else if (definition instanceof net.mcreator.element.types.Armor armor) {
			validateArmorTextures(armor, element);
		} else if (definition instanceof net.mcreator.element.types.LivingEntity entity) {
			validateTexture(entity.mobModelTexture, "mobModelTexture",
					net.mcreator.ui.workspace.resources.TextureType.ENTITY, false, element);
		} else if (definition instanceof net.mcreator.element.types.SpecialEntity entity) {
			entity.entityTexture = canonicalTexture(entity.entityTexture);
			entity.itemTexture = canonicalTexture(entity.itemTexture);
			validateTexture(entity.entityTexture == null ? "" : entity.entityTexture.getRawTextureName(), "entityTexture",
					net.mcreator.ui.workspace.resources.TextureType.ENTITY, false, element);
			validateTexture(entity.itemTexture == null ? "" : entity.itemTexture.getRawTextureName(), "itemTexture",
					net.mcreator.ui.workspace.resources.TextureType.ITEM, true, element);
		}
	}

	private void validateArmorTextures(net.mcreator.element.types.Armor armor, Element element) {
		armor.textureHelmet = canonicalTexture(armor.textureHelmet);
		armor.textureBody = canonicalTexture(armor.textureBody);
		armor.textureLeggings = canonicalTexture(armor.textureLeggings);
		armor.textureBoots = canonicalTexture(armor.textureBoots);
		if (armor.enableHelmet) validatePieceTexture(armor.textureHelmet, "textureHelmet", element);
		if (armor.enableBody) validatePieceTexture(armor.textureBody, "textureBody", element);
		if (armor.enableLeggings) validatePieceTexture(armor.textureLeggings, "textureLeggings", element);
		if (armor.enableBoots) validatePieceTexture(armor.textureBoots, "textureBoots", element);

		// One name stands for the two layer files the worn armor is drawn from.
		String path = BlockFieldContract.path(element.values(), "armorTextureFile");
		String name = armor.armorTextureFile;
		if (name == null || name.isBlank())
			throw new ElementFieldException("FIELD_REQUIRED", path, element.id(), "Select an armor texture.");
		File folder = workspace.getFolderManager().getTexturesFolder(net.mcreator.ui.workspace.resources.TextureType.ARMOR);
		if (folder == null) return;
		Path directory = folder.toPath().toAbsolutePath().normalize();
		for (File layer : workspace.getFolderManager().getArmorTextureFilesForName(name)) {
			Path file = layer.toPath().toAbsolutePath().normalize();
			if (!name.matches("[a-z0-9_.-]+") || !file.getParent().equals(directory) || !Files.isRegularFile(file))
				throw new ElementFieldException("FIELD_REFERENCE_INVALID", path, element.id(),
						"Import the armor texture as <name>_layer_1.png and <name>_layer_2.png into "
								+ displayPath(workspace.getWorkspaceFolder().toPath().toAbsolutePath().normalize(), directory)
								+ ", then select <name> without the layer suffix or extension.");
		}
	}

	private void validatePieceTexture(TextureHolder texture, String field, Element element) {
		validateTexture(texture == null ? "" : texture.getRawTextureName(), field,
				net.mcreator.ui.workspace.resources.TextureType.ITEM, true, element);
	}

	private TextureHolder canonicalTexture(TextureHolder texture) {
		if (texture == null || !texture.getRawTextureName().endsWith(".png")) return texture;
		String name = texture.getRawTextureName();
		return new TextureHolder(workspace, name.substring(0, name.length() - 4));
	}

	private void validateTexture(String texture, String field, net.mcreator.ui.workspace.resources.TextureType kind,
			boolean vanillaAllowed, Element element) {
		String path = BlockFieldContract.path(element.values(), field);
		if (texture == null || texture.isBlank())
			throw new ElementFieldException("FIELD_REQUIRED", path, element.id(), "Select a " + kind.getID() + " texture.");
		if (vanillaAllowed && texture.matches("minecraft:[a-z0-9_/]+")) return;
		if (field.equals("mobModelTexture") != texture.endsWith(".png"))
			throw new ElementFieldException("FIELD_REFERENCE_INVALID", path, element.id(),
					field.equals("mobModelTexture") ? "Use the imported entity texture filename, including .png."
							: "Use the texture resource name without the .png extension.");
		if (!texture.matches("[a-z0-9_./-]+"))
			throw new ElementFieldException("FIELD_REFERENCE_INVALID", path, element.id(), "Select a texture from this workspace.");
		Path directory = workspace.getFolderManager().getTexturesFolder(kind).toPath().toAbsolutePath().normalize();
		String filename = texture.endsWith(".png") ? texture : texture + ".png";
		Path file = directory.resolve(filename).normalize();
		if (!file.startsWith(directory) || !Files.isRegularFile(file))
			throw new ElementFieldException("FIELD_REFERENCE_INVALID", path, element.id(),
					"Import the " + kind.getID() + " texture into this workspace and select its resource name.");
	}

	private Block newBlock(ModElement modElement, Element element) {
		Block block = dev.copperbench.core.application.StructuredElementDefaults.block(modElement, workspace, element.displayName());
		applyBlock(block, element);
		return block;
	}

	private void applyBlock(Block block, Element element) {
		var issue = BlockFieldContract.validate(element.values());
		if (issue != null) throw new ElementFieldException(issue.code(), issue.path(), element.id(), issue.message());
		JsonObject values = BlockFieldContract.merged(element.values());
		for (String name : BlockFieldContract.DEFINITION_FIELDS) {
			if (!values.has(name)) continue;
			Field field = BlockFieldContract.field(name);
			try {
				Object value = GENERIC_FIELD_GSON.fromJson(values.get(name), field.getGenericType());
				IWorkspaceDependent.processWorkspaceDependentObjects(value, part -> part.setWorkspace(workspace));
				field.set(block, value);
			} catch (RuntimeException | IllegalAccessException exception) {
				throw new ElementFieldException("FIELD_CONVERSION_FAILED", BlockFieldContract.path(element.values(), name),
						element.id(), "Expected " + field.getGenericType().getTypeName() + "; the definition was not saved.");
			}
		}
		block.name = element.displayName();
		if (block.guiBoundTo != null && !block.guiBoundTo.isBlank()) {
			ModElement gui = workspace.getModElementByName(block.guiBoundTo);
			if (gui == null || !gui.getTypeString().equals("gui"))
				throw new ElementFieldException("FIELD_REFERENCE_INVALID", "/guiBoundTo", element.id(), "Select an existing GUI element.");
		}
	}

	/** Read the bytes actually stored by the upstream writer before advancing the product revision. */
	private void verifyBlockDefinition(Block block, Element element) {
		Path file = workspace.getFolderManager().getModElementsDir().toPath().resolve(element.name() + ".mod.json");
		try {
			JsonObject actual = JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonObject("definition");
			JsonObject values = BlockFieldContract.merged(element.values());
			for (String name : BlockFieldContract.DEFINITION_FIELDS) {
				if (!values.has(name)) continue;
				Field field = BlockFieldContract.field(name);
				Object persisted = GENERIC_FIELD_GSON.fromJson(actual.get(name), field.getGenericType());
				Object requested = GENERIC_FIELD_GSON.fromJson(values.get(name), field.getGenericType());
				if (!GENERIC_FIELD_GSON.toJsonTree(persisted).equals(GENERIC_FIELD_GSON.toJsonTree(requested)))
					throw new IllegalStateException("Persisted block field differs from the request: " + name);
			}
			if (!element.displayName().equals(actual.get("name").getAsString()))
				throw new IllegalStateException("Persisted block display name differs from the request");
		} catch (IOException exception) {
			throw new IllegalStateException("Cannot verify the stored block definition", exception);
		}
	}

	private Item newItem(ModElement modElement, Element element) {
		Item item = dev.copperbench.core.application.StructuredElementDefaults.item(modElement, workspace, element.displayName());
		applyItem(item, element);
		return item;
	}

	private void applyItem(Item item, Element element) {
		JsonObject values = element.values();
		boolean wasFood = item.isFood;
		applyGenericValues(item, element);
		// Callers reach here through newDefinition/updateDefinition, which merge /fields aliases into values.
		dev.copperbench.core.application.StructuredElementDefaults.applyFoodDefaults(item, wasFood, values);
		item.name = element.displayName();
		item.texture = new TextureHolder(workspace, string(values, "texture", "minecraft:barrier"));
		int stackSize = integer(values, "stackSize", item.stackSize);
		stackSize = integer(values, "maxStackSize", stackSize);
		if (values.has("fields") && values.get("fields").isJsonObject())
			stackSize = integer(values.getAsJsonObject("fields"), "maxStackSize", stackSize);
		item.stackSize = stackSize;
	}

	private Projectile newProjectile(ModElement modElement, Element element) {
		Projectile projectile = new Projectile(modElement);
		applyProjectileDefaults(projectile, element);
		return projectile;
	}

	private void applyProjectileDefaults(Projectile projectile, Element element) {
		JsonObject values = element.values();
		projectile.projectileItem = new MItemBlock(workspace, string(values, "projectileItem", "Items.ARROW"));
		projectile.entityModel = string(values, "entityModel", "Default");
		projectile.customModelTexture = string(values, "customModelTexture", "");
		projectile.actionSound = new Sound(workspace, string(values, "actionSound", ""));
		projectile.power = decimal(values, "power", 1.0);
		projectile.damage = decimal(values, "damage", 5.0);
		projectile.knockback = integer(values, "knockback", 5);
		projectile.showParticles = bool(values, "showParticles", false);
		projectile.disableGravity = bool(values, "disableGravity", false);
		projectile.igniteFire = bool(values, "igniteFire", false);
		projectile.disableDiscarding = bool(values, "disableDiscarding", false);
		projectile.onHitsBlock = procedureReference(values, "onHitsBlock");
		projectile.onHitsPlayer = procedureReference(values, "onHitsPlayer");
		projectile.onHitsEntity = procedureReference(values, "onHitsEntity");
		projectile.onFlyingTick = procedureReference(values, "onFlyingTick");
	}

	private net.mcreator.element.parts.procedure.Procedure procedureReference(JsonObject values, String key) {
		// ProcedureReferences has checked the name against the whole plan, which may create the procedure later.
		if (string(values, key, "").isBlank()) return null;
		return GENERIC_FIELD_GSON.fromJson(values.get(key), net.mcreator.element.parts.procedure.Procedure.class);
	}

	private Recipe newRecipe(ModElement modElement, Element element) {
		Recipe recipe = dev.copperbench.core.application.StructuredElementDefaults.recipe(modElement, workspace, element.name());
		applyGenericValues(recipe, element);
		recipe.name = element.name();
		return recipe;
	}

	private Function newFunction(ModElement modElement, Element element) {
		Function function = new Function(modElement);
		applyFunction(function, element);
		return function;
	}

	private void applyFunction(Function function, Element element) {
		JsonObject values = element.values();
		function.name = string(values, "name", element.name()).toLowerCase(java.util.Locale.ROOT);
		function.namespace = string(values, "namespace", "mod");
		if (values.has("commands") && values.get("commands").isJsonArray()) {
			function.code = dev.copperbench.core.application.FunctionFieldContract.body(values.getAsJsonArray("commands"));
		} else function.code = string(values, "code", "# New Copperbench function\n");
	}

	private LootTable newLootTable(ModElement modElement, Element element) {
		LootTable lootTable = new LootTable(modElement);
		applyLootTable(lootTable, element);
		return lootTable;
	}

	private void applyLootTable(LootTable lootTable, Element element) {
		JsonObject values = element.values();
		lootTable.name = string(values, "name", element.name()).toLowerCase(java.util.Locale.ROOT);
		lootTable.namespace = string(values, "namespace", "mod");
		lootTable.type = string(values, "type", "Generic");
		lootTable.pools = new java.util.ArrayList<>();
		if (!values.has("pools") || !values.get("pools").isJsonArray()) return;
		for (var rawPool : values.getAsJsonArray("pools")) {
			JsonObject value = rawPool.getAsJsonObject();
			LootTable.Pool pool = new LootTable.Pool();
			pool.minrolls = integer(value, "minRolls", 1);
			pool.maxrolls = integer(value, "maxRolls", pool.minrolls);
			pool.hasbonusrolls = bool(value, "hasBonusRolls", false);
			pool.minbonusrolls = integer(value, "minBonusRolls", 0);
			pool.maxbonusrolls = integer(value, "maxBonusRolls", pool.minbonusrolls);
			for (var rawEntry : array(value, "entries")) {
				JsonObject source = rawEntry.getAsJsonObject();
				LootTable.Pool.Entry entry = new LootTable.Pool.Entry();
				entry.type = string(source, "type", "item");
				entry.item = new MItemBlock(workspace, string(source, "item", "Blocks.STONE"));
				entry.weight = integer(source, "weight", 1);
				entry.minCount = integer(source, "minCount", 1);
				entry.maxCount = integer(source, "maxCount", entry.minCount);
				entry.minEnchantmentLevel = integer(source, "minEnchantmentLevel", 0);
				entry.maxEnchantmentLevel = integer(source, "maxEnchantmentLevel", entry.minEnchantmentLevel);
				entry.affectedByFortune = bool(source, "affectedByFortune", false);
				entry.explosionDecay = bool(source, "explosionDecay", false);
				entry.silkTouchMode = integer(source, "silkTouchMode", 0);
				pool.entries.add(entry);
			}
			lootTable.pools.add(pool);
		}
	}

	private Achievement newAchievement(ModElement modElement, Element element) {
		Achievement achievement = new Achievement(modElement);
		applyAchievement(achievement, element);
		return achievement;
	}

	private void applyAchievement(Achievement achievement, Element element) {
		JsonObject values = element.values();
		achievement.achievementName = string(values, "title", element.displayName());
		achievement.achievementDescription = string(values, "description", "");
		achievement.achievementIcon = new MItemBlock(workspace, string(values, "icon", "Blocks.STONE"));
		achievement.background = string(values, "background", "Default");
		achievement.disableDisplay = bool(values, "disableDisplay", false);
		achievement.showPopup = bool(values, "showPopup", true);
		achievement.announceToChat = bool(values, "announceToChat", true);
		achievement.hideIfNotCompleted = bool(values, "hideIfNotCompleted", false);
		achievement.rewardLoot = strings(values, "rewardLoot");
		achievement.rewardRecipes = strings(values, "rewardRecipes");
		String rewardFunction = string(values, "rewardFunction", "");
		achievement.rewardFunction = rewardFunction.isBlank() ? null : rewardFunction;
		achievement.rewardXP = integer(values, "rewardXP", 0);
		achievement.achievementType = string(values, "frame", "task");
		achievement.parent = new AchievementEntry(workspace, string(values, "parent", "ROOT"));
		achievement.triggerxml = string(values, "triggerxml", EMPTY_ADVANCEMENT_TRIGGER_XML);
	}

	private void updateDefinition(GeneratableElement definition, Element element) {
		element = withMergedValues(element);
			switch (definition) {
			case Block block -> applyBlock(block, element);
			case Item item -> applyItem(item, element);
			case Recipe recipe -> { applyGenericValues(recipe, element); recipe.name = element.name(); }
			case Procedure procedure -> procedure.procedurexml = procedureXml(element.values());
			case Projectile projectile -> applyProjectileDefaults(projectile, element);
			case Function function -> applyFunction(function, element);
			case LootTable lootTable -> applyLootTable(lootTable, element);
			case Achievement achievement -> applyAchievement(achievement, element);
			default -> applyGenericValues(definition, element);
		}
	}

    private void validatePreviewRecipeReference(net.mcreator.element.parts.MItemBlock reference, String path) {
        if (reference == null || !reference.getUnmappedValue().startsWith("CUSTOM:")) return;
        String name = net.mcreator.generator.GeneratorWrapper.getElementPlainName(reference.getUnmappedValue());
        ModElement target = workspace.getModElementByName(name);
        if (target == null || !Set.of("item", "block").contains(target.getTypeString()))
            throw new ElementFieldException("FIELD_REFERENCE_INVALID", path, null, "Select an existing workspace item or block: " + name);
    }

	private void validateSupportedChanges(Element previous, Element element) {
		if (previous != null && previous.values().equals(element.values())) return;
		var creationIssue = dev.copperbench.core.application.ElementFieldContract.validateCreation(element.type(), element.values());
		if (creationIssue != null) throw new ElementFieldException(creationIssue.code(), creationIssue.path(), element.id(), creationIssue.message());
		var scopeIssue = dev.copperbench.core.application.PreviewElementFields.validateChange(
                workspace.getWorkspaceSettings().getCurrentGenerator(), element.type(),
                previous == null ? new JsonObject() : previous.values(), element.values());
        if (scopeIssue != null) throw new ElementFieldException(scopeIssue.code(), scopeIssue.path(), element.id(), scopeIssue.message());
		var issue = ElementMappingSupport.unsupportedChange(element.type(), previous == null ? new JsonObject() : previous.values(), element.values());
		if (issue != null) throw new ElementFieldException(issue.code(), issue.path(), element.id(), issue.message());
		if (previous != null && !Set.of("function", "loottable").contains(element.type())
				&& !java.util.Objects.equals(BlockFieldContract.merged(previous.values()).get("name"), BlockFieldContract.merged(element.values()).get("name")))
			throw new ElementFieldException("FIELD_READ_ONLY", "/name", element.id(), "Internal names are not changed by field edits.");
		JsonObject values = element.values();
		if (values.has("fields")) {
			if (!values.get("fields").isJsonObject()) throw new ElementFieldException("FIELD_TYPE_INVALID", "/fields", element.id(), "fields must be an object.");
			for (var entry : values.getAsJsonObject("fields").entrySet())
				if (values.has(entry.getKey()) && !values.get(entry.getKey()).equals(entry.getValue()))
					throw new ElementFieldException("FIELD_ALIAS_CONFLICT", "/fields/" + entry.getKey(), element.id(), "Conflicting field spellings.");
		}
		if (previous != null && element.type().equals("loottable")) validateLootTablePreservation(element);
		if (GenericFieldInputContract.appliesTo(element.type())) {
			JsonObject merged = BlockFieldContract.merged(element.values());
			for (Field field : modElementType(element.type()).getModElementStorageClass().getFields()) {
				if (Modifier.isStatic(field.getModifiers()) || Modifier.isFinal(field.getModifiers())
						|| Modifier.isTransient(field.getModifiers()) || !merged.has(field.getName())) continue;
				var inputIssue = GenericFieldInputContract.validate(field, merged.get(field.getName()), BlockFieldContract.path(element.values(), field.getName()));
				if (inputIssue != null) throw new ElementFieldException(inputIssue.code(), inputIssue.path(), element.id(), inputIssue.message());
			}
			if (previous != null) validateGenericFieldPreservation(element);
		}
	}

	private void validateGenericFieldPreservation(Element element) {
		ModElement existing = find(element.id());
		if (existing == null) return;
		Path path = workspace.getFolderManager().getModElementsDir().toPath().resolve(existing.getName() + ".mod.json");
		if (!Files.isRegularFile(path)) return;
		try {
			JsonObject raw = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
			JsonObject definition = raw.has("definition") && raw.get("definition").isJsonObject() ? raw.getAsJsonObject("definition") : raw;
			var issue = GenericFieldInputContract.preservationIssue(existing.getType().getModElementStorageClass(), definition);
			if (issue != null) throw new ElementFieldException(issue.code(), issue.path(), element.id(), issue.message());
		} catch (IOException exception) {
			throw new IllegalStateException("Cannot inspect imported nested fields before writing", exception);
		}
	}

	private void validateLootTablePreservation(Element element) {
		ModElement existing = find(element.id());
		if (existing == null) return;
		Path path = workspace.getFolderManager().getModElementsDir().toPath().resolve(existing.getName() + ".mod.json");
		if (!Files.isRegularFile(path)) return;
		try {
			JsonObject raw = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
			JsonObject definition = raw.has("definition") && raw.get("definition").isJsonObject() ? raw.getAsJsonObject("definition") : raw;
			var issue = LootTableFieldContract.preservationIssue(definition);
			if (issue != null) throw new ElementFieldException(issue.code(), issue.path(), element.id(), issue.message());
		} catch (IOException exception) {
			throw new IllegalStateException("Cannot inspect imported loot table fields before writing", exception);
		}
	}

	private static Element withMergedValues(Element element) {
		return new Element(element.id(), element.type(), element.name(), element.displayName(), element.state(), element.ownership(),
				element.updatedAt(), BlockFieldContract.merged(element.values()));
	}

	/**
	 * The upstream model classes expose their editable fields as public members. Mapping only
	 * fields present in the Copperbench value object keeps type-specific defaults intact while
	 * allowing newly added upstream fields to round-trip without another gateway switch.
	 */
	private void applyGenericValues(GeneratableElement definition, Element element) {
		JsonObject values = element.values();
		for (Field field : definition.getClass().getFields()) {
			if (Modifier.isStatic(field.getModifiers()) || Modifier.isFinal(field.getModifiers()) || Modifier.isTransient(field.getModifiers())) continue;
			com.google.gson.JsonElement raw = values.get(field.getName());
			if (raw != null && values.has("fields") && values.get("fields").isJsonObject()
					&& values.getAsJsonObject("fields").has(field.getName())
					&& !raw.equals(values.getAsJsonObject("fields").get(field.getName())))
				throw new ElementFieldException("FIELD_ALIAS_CONFLICT", "/fields/" + field.getName(), element.id(),
						"Supply one spelling of this field or equal values in both forms.");
			if ((raw == null || raw.isJsonNull()) && values.has("fields") && values.get("fields").isJsonObject())
				raw = values.getAsJsonObject("fields").get(field.getName());
			if (raw == null) continue;
			validatePrimitiveInput(field, raw, element);
			try {
				Object value = GENERIC_FIELD_GSON.fromJson(raw, field.getGenericType());
				IWorkspaceDependent.processWorkspaceDependentObjects(value,
						workspaceDependent -> workspaceDependent.setWorkspace(workspace));
				field.set(definition, value);
			} catch (RuntimeException | IllegalAccessException exception) {
				throw new ElementFieldException("FIELD_CONVERSION_FAILED", BlockFieldContract.path(values, field.getName()),
						element.id(), "Expected " + field.getGenericType().getTypeName() + "; no changes were saved.");
			}
		}
		try {
			Field name = definition.getClass().getField("name");
			if (name.getType() == String.class && values.has("displayName"))
				name.set(definition, element.displayName());
			else if (!values.has("name") && name.getType() == String.class
					&& (name.get(definition) == null || ((String) name.get(definition)).isBlank()))
				name.set(definition, element.displayName());
		} catch (NoSuchFieldException | IllegalAccessException ignored) {
			// Some upstream types intentionally do not expose a name field.
		}
		dev.copperbench.core.application.StructuredElementDefaults.fillStrings(definition);
		if (definition instanceof net.mcreator.element.types.LivingEntity entity && !values.has("mobName"))
			entity.mobName = element.displayName();
	}

	private static void validatePrimitiveInput(Field field, JsonElement raw, Element element) {
		Class<?> type = field.getType();
		String path = BlockFieldContract.path(element.values(), field.getName());
		if (raw.isJsonNull()) {
			if (type.isPrimitive()) throw new ElementFieldException("FIELD_TYPE_INVALID", path, element.id(), "Primitive fields cannot be null.");
			return;
		}
		if ((type == boolean.class || type == Boolean.class) && (!raw.isJsonPrimitive() || !raw.getAsJsonPrimitive().isBoolean())
				|| type == String.class && (!raw.isJsonPrimitive() || !raw.getAsJsonPrimitive().isString()))
			throw new ElementFieldException("FIELD_TYPE_INVALID", path, element.id(), "Expected " + type.getSimpleName() + ".");
		if (type.isPrimitive() && type != boolean.class && type != char.class || Number.class.isAssignableFrom(type)) {
			if (!raw.isJsonPrimitive() || !raw.getAsJsonPrimitive().isNumber() || !Double.isFinite(raw.getAsDouble()))
				throw new ElementFieldException("FIELD_TYPE_INVALID", path, element.id(), "Expected a finite number.");
			double value = raw.getAsDouble();
			var numeric = field.getAnnotation(net.mcreator.element.types.interfaces.Numeric.class);
			boolean integer = type == byte.class || type == short.class || type == int.class || type == long.class
					|| type == Byte.class || type == Short.class || type == Integer.class || type == Long.class;
			if (integer && !BlockFieldContract.isIntegerInStorageRange(raw, type)
					|| (type == float.class || type == Float.class) && !Float.isFinite(raw.getAsFloat())
					|| numeric != null && (value < numeric.min() || value > numeric.max()))
				throw new ElementFieldException("FIELD_VALUE_OUT_OF_RANGE", path, element.id(), "The value is outside the field's declared numeric range or is not an integer.");
		}
		var options = field.getAnnotation(net.mcreator.element.types.interfaces.LimitedOptions.class);
		if (options != null && (type == int.class ? raw.getAsInt() < 0 || raw.getAsInt() >= options.value().length
				: type == String.class && !java.util.Arrays.asList(options.value()).contains(raw.getAsString())))
			throw new ElementFieldException("FIELD_ENUM_INVALID", path, element.id(), "Choose one of " + java.util.Arrays.toString(options.value()));
	}

	private void persistCustomCode(ModElement modElement, Element previous, Element element,
			GeneratableElement definition) {
		if (workspace.getGenerator() == null)
			throw new IllegalStateException("A generator is required to persist a code element");
		if (modElement.getAssociatedFiles().isEmpty() && !workspace.getGenerator().generateElement(definition))
			throw new IllegalStateException("The generator could not create the code element source file");
		List<File> associated = new java.util.ArrayList<>(modElement.getAssociatedFiles());
		File source = associated.stream().filter(file -> file.getName().endsWith(".java")).findFirst()
				.orElseThrow(() -> new IllegalStateException("The code element has no generated Java source file"));
		if (previous != null) validateCodeSourceChanges(previous, element, source.toPath());
		String code = element.values().has("code") && element.values().get("code").isJsonPrimitive()
				? element.values().get("code").getAsString() : null;
		boolean primaryChanged = previous == null || !sameJsonMember(previous.values(), element.values(), "code");
		if (primaryChanged && code != null) {
			assertCodePathAvailable(modElement, source.toPath());
			try {
				Files.writeString(source.toPath(), code, java.nio.charset.StandardCharsets.UTF_8);
			} catch (IOException exception) {
				throw new IllegalStateException("Unable to write the code element source file", exception);
			}
		}
		persistCodeBundle(modElement, previous, element, source.toPath(), associated);
		synchronizeCodeMetadataFromDisk(modElement, element, source.toPath());
		modElement.setCodeLock(true);
	}

	private void persistCodeBundle(ModElement modElement, Element previousElement, Element element, Path primarySource,
			List<File> associated) {
		Path workspaceRoot = workspace.getWorkspaceFolder().toPath().toAbsolutePath().normalize();
		Path primary = primarySource.toAbsolutePath().normalize();
		Path base = primary.getParent();
		List<Path> previousManagedPaths = managedCodeBundlePaths(modElement, workspaceRoot);
		Map<String, CodeBundleFile> previousFiles = previousElement == null ? Map.of()
				: codeBundleFiles(previousElement.values(), base, primary);
		Map<String, CodeBundleFile> nextFiles = codeBundleFiles(element.values(), base, primary);

		// Validate the complete desired ownership set before deleting or writing anything. This makes an
		// ownership conflict atomic even when the payload contains several helper files.
		for (var entry : nextFiles.entrySet()) {
			CodeBundleFile file = entry.getValue();
			assertCodePathAvailable(modElement, file.path());
			if (!previousFiles.containsKey(entry.getKey()) && Files.exists(file.path()))
				throw new IllegalStateException("Code bundle path already exists outside this element's managed source set: "
						+ workspaceRoot.relativize(file.path()));
		}
		for (Path path : previousManagedPaths) {
			if (!nextFiles.containsKey(pathKey(path))) assertCodePathAvailable(modElement, path);
		}

		for (Path path : previousManagedPaths) {
			if (nextFiles.containsKey(pathKey(path))) continue;
			try {
				Files.deleteIfExists(path);
			} catch (IOException exception) {
				throw new IllegalStateException("Unable to remove stale code bundle file " + path.getFileName(), exception);
			}
		}

		List<File> retained = associated.stream()
				.filter(file -> previousManagedPaths.stream()
						.noneMatch(path -> pathKey(path).equals(pathKey(file.toPath()))))
				.collect(java.util.stream.Collectors.toCollection(java.util.ArrayList::new));
		List<String> storedPaths = new java.util.ArrayList<>();
		for (var entry : nextFiles.entrySet()) {
			CodeBundleFile file = entry.getValue();
			CodeBundleFile old = previousFiles.get(entry.getKey());
			if (old == null || !old.code().equals(file.code())) {
				try {
					Files.createDirectories(file.path().getParent());
					Files.writeString(file.path(), file.code(), java.nio.charset.StandardCharsets.UTF_8);
				} catch (IOException exception) {
					throw new IllegalStateException("Unable to write code bundle file " + file.path().getFileName(), exception);
				}
			}
			retained.add(file.path().toFile());
			storedPaths.add(workspaceRoot.relativize(file.path()).toString().replace(File.separator, "/"));
		}
		modElement.setAssociatedFiles(retained);
		modElement.putMetadata(CODE_FILES_METADATA, storedPaths);
	}

	private Map<String, CodeBundleFile> codeBundleFiles(JsonObject values, Path base, Path primarySource) {
		Map<String, CodeBundleFile> result = new LinkedHashMap<>();
		JsonArray files = values.has("codeFiles") && values.get("codeFiles").isJsonArray()
				? values.getAsJsonArray("codeFiles") : new JsonArray();
		for (JsonElement raw : files) {
			if (!raw.isJsonObject()) throw new IllegalStateException("Each code bundle file must be an object");
			JsonObject file = raw.getAsJsonObject();
			if (!file.has("path") || !file.get("path").isJsonPrimitive()
					|| !file.has("code") || !file.get("code").isJsonPrimitive())
				throw new IllegalStateException("Each code bundle file requires path and code");
			Path target = base.resolve(file.get("path").getAsString().replace('\\', '/')).toAbsolutePath().normalize();
			if (!target.startsWith(base) || pathKey(target).equals(pathKey(primarySource)))
				throw new IllegalStateException(
						"Code bundle path escapes the generated source package or replaces the primary source");
			String key = pathKey(target);
			if (result.containsKey(key))
				throw new IllegalStateException("Multiple code bundle entries claim the same physical path: "
						+ file.get("path").getAsString());
			result.put(key, new CodeBundleFile(target, file.get("code").getAsString()));
		}
		return result;
	}

	private List<Path> managedCodeBundlePaths(ModElement modElement, Path workspaceRoot) {
		List<Path> result = new java.util.ArrayList<>();
		Object stored = modElement.getMetadata(CODE_FILES_METADATA);
		if (stored instanceof List<?> paths) {
			for (Object value : paths) {
				Path path = workspaceRoot.resolve(value.toString()).toAbsolutePath().normalize();
				if (path.startsWith(workspaceRoot)) result.add(path);
			}
		}
		return result;
	}

	private void assertCodePathAvailable(ModElement owner, Path candidate) {
		Path workspaceRoot = workspace.getWorkspaceFolder().toPath().toAbsolutePath().normalize();
		String candidateKey = pathKey(candidate);
		for (ModElement other : workspace.getModElements()) {
			if (other == owner) continue;
			Set<String> otherPaths = new LinkedHashSet<>();
			for (Path associated : associatedPaths(other)) otherPaths.add(pathKey(associated));
			for (Path path : managedCodeBundlePaths(other, workspaceRoot)) otherPaths.add(pathKey(path));
			if (otherPaths.contains(candidateKey))
				throw new IllegalStateException("Managed source path is already owned by element '"
						+ other.getName() + "': " + workspaceRoot.relativize(candidate.toAbsolutePath().normalize()));
		}
	}

	private void synchronizeCodeMetadataFromDisk(ModElement modElement, Element element, Path primarySource) {
		JsonObject liveValues = element.values().deepCopy();
		JsonObject fingerprints = new JsonObject();
		try {
			if (liveValues.has("code") && Files.isRegularFile(primarySource)) {
				liveValues.addProperty("code", Files.readString(primarySource, java.nio.charset.StandardCharsets.UTF_8));
				fingerprints.addProperty("$primary", fingerprint(primarySource));
			}
			if (liveValues.has("codeFiles") && liveValues.get("codeFiles").isJsonArray()) {
				Path base = primarySource.toAbsolutePath().normalize().getParent();
				JsonArray refreshed = new JsonArray();
				for (JsonElement raw : liveValues.getAsJsonArray("codeFiles")) {
					JsonObject file = raw.getAsJsonObject().deepCopy();
					String relative = file.get("path").getAsString().replace('\\', '/');
					Path target = base.resolve(relative).toAbsolutePath().normalize();
					if (Files.isRegularFile(target)) {
						file.addProperty("code", Files.readString(target, java.nio.charset.StandardCharsets.UTF_8));
						fingerprints.addProperty(relative, fingerprint(target));
					}
					refreshed.add(file);
				}
				liveValues.add("codeFiles", refreshed);
			}
		} catch (IOException exception) {
			throw new IllegalStateException("Unable to synchronize live code metadata from disk", exception);
		}
		liveValues.add("sourceFingerprints", fingerprints);
		dev.copperbench.core.application.CodeFieldContract.refreshStoredAliases(liveValues);
		element.values().entrySet().clear();
		for (var entry : liveValues.entrySet()) element.values().add(entry.getKey(), entry.getValue().deepCopy());
		modElement.putMetadata(ELEMENT_VALUES_METADATA,
				WorkspaceFileManager.gson.fromJson(liveValues, Object.class));
	}

	private void validateCodeSourceChanges(Element previous, Element element, Path primarySource) {
		Path workspaceRoot = workspace.getWorkspaceFolder().toPath().toAbsolutePath().normalize();
		Path primary = primarySource.toAbsolutePath().normalize();
		if (!sameJsonMember(previous.values(), element.values(), "code")) {
			String expected = expectedFingerprint(element.values(), previous.values(), "$primary",
					string(previous.values(), "code", ""));
			assertSourceFingerprint(primary, expected, "/code", workspaceRoot);
		}

		Map<String, CodeBundleFile> previousFiles = codeBundleFiles(previous.values(), primary.getParent(), primary);
		Map<String, CodeBundleFile> nextFiles = codeBundleFiles(element.values(), primary.getParent(), primary);
		for (var entry : previousFiles.entrySet()) {
			CodeBundleFile old = entry.getValue();
			CodeBundleFile next = nextFiles.get(entry.getKey());
			if (next != null && old.code().equals(next.code())) continue;
			String relative = relativeCodePath(primary.getParent(), old.path());
			String expected = expectedFingerprint(element.values(), previous.values(), relative, old.code());
			assertSourceFingerprint(old.path(), expected, "/codeFiles", workspaceRoot);
		}
	}

	private static String expectedFingerprint(JsonObject currentValues, JsonObject previousValues, String key,
			String fallbackCode) {
		String current = fingerprintValue(currentValues, key);
		if (current != null) return current;
		String previous = fingerprintValue(previousValues, key);
		return previous != null ? previous
				: fingerprint(fallbackCode.getBytes(java.nio.charset.StandardCharsets.UTF_8));
	}

	private static String fingerprintValue(JsonObject values, String key) {
		if (!values.has("sourceFingerprints") || !values.get("sourceFingerprints").isJsonObject()) return null;
		JsonElement raw = values.getAsJsonObject("sourceFingerprints").get(key);
		return raw != null && raw.isJsonPrimitive() ? raw.getAsString() : null;
	}

	private void assertSourceFingerprint(Path path, String expected, String fieldPath, Path workspaceRoot) {
		String actual;
		try {
			actual = Files.isRegularFile(path) ? fingerprint(path) : "missing";
		} catch (IOException exception) {
			throw new IllegalStateException("Unable to fingerprint source file " + path, exception);
		}
		if (expected.equals(actual)) return;
		Path normalized = path.toAbsolutePath().normalize();
		String displayPath = normalized.startsWith(workspaceRoot)
				? workspaceRoot.relativize(normalized).toString().replace(File.separatorChar, '/') : normalized.toString();
		throw new WorkspaceSourceConflictException(fieldPath, displayPath, expected, actual);
	}

	private static String relativeCodePath(Path base, Path path) {
		return base.toAbsolutePath().normalize().relativize(path.toAbsolutePath().normalize()).toString()
				.replace(File.separatorChar, '/');
	}

	private static String fingerprint(Path path) throws IOException {
		return fingerprint(Files.readAllBytes(path));
	}

	private static String fingerprint(byte[] bytes) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
		} catch (NoSuchAlgorithmException exception) {
			throw new AssertionError("JVM must provide SHA-256", exception);
		}
	}

	private static boolean sameJsonMember(JsonObject left, JsonObject right, String key) {
		JsonElement leftValue = left.has(key) ? left.get(key) : JsonNull.INSTANCE;
		JsonElement rightValue = right.has(key) ? right.get(key) : JsonNull.INSTANCE;
		return leftValue.equals(rightValue);
	}

	private static String pathKey(Path path) {
		String normalized = path.toAbsolutePath().normalize().toString();
		return File.separatorChar == '\\' ? normalized.toLowerCase(Locale.ROOT) : normalized;
	}

	private record CodeBundleFile(Path path, String code) {
	}

	private record PlannedSourceOwner(UUID elementId, String name) {
	}

	private void delete(ModElement modElement, boolean checkpoint) {
		if (modElement == null)
			throw new IllegalStateException("Element is missing from upstream workspace");
		if (checkpoint)
			workspace.getHistoryManager().importantCheckpoint("copperbench_before_delete", modElement.getName());
		workspace.removeModElement(modElement);
	}

	private void storeProductMetadata(ModElement modElement, Element element) {
		modElement.putMetadata(ELEMENT_ID_METADATA, element.id().toString());
		modElement.putMetadata(ELEMENT_VALUES_METADATA,
				WorkspaceFileManager.gson.fromJson(element.values(), Object.class));
	}

	private String procedureXml(JsonObject values) {
		return values.has("procedurexml") && values.get("procedurexml").isJsonPrimitive()
				? values.get("procedurexml").getAsString() : EMPTY_PROCEDURE_XML;
	}

	private static String string(JsonObject object, String key, String fallback) {
		return object.has(key) && object.get(key).isJsonPrimitive() ? object.get(key).getAsString() : fallback;
	}

	private static int integer(JsonObject object, String key, int fallback) {
		return object.has(key) && object.get(key).isJsonPrimitive() ? object.get(key).getAsInt() : fallback;
	}

	private static double decimal(JsonObject object, String key, double fallback) {
		return object.has(key) && object.get(key).isJsonPrimitive() ? object.get(key).getAsDouble() : fallback;
	}

	private static boolean bool(JsonObject object, String key, boolean fallback) {
		return object.has(key) && object.get(key).isJsonPrimitive() ? object.get(key).getAsBoolean() : fallback;
	}

	private static com.google.gson.JsonArray array(JsonObject object, String key) {
		return object.has(key) && object.get(key).isJsonArray() ? object.getAsJsonArray(key) : new com.google.gson.JsonArray();
	}

	private static List<String> strings(JsonObject object, String key) {
		List<String> result = new java.util.ArrayList<>();
		array(object, key).forEach(value -> result.add(value.getAsString()));
		return result;
	}

	private ModElement find(UUID elementId) {
		for (ModElement element : workspace.getModElements()) {
			Object storedId = element.getMetadata(ELEMENT_ID_METADATA);
			if (storedId != null && elementId.toString().equals(String.valueOf(storedId)))
				return element;
			UUID derived = MCreatorWorkspaceStateMapper.elementId(workspaceId, element);
			if (derived.equals(elementId))
				return element;
		}
		return null;
	}

	private record FileSnapshot(Map<Path, byte[]> files) {

		private static FileSnapshot capture(Workspace workspace, String elementName, ModElement existing)
				throws IOException {
			return capture(workspace, elementName, existing, List.of());
		}

		private static FileSnapshot capture(Workspace workspace, String elementName, ModElement existing,
				List<Path> plannedPaths) throws IOException {
			Path root = workspace.getWorkspaceFolder().toPath().toAbsolutePath().normalize();
			Map<Path, byte[]> files = new LinkedHashMap<>();
			capture(files, root, workspace.getFileManager().getWorkspaceFile().toPath());
			capture(files, root, workspace.getFolderManager().getModElementsDir().toPath()
					.resolve(elementName + ".mod.json"));
			if (existing != null) {
				for (var associated : associatedPaths(existing))
					capture(files, root, associated);
			}
			if (plannedPaths != null)
				for (Path planned : plannedPaths) capture(files, root, planned);
			return new FileSnapshot(files);
		}

		private static FileSnapshot capturePlan(Workspace workspace, WorkspaceState before, WorkspaceState after,
				UUID workspaceId, List<Path> plannedPaths) throws IOException {
			Path root = workspace.getWorkspaceFolder().toPath().toAbsolutePath().normalize();
			Map<Path, byte[]> files = new LinkedHashMap<>();
			capture(files, root, workspace.getFileManager().getWorkspaceFile().toPath());
			Map<UUID, Element> beforeElements = new LinkedHashMap<>();
			for (Element element : before.elements()) beforeElements.put(element.id(), element);
			Map<UUID, Element> afterElements = new LinkedHashMap<>();
			for (Element element : after.elements()) afterElements.put(element.id(), element);

			for (Element previous : beforeElements.values()) {
				Element next = afterElements.get(previous.id());
				if (next != null && sameContent(previous, next)) continue;
				ModElement existing = find(workspace, workspaceId, previous.id());
				capture(files, root, workspace.getFolderManager().getModElementsDir().toPath()
						.resolve(previous.name() + ".mod.json"));
				if (existing != null)
					for (var associated : associatedPaths(existing)) capture(files, root, associated);
			}
			for (Element next : afterElements.values()) {
				if (beforeElements.containsKey(next.id())) continue;
				capture(files, root, workspace.getFolderManager().getModElementsDir().toPath()
						.resolve(next.name() + ".mod.json"));
			}
			for (Path planned : plannedPaths) capture(files, root, planned);
			return new FileSnapshot(files);
		}

		private static ModElement find(Workspace workspace, UUID workspaceId, UUID elementId) {
			for (ModElement element : workspace.getModElements()) {
				Object storedId = element.getMetadata(ELEMENT_ID_METADATA);
				if (storedId != null && elementId.toString().equals(String.valueOf(storedId))) return element;
				if (MCreatorWorkspaceStateMapper.elementId(workspaceId, element).equals(elementId)) return element;
			}
			return null;
		}

		private static void capture(Map<Path, byte[]> files, Path root, Path candidate) throws IOException {
			Path normalized = candidate.toAbsolutePath().normalize();
			if (!normalized.startsWith(root))
				throw new IOException("Workspace mutation referenced a file outside the workspace: " + normalized);
			if (!files.containsKey(normalized))
				files.put(normalized, Files.isRegularFile(normalized) ? Files.readAllBytes(normalized) : null);
		}

		/** Adds files whose current bytes must come back on restore; files captured earlier keep their first state. */
		private void include(Workspace workspace, Iterable<Path> paths) throws IOException {
			Path root = workspace.getWorkspaceFolder().toPath().toAbsolutePath().normalize();
			for (Path path : paths) capture(files, root, path);
		}

		/** Records a file this transaction created, so restoring removes it. */
		private void includeCreated(Path path) {
			files.putIfAbsent(path.toAbsolutePath().normalize(), null);
		}

		private void restore() throws IOException {
			for (var entry : files.entrySet()) {
				if (entry.getValue() == null) {
					Files.deleteIfExists(entry.getKey());
				} else {
					Files.createDirectories(entry.getKey().getParent());
					Files.write(entry.getKey(), entry.getValue());
				}
			}
		}
	}
}
