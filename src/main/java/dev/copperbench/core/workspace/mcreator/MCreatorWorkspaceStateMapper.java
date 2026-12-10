package dev.copperbench.core.workspace.mcreator;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.copperbench.core.workspace.ProductMetadataManager;
import dev.copperbench.core.workspace.WorkspaceState;
import dev.copperbench.core.workspace.WorkspaceState.Element;
import net.mcreator.workspace.Workspace;
import net.mcreator.workspace.WorkspaceFileManager;
import net.mcreator.workspace.elements.ModElement;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Projects an opened upstream workspace into the application service's transaction state. */
public final class MCreatorWorkspaceStateMapper {


	public WorkspaceState map(Workspace workspace, ProductMetadataManager.Metadata metadata) throws IOException {
		JsonObject document = JsonParser.parseString(Files.readString(
				workspace.getFileManager().getWorkspaceFile().toPath())).getAsJsonObject();
		MCreatorWorkspaceRegistryMapper.projectIntoDocument(workspace, metadata.workspaceId(), document);
		List<Element> elements = new ArrayList<>();
		for (ModElement element : workspace.getModElements())
			elements.add(projectElement(workspace, metadata.workspaceId(), element));
		return new WorkspaceState(metadata.workspaceId(), workspace.getWorkspaceSettings().getModName(), kind(workspace),
				metadata.revision(), workspace.isDirty(), generator(workspace), document, elements);
	}

	private Element projectElement(Workspace workspace, UUID workspaceId, ModElement element) throws IOException {
		UUID id = projectedElementId(workspaceId, element);
		Path definitionFile = workspace.getFolderManager().getModElementsDir().toPath()
				.resolve(element.getName() + ".mod.json");
		JsonObject values = storedValues(element);
		if (values == null && Files.isRegularFile(definitionFile)) {
			JsonObject raw = JsonParser.parseString(Files.readString(definitionFile)).getAsJsonObject();
			values = raw.has("definition") && raw.get("definition").isJsonObject()
					? raw.getAsJsonObject("definition").deepCopy() : raw;
			if (element.getTypeString().equals("loottable"))
				values = dev.copperbench.core.application.LootTableFieldContract.projectDefinition(values);
		}
		if (values == null)
			values = new JsonObject();
		if ("procedure".equals(element.getTypeString()) && Files.isRegularFile(definitionFile)) {
			JsonObject merged = dev.copperbench.core.application.BlockFieldContract.merged(values);
			if (!merged.has("procedurexml") && !merged.has("procedureIr")) {
				// Older product metadata omitted the default body that was actually stored on disk.
				JsonObject raw = JsonParser.parseString(Files.readString(definitionFile)).getAsJsonObject();
				JsonObject definition = raw.has("definition") ? raw.getAsJsonObject("definition") : raw;
				if (definition.has("procedurexml")) values.add("procedurexml", definition.get("procedurexml").deepCopy());
			}
		}
        if ("achievement".equals(element.getTypeString())) {
            // Legacy definitions use upstream names; metadata may omit persisted defaults.
            values = dev.copperbench.core.application.SpecializedFieldContract.projectAdvancementDefinition(values);
            if (Files.isRegularFile(definitionFile)) {
                JsonObject raw = JsonParser.parseString(Files.readString(definitionFile)).getAsJsonObject();
                JsonObject definition = raw.has("definition") ? raw.getAsJsonObject("definition") : raw;
                JsonObject persisted = dev.copperbench.core.application.SpecializedFieldContract.projectAdvancementDefinition(definition);
                JsonObject merged = dev.copperbench.core.application.BlockFieldContract.merged(values);
                for (var entry : persisted.entrySet())
                    if (!merged.has(entry.getKey())) values.add(entry.getKey(), entry.getValue());
            }
        }
		if ("code".equals(element.getTypeString()))
			values = refreshCodeValuesFromDisk(workspace, element, values);
		Instant updatedAt = Files.isRegularFile(definitionFile)
				? Files.getLastModifiedTime(definitionFile).toInstant() : Instant.EPOCH;
		String displayName = values.has("displayName") && values.get("displayName").isJsonPrimitive()
				? values.get("displayName").getAsString() : displayName(element.getName());
		// Product names are internal names. Keep the historical projection for imported upstream
		// names outside the public contract (for example CamelCase), without changing stored data.
		String name = element.getName().matches("^[a-z][a-z0-9_]{0,63}$") ? element.getName() : element.getRegistryName();
		String validity = "valid";
		if (element.getTypeString().equals("procedure") && !element.isCodeLocked()) {
			try {
				var codec = new dev.copperbench.procedure.ProcedureIrCodec();
				var ir = codec.read(dev.copperbench.core.application.BlockFieldContract.merged(values), id);
				if (codec.validate(ir).stream().anyMatch(dev.copperbench.procedure.ProcedureIr.ValidationIssue::error)
						|| !MCreatorProcedureContextValidation.validate(workspace, ir).isEmpty()) validity = "invalid";
			} catch (RuntimeException invalidGraph) { validity = "invalid"; }
		}
		return new Element(id, element.getTypeString(), name, displayName, validity,
				element.isCodeLocked() ? "manual" : "generated",
				updatedAt, values);
	}

	private JsonObject refreshCodeValuesFromDisk(Workspace workspace, ModElement element, JsonObject stored)
			throws IOException {
		JsonObject values = stored.deepCopy();
		Path workspaceRoot = workspace.getWorkspaceFolder().toPath().toAbsolutePath().normalize();
		List<Path> bundlePaths = new ArrayList<>();
		Object bundleMetadata = element.getMetadata(MCreatorWorkspaceMutationGateway.CODE_FILES_METADATA);
		if (bundleMetadata instanceof List<?> paths) {
			for (Object value : paths) {
				Path path = workspaceRoot.resolve(value.toString()).toAbsolutePath().normalize();
				if (path.startsWith(workspaceRoot)) bundlePaths.add(path);
			}
		}
		Path primary = element.getAssociatedFiles().stream()
				.map(java.io.File::toPath)
				.map(path -> path.toAbsolutePath().normalize())
				.filter(path -> path.getFileName().toString().endsWith(".java"))
				.filter(path -> bundlePaths.stream().noneMatch(path::equals))
				.findFirst().orElse(null);
		if (primary == null || !Files.isRegularFile(primary)) return values;

		values.addProperty("code", Files.readString(primary, StandardCharsets.UTF_8));
		JsonObject fingerprints = new JsonObject();
		fingerprints.addProperty("$primary", fingerprint(primary));
		if (values.has("codeFiles") && values.get("codeFiles").isJsonArray()) {
			JsonArray refreshed = new JsonArray();
			Path base = primary.getParent();
			for (JsonElement raw : values.getAsJsonArray("codeFiles")) {
				if (!raw.isJsonObject()) {
					refreshed.add(raw.deepCopy());
					continue;
				}
				JsonObject file = raw.getAsJsonObject().deepCopy();
				if (file.has("path") && file.get("path").isJsonPrimitive()) {
					String relative = file.get("path").getAsString().replace('\\', '/');
					Path target = base.resolve(relative).toAbsolutePath().normalize();
					if (target.startsWith(base) && Files.isRegularFile(target)) {
						file.addProperty("code", Files.readString(target, StandardCharsets.UTF_8));
						fingerprints.addProperty(relative, fingerprint(target));
					}
				}
				refreshed.add(file);
			}
			values.add("codeFiles", refreshed);
		}
		values.add("sourceFingerprints", fingerprints);
		dev.copperbench.core.application.CodeFieldContract.refreshStoredAliases(values);
		return values;
	}

	private static String fingerprint(Path path) throws IOException {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)));
		} catch (NoSuchAlgorithmException exception) {
			throw new AssertionError("JVM must provide SHA-256", exception);
		}
	}

	private JsonObject generator(Workspace workspace) {
		String id = workspace.getWorkspaceSettings().getCurrentGenerator();
		if (isResourcePack(id))
			return resourcePackGenerator(id, workspace);
		if (isDataPack(id))
			return dataPackGenerator(id, workspace);
		int separator = id.indexOf('-');
		String loader = separator > 0 ? id.substring(0, separator) : id;
		String minecraftVersion = separator > 0 ? id.substring(separator + 1) : "unknown";
		JsonObject generator = new JsonObject();
		generator.addProperty("id", id);
		generator.addProperty("loader", loader);
		generator.addProperty("minecraftVersion", minecraftVersion);
		generator.addProperty("displayName", loader.substring(0, 1).toUpperCase(Locale.ROOT) + loader.substring(1)
				+ " " + minecraftVersion);
		generator.addProperty("state", workspace.getGeneratorConfiguration() == null ? "missing" : "ready");
		return generator;
	}

	private String kind(Workspace workspace) {
		String id = workspace.getWorkspaceSettings().getCurrentGenerator();
		if (isResourcePack(id))
			return "resource_pack";
		return isDataPack(id) ? "data_pack" : "mod";
	}

	private static boolean isResourcePack(String generatorId) {
		return dev.copperbench.generator.resourcepack.ResourcePackWorkspaceTaskGateway.GENERATOR_IDS.contains(generatorId);
	}

	private static boolean isDataPack(String generatorId) {
		return dev.copperbench.generator.datapack.DataPackWorkspaceTaskGateway.GENERATOR_IDS.contains(generatorId);
	}

	/** A data pack has no mod loader; the id prefix must not leak into the contract's closed loader enum. */
	private JsonObject dataPackGenerator(String id, Workspace workspace) {
		String minecraftVersion = id.substring(id.indexOf('-') + 1);
		JsonObject generator = new JsonObject();
		generator.addProperty("id", id);
		generator.addProperty("loader", "data_pack");
		generator.addProperty("minecraftVersion", minecraftVersion);
		generator.addProperty("displayName", "Data Pack " + minecraftVersion);
		generator.addProperty("state", workspace.getGeneratorConfiguration() == null ? "missing" : "ready");
		return generator;
	}

	private JsonObject resourcePackGenerator(String id, Workspace workspace) {
		JsonObject generator = new JsonObject();
		generator.addProperty("id", id);
		String minecraftVersion = id.substring(id.indexOf('-') + 1);
		generator.addProperty("loader", "resource_pack");
		generator.addProperty("minecraftVersion", minecraftVersion);
		generator.addProperty("displayName", "Resource Pack " + minecraftVersion);
		generator.addProperty("state", workspace.getGeneratorConfiguration() == null ? "missing" : "ready");
		return generator;
	}

	/**
	 * Resolves native reference names for the current elements without changing their public projection.
	 * The serialized identities describe imported elements; new elements use their current internal name.
	 * Removed identities in an older upstream snapshot never reintroduce a deleted reference target.
	 *
	 * @param state current workspace state, including its upstream snapshot
	 * @return internal names of elements still present in this state
	 */
	public static Set<String> internalElementNames(WorkspaceState state) {
		Map<UUID, String> names = new LinkedHashMap<>();
		state.elements().forEach(element -> names.put(element.id(), element.name()));
		JsonArray serialized = state.upstreamDocument().getAsJsonArray("mod_elements");
		if (serialized != null) for (JsonElement entry : serialized) {
			JsonObject element = entry.getAsJsonObject();
			String name = element.get("name").getAsString();
			JsonObject metadata = element.getAsJsonObject("metadata");
			JsonElement stored = metadata == null ? null : metadata.get(MCreatorWorkspaceMutationGateway.ELEMENT_ID_METADATA);
			UUID id = storedElementId(stored != null && stored.isJsonPrimitive() ? stored.getAsString() : null);
			if (id == null) id = elementId(state.id(), element.get("type").getAsString(), name);
			if (names.containsKey(id)) names.put(id, name);
		}
		return Set.copyOf(names.values());
	}

	private static UUID storedElementId(Object value) {
		if (value == null)
			return null;
		try {
			return UUID.fromString(String.valueOf(value));
		} catch (IllegalArgumentException ignored) {
			return null;
		}
	}

	private JsonObject storedValues(ModElement element) {
		Object value = element.getMetadata(MCreatorWorkspaceMutationGateway.ELEMENT_VALUES_METADATA);
		if (value == null)
			return null;
		var tree = WorkspaceFileManager.gson.toJsonTree(value);
		return tree.isJsonObject() ? tree.getAsJsonObject() : null;
	}

	/** Uses the same durable identity as the Core projection, with the established legacy fallback. */
	static UUID projectedElementId(UUID workspaceId, ModElement element) {
		UUID stored = storedElementId(element.getMetadata(MCreatorWorkspaceMutationGateway.ELEMENT_ID_METADATA));
		return stored != null ? stored : elementId(workspaceId, element);
	}

	public static UUID elementId(UUID workspaceId, ModElement element) {
		return elementId(workspaceId, element.getTypeString(), element.getName());
	}

	private static UUID elementId(UUID workspaceId, String type, String name) {
		String identity = workspaceId + "\n" + type + "\n" + name;
		return UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8));
	}

	private String displayName(String name) {
		String[] words = name.replace('-', '_').split("_");
		StringBuilder result = new StringBuilder();
		for (String word : words) {
			if (word.isEmpty())
				continue;
			if (!result.isEmpty())
				result.append(' ');
			result.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
		}
		return result.toString();
	}
}
