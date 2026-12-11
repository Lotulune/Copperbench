package dev.copperbench.core.workspace.mcreator;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.annotations.JsonAdapter;
import dev.copperbench.core.application.ElementFieldCodec;
import dev.copperbench.core.application.ElementFieldException;
import net.mcreator.element.GeneratableElement;
import net.mcreator.element.ModElementTypeLoader;
import net.mcreator.element.parts.MItemBlock;
import net.mcreator.generator.mapping.MappableElement;
import net.mcreator.workspace.Workspace;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Checks the vanilla references in element values against the workspace generator's mapping tables.
 *
 * <p>Writes rewrite alias spellings to the mapped name and reject names the generator would replace with its
 * fallback value. Generation gates report the same problems for stored definitions.
 */
final class ElementReferenceCanonicalizer {
	private static final Map<Class<?>, Optional<String>> SOURCES = new ConcurrentHashMap<>();
	/** Specialized adapters store these upstream references under product field names. */
	private static final Map<String, Map<String, Class<?>>> PRODUCT_FIELDS = Map.of(
			"achievement", Map.of("icon", MItemBlock.class));

	private ElementReferenceCanonicalizer() {
	}

	record Rewrite(String path, String from, String to) {
	}

	record Problem(String path, String message) {
	}

	private record Reference(String path, String source, String value, Consumer<String> replace) {
	}

	/**
	 * Rewrites alias spellings in {@code values} to the generator's mapped names.
	 *
	 * @param previous the stored values before this edit, or {@code null} for a new element; a reference that is
	 *                 unchanged from them is left as it is, so imported values do not block unrelated edits
	 * @return the applied rewrites
	 * @throws ElementFieldException if a changed reference would be generated as the fallback value
	 */
	static List<Rewrite> canonicalize(Workspace workspace, String type, JsonObject values, JsonObject previous) {
		Class<?> storage = storageClass(type);
		if (storage == null || values == null) return List.of();
		Map<String, String> unchanged = new HashMap<>();
		if (previous != null)
			for (Reference reference : references(storage, type, previous.deepCopy()))
				unchanged.put(fieldPath(reference.path()), reference.value());
		String generator = generator(workspace);
		List<Rewrite> rewrites = new ArrayList<>();
		for (Reference reference : references(storage, type, values)) {
			var resolution = GeneratorReferenceMappings.resolve(mapping(workspace, reference.source()),
					reference.source(), reference.value());
			switch (resolution) {
				case GeneratorReferenceMappings.Mapped ignored -> { }
				case GeneratorReferenceMappings.Alias alias -> {
					reference.replace().accept(alias.canonical());
					rewrites.add(new Rewrite(reference.path(), alias.value(), alias.canonical()));
				}
				default -> {
					if (reference.value().equals(unchanged.get(fieldPath(reference.path())))) continue;
					throw new ElementFieldException("FIELD_REFERENCE_INVALID", reference.path(), null,
							GeneratorReferenceMappings.problem(resolution, reference.source(), generator));
				}
			}
		}
		return List.copyOf(rewrites);
	}

	/**
	 * References in a stored definition that the generator would replace with its fallback value, and procedure
	 * references it would leave out.
	 */
	static List<Problem> problems(Workspace workspace, GeneratableElement definition) {
		if (definition == null) return List.of();
		JsonElement json = ElementFieldCodec.gson().toJsonTree(definition);
		if (!json.isJsonObject()) return List.of();
		String generator = generator(workspace);
		List<Problem> problems = new ArrayList<>();
		for (Reference reference : references(definition.getClass(), null, json.getAsJsonObject())) {
			var resolution = GeneratorReferenceMappings.resolve(mapping(workspace, reference.source()),
					reference.source(), reference.value());
			if (!(resolution instanceof GeneratorReferenceMappings.Mapped))
				problems.add(new Problem(reference.path(),
						GeneratorReferenceMappings.problem(resolution, reference.source(), generator)));
		}
		problems.addAll(ProcedureReferences.problems(workspace, definition));
		return List.copyOf(problems);
	}

	/** A vanilla item or block name for a procedure, which has no structured field to rewrite. */
	static String itemProblem(Workspace workspace, String value) {
		String source = "blocksitems";
		var resolution = GeneratorReferenceMappings.resolve(mapping(workspace, source), source, value);
		return resolution instanceof GeneratorReferenceMappings.Mapped ? null
				: GeneratorReferenceMappings.problem(resolution, source, generator(workspace));
	}

	private static List<Reference> references(Class<?> storage, String type, JsonObject values) {
		List<Reference> references = new ArrayList<>();
		fields(storage, values, "", references, 0);
		if (values.get("fields") instanceof JsonObject fields && !hasField(storage, "fields"))
			fields(storage, fields, "/fields", references, 0);
		Map<String, Class<?>> productFields = type == null ? Map.of() : PRODUCT_FIELDS.getOrDefault(type, Map.of());
		for (var field : productFields.entrySet())
			for (var container : List.of(values, values.get("fields") instanceof JsonObject f ? f : new JsonObject())) {
				String prefix = container == values ? "" : "/fields";
				collect(field.getValue(), container.get(field.getKey()), prefix + "/" + escape(field.getKey()),
						value -> container.add(field.getKey(), value), references, 0);
			}
		return references;
	}

	private static void fields(Class<?> kind, JsonObject object, String path, List<Reference> out, int depth) {
		for (Field field : kind.getFields()) {
			int modifiers = field.getModifiers();
			String name = field.getName();
			if (Modifier.isStatic(modifiers) || Modifier.isTransient(modifiers) || !object.has(name)) continue;
			collect(field.getGenericType(), object.get(name), path + "/" + escape(name),
					value -> object.add(name, value), out, depth + 1);
		}
	}

	private static void collect(Type type, JsonElement json, String path, Consumer<JsonElement> set,
			List<Reference> out, int depth) {
		if (json == null || json.isJsonNull() || depth > 32) return;
		Class<?> kind = type instanceof Class<?> plain ? plain
				: type instanceof ParameterizedType parameterized && parameterized.getRawType() instanceof Class<?> raw
				? raw : null;
		if (kind == null) return;
		if (MappableElement.class.isAssignableFrom(kind)) {
			String source = source(kind);
			if (source == null) return;
			if (json.isJsonPrimitive() && json.getAsJsonPrimitive().isString())
				out.add(new Reference(path, source, json.getAsString(), value -> set.accept(new JsonPrimitive(value))));
			else if (json.isJsonObject() && json.getAsJsonObject().get("value") instanceof JsonPrimitive value
					&& value.isString())
				out.add(new Reference(path, source, value.getAsString(),
						next -> json.getAsJsonObject().addProperty("value", next)));
			return;
		}
		if (kind.isArray() || Collection.class.isAssignableFrom(kind)) {
			if (!(json instanceof JsonArray array)) return;
			Type item = kind.isArray() ? kind.getComponentType()
					: type instanceof ParameterizedType parameterized ? parameterized.getActualTypeArguments()[0]
					: Object.class;
			for (int index = 0; index < array.size(); index++) {
				int position = index;
				collect(item, array.get(index), path + "/" + index, value -> array.set(position, value), out,
						depth + 1);
			}
			return;
		}
		if (Map.class.isAssignableFrom(kind)) {
			if (!(json instanceof JsonObject object) || !(type instanceof ParameterizedType parameterized)) return;
			Type item = parameterized.getActualTypeArguments()[1];
			for (String key : List.copyOf(object.keySet()))
				collect(item, object.get(key), path + "/" + escape(key), value -> object.add(key, value), out,
						depth + 1);
			return;
		}
		if (!(json instanceof JsonObject object) || kind.isPrimitive() || kind.isEnum() || kind.isInterface()
				|| kind.getName().startsWith("java.") || kind.isAnnotationPresent(JsonAdapter.class)) return;
		fields(kind, object, path, out, depth);
	}

	private static String source(Class<?> kind) {
		return SOURCES.computeIfAbsent(kind, ignored -> {
			if (Modifier.isAbstract(kind.getModifiers())) return Optional.empty();
			try {
				Object sample = ElementFieldCodec.gson().fromJson(new JsonPrimitive("minecraft:air"), kind);
				return sample instanceof MappableElement element ? Optional.ofNullable(element.getMappingSource())
						: Optional.empty();
			} catch (RuntimeException exception) {
				return Optional.empty();
			}
		}).orElse(null);
	}

	private static Class<?> storageClass(String type) {
		if (type == null || type.equals("code") || type.equals("procedure")) return null;
		try {
			return ModElementTypeLoader.getModElementType(type).getModElementStorageClass();
		} catch (RuntimeException exception) {
			return null;
		}
	}

	private static boolean hasField(Class<?> kind, String name) {
		try {
			kind.getField(name);
			return true;
		} catch (NoSuchFieldException exception) {
			return false;
		}
	}

	private static Map<?, ?> mapping(Workspace workspace, String source) {
		return workspace.getGenerator().getMappings().getMapping(source);
	}

	private static String generator(Workspace workspace) {
		return workspace.getWorkspaceSettings().getCurrentGenerator();
	}

	private static String fieldPath(String path) {
		return path.startsWith("/fields/") ? path.substring("/fields".length()) : path;
	}

	private static String escape(String text) {
		return text.replace("~", "~0").replace("/", "~1");
	}
}
