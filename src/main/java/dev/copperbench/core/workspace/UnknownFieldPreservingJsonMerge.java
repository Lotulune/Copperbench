package dev.copperbench.core.workspace;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.TypeAdapter;
import com.google.gson.TypeAdapterFactory;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Merges a newly serialized model into its previous JSON document without discarding unknown object fields.
 *
 * <p>An object field the model does not declare is kept, because a newer version or a plugin may have written it.
 * The keys of a map-typed value are data rather than fields: a key missing from the model was removed, and keeping
 * it would bring the entry back on the next load. A known shape serialized with {@link #MAP_SHAPE} marks those maps.
 */
public final class UnknownFieldPreservingJsonMerge {

	private static final List<String> ARRAY_IDENTITY_FIELDS = List.of("id", "name", "rid");

	/** Member added to each map-typed object of a known shape; never part of a written document. */
	static final String MAP_MARKER = "\u0000dev.copperbench.map";

	/**
	 * Register on the Gson that serializes the known shape (never on the one that writes the document) so the merge
	 * replaces the keys of map-typed values instead of keeping removed ones.
	 */
	public static final TypeAdapterFactory MAP_SHAPE = new TypeAdapterFactory() {
		@Override public <T> TypeAdapter<T> create(Gson gson, TypeToken<T> type) {
			if (!Map.class.isAssignableFrom(type.getRawType()))
				return null;
			TypeAdapter<T> delegate = gson.getDelegateAdapter(this, type);
			TypeAdapter<JsonElement> trees = gson.getAdapter(JsonElement.class);
			return new TypeAdapter<>() {
				@Override public void write(JsonWriter out, T value) throws IOException {
					JsonElement tree = delegate.toJsonTree(value);
					if (tree.isJsonObject())
						tree.getAsJsonObject().addProperty(MAP_MARKER, true);
					trees.write(out, tree);
				}

				@Override public T read(JsonReader in) throws IOException {
					return delegate.read(in);
				}
			};
		}
	};

	private UnknownFieldPreservingJsonMerge() {
	}

	public static String mergeExistingFile(Path file, String serializedModel, Gson gson) throws IOException {
		return mergeExistingFile(file, serializedModel, serializedModel, gson);
	}

	public static String mergeExistingFile(Path file, String serializedModel, String serializedKnownShape, Gson gson)
			throws IOException {
		JsonElement generated = JsonParser.parseString(serializedModel);
		if (!Files.isRegularFile(file))
			return gson.toJson(generated);

		JsonElement existing = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
		// In a workspace this is a complete map of tag IDs to string lists, not extensible object fields.
		// Merging its old keys would resurrect deleted or renamed tags on the next open. Replace the map in place:
		// removing it would append it after the product namespace, and the changed bytes of an otherwise unchanged
		// workspace file would invalidate the GameTest input fingerprint.
		if (file.getFileName().toString().endsWith(".mcreator") && existing.isJsonObject()
				&& generated.isJsonObject() && generated.getAsJsonObject().has("tag_elements")
				&& existing.getAsJsonObject().has("tag_elements"))
			existing.getAsJsonObject().add("tag_elements", new JsonObject());
		JsonElement knownShape = JsonParser.parseString(serializedKnownShape);
		JsonElement merged = merge(existing, generated, knownShape);
		removeKnownNulls(merged, generated, knownShape);
		return gson.toJson(merged);
	}

	public static JsonElement merge(JsonElement existing, JsonElement generated) {
		return merge(existing, generated, null);
	}

	private static JsonElement merge(JsonElement existing, JsonElement generated, JsonElement shape) {
		if (existing != null && existing.isJsonObject() && generated.isJsonObject())
			return mergeObjects(existing.getAsJsonObject(), generated.getAsJsonObject(),
					shape != null && shape.isJsonObject() ? shape.getAsJsonObject() : null);
		if (existing != null && existing.isJsonArray() && generated.isJsonArray())
			return mergeArrays(existing.getAsJsonArray(), generated.getAsJsonArray(),
					shape != null && shape.isJsonArray() ? shape.getAsJsonArray() : null);
		return generated.deepCopy();
	}

	private static JsonObject mergeObjects(JsonObject existing, JsonObject generated, JsonObject shape) {
		JsonObject merged = existing.deepCopy();
		// A map's keys are complete in the model: drop removed entries in place, keeping the order of the rest.
		if (shape != null && shape.has(MAP_MARKER))
			for (String key : existing.keySet())
				if (!generated.has(key) && !shape.has(key)) merged.remove(key);
		for (var entry : generated.entrySet()) {
			JsonElement previous = existing.get(entry.getKey());
			merged.add(entry.getKey(), previous == null ? entry.getValue().deepCopy()
					: merge(previous, entry.getValue(), shape == null ? null : shape.get(entry.getKey())));
		}
		return merged;
	}

	private static JsonArray mergeArrays(JsonArray existing, JsonArray generated, JsonArray shape) {
		String identityField = commonIdentityField(existing, generated);
		JsonArray merged = new JsonArray();
		for (int index = 0; index < generated.size(); index++) {
			JsonElement generatedValue = generated.get(index);
			JsonElement previous = identityField == null ? samePosition(existing, generated, index)
					: findByIdentity(existing, identityField,
							generatedValue.getAsJsonObject().get(identityField).getAsString());
			JsonElement elementShape = shape != null && shape.size() == generated.size() ? shape.get(index) : null;
			merged.add(previous == null ? generatedValue.deepCopy() : merge(previous, generatedValue, elementShape));
		}
		return merged;
	}

	private static JsonElement samePosition(JsonArray existing, JsonArray generated, int index) {
		if (existing.size() != generated.size() || index >= existing.size())
			return null;
		JsonElement previous = existing.get(index);
		JsonElement current = generated.get(index);
		if (current.isJsonObject())
			return null;
		return previous.isJsonObject() == current.isJsonObject() && previous.isJsonArray() == current.isJsonArray()
				? previous : null;
	}

	private static String commonIdentityField(JsonArray existing, JsonArray generated) {
		for (String field : ARRAY_IDENTITY_FIELDS) {
			if (hasUniqueObjectIdentity(existing, field) && hasUniqueObjectIdentity(generated, field))
				return field;
		}
		return null;
	}

	private static boolean hasUniqueObjectIdentity(JsonArray values, String field) {
		java.util.HashSet<String> identities = new java.util.HashSet<>();
		for (JsonElement value : values) {
			if (!value.isJsonObject() || !value.getAsJsonObject().has(field)
					|| !value.getAsJsonObject().get(field).isJsonPrimitive()
					|| !identities.add(value.getAsJsonObject().get(field).getAsString()))
				return false;
		}
		return !values.isEmpty();
	}

	private static JsonElement findByIdentity(JsonArray values, String field, String identity) {
		for (JsonElement value : values) {
			if (value.isJsonObject() && value.getAsJsonObject().has(field)
					&& identity.equals(value.getAsJsonObject().get(field).getAsString()))
				return value;
		}
		return null;
	}

	private static void removeKnownNulls(JsonElement merged, JsonElement generated, JsonElement knownShape) {
		if (merged.isJsonObject() && generated.isJsonObject() && knownShape.isJsonObject()) {
			JsonObject mergedObject = merged.getAsJsonObject();
			JsonObject generatedObject = generated.getAsJsonObject();
			for (var entry : knownShape.getAsJsonObject().entrySet()) {
				if (!generatedObject.has(entry.getKey()) && entry.getValue().isJsonNull()) {
					mergedObject.remove(entry.getKey());
				} else if (generatedObject.has(entry.getKey()) && mergedObject.has(entry.getKey())) {
					removeKnownNulls(mergedObject.get(entry.getKey()), generatedObject.get(entry.getKey()),
							entry.getValue());
				}
			}
		} else if (merged.isJsonArray() && generated.isJsonArray() && knownShape.isJsonArray()) {
			int size = Math.min(merged.getAsJsonArray().size(),
					Math.min(generated.getAsJsonArray().size(), knownShape.getAsJsonArray().size()));
			for (int index = 0; index < size; index++)
				removeKnownNulls(merged.getAsJsonArray().get(index), generated.getAsJsonArray().get(index),
						knownShape.getAsJsonArray().get(index));
		}
	}
}
