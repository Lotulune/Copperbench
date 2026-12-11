package dev.copperbench.core.workspace.mcreator;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.annotations.JsonAdapter;
import dev.copperbench.core.application.BlockFieldContract;
import dev.copperbench.core.application.ElementFieldCodec;
import dev.copperbench.core.application.ElementFieldException;
import dev.copperbench.core.workspace.WorkspaceState;
import net.mcreator.blockly.BlocklyBlockUtil;
import net.mcreator.element.GeneratableElement;
import net.mcreator.element.ModElementTypeLoader;
import net.mcreator.element.parts.gui.GUIComponent;
import net.mcreator.element.parts.procedure.LogicProcedure;
import net.mcreator.element.parts.procedure.NumberProcedure;
import net.mcreator.element.parts.procedure.Procedure;
import net.mcreator.element.parts.procedure.RetvalProcedure;
import net.mcreator.element.parts.procedure.StringListProcedure;
import net.mcreator.element.parts.procedure.StringProcedure;
import net.mcreator.generator.mapping.NameMapper;
import net.mcreator.util.XMLUtil;
import net.mcreator.workspace.Workspace;
import net.mcreator.workspace.elements.ModElement;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.xml.sax.InputSource;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Checks that the procedure references in element values name Procedure elements of this workspace, and that a
 * return-value field names a procedure returning the type it reads.
 *
 * <p>The upstream templates treat a reference to a missing procedure as no procedure at all, so without this check
 * a misspelled or deleted name removes the trigger from the generated source without any message.
 */
final class ProcedureReferences {
	private static final Map<Class<?>, String> RETURN_TYPES = Map.of(LogicProcedure.class, "logic",
			NumberProcedure.class, "number", StringProcedure.class, "string", StringListProcedure.class, "string");
	private static final int MAX_DEPTH = 64;

	private ProcedureReferences() {
	}

	/** A procedure name at {@code path}; {@code returnType} is null for fields that only run the procedure. */
	private record Reference(String path, String name, String returnType) {
	}

	/** What a name stands for: its element type and, for procedures, the type the procedure returns (or null). */
	private record Target(String elementType, Supplier<String> returnType) {
	}

	/**
	 * Checks the values a write supplies against the procedures already in the workspace.
	 *
	 * @throws ElementFieldException for the first invalid reference; its path is relative to {@code values}
	 */
	static void require(Workspace workspace, String type, JsonObject values) {
		require(type, values, null, name -> target(workspace, name));
	}

	/**
	 * Checks elements of {@code after} against the procedures that state holds, so that a plan can create a procedure
	 * and the elements using it in any order.
	 *
	 * @param existing finds the stored element behind a state element, or null when the plan creates it
	 * @throws ElementFieldException for the first invalid reference
	 */
	static void require(WorkspaceState after, Collection<WorkspaceState.Element> elements,
			Function<UUID, ModElement> existing) {
		Map<String, Target> targets = new HashMap<>();
		if (!elements.isEmpty()) for (WorkspaceState.Element candidate : after.elements()) {
			ModElement stored = existing.apply(candidate.id());
			targets.put(stored == null ? candidate.name() : stored.getName(), new Target(candidate.type(),
					() -> returnType(BlockFieldContract.merged(candidate.values()).get("procedurexml"), stored)));
		}
		for (WorkspaceState.Element element : elements)
			// Detached sources are not generated from the stored fields.
			if (!element.ownership().equals("manual"))
				require(element.type(), element.values(), element.id(), targets::get);
	}

	/** Invalid references in a stored definition, which generation would otherwise leave out of the source. */
	static List<ElementReferenceCanonicalizer.Problem> problems(Workspace workspace, GeneratableElement definition) {
		if (definition == null) return List.of();
		JsonElement json = ElementFieldCodec.gson().toJsonTree(definition);
		if (!json.isJsonObject()) return List.of();
		List<ElementReferenceCanonicalizer.Problem> problems = new ArrayList<>();
		for (Reference reference : references(definition.getClass(), json.getAsJsonObject())) {
			String problem = problem(reference, target(workspace, reference.name()));
			if (problem != null) problems.add(new ElementReferenceCanonicalizer.Problem(reference.path(), problem));
		}
		return List.copyOf(problems);
	}

	/** Names of the procedures {@code values} refers to. */
	static List<String> names(String type, JsonObject values) {
		Class<?> storage = storageClass(type);
		return storage == null ? List.of() : references(storage, values).stream().map(Reference::name).distinct().toList();
	}

	private static void require(String type, JsonObject values, UUID elementId, Function<String, Target> targets) {
		Class<?> storage = storageClass(type);
		if (storage == null || values == null) return;
		for (Reference reference : references(storage, values)) {
			// An imported block may hold references in fields the block contract keeps read-only. Generation reports
			// them; rejecting every other edit of that block here would leave no way to make one.
			if (type.equals("block") && !BlockFieldContract.DEFINITION_FIELDS.contains(topField(reference.path()))) continue;
			String problem = problem(reference, targets.apply(reference.name()));
			if (problem != null)
				throw new ElementFieldException("FIELD_REFERENCE_INVALID", reference.path(), elementId, problem);
		}
	}

	private static String problem(Reference reference, Target target) {
		if (target == null)
			return "There is no procedure named '" + reference.name()
					+ "' in this workspace. Create it first, use an existing procedure, or clear this field.";
		if (!target.elementType().equals("procedure"))
			return "'" + reference.name() + "' is a " + target.elementType() + " element, not a procedure.";
		if (reference.returnType() == null) return null;
		String actual = target.returnType().get();
		if (reference.returnType().equalsIgnoreCase(actual)) return null;
		return "Procedure '" + reference.name() + "' returns " + (actual == null ? "no value" : "a " + actual + " value")
				+ ", but this field needs one that returns a " + reference.returnType()
				+ " value. Select such a procedure, or supply a fixed value instead.";
	}

	private static Target target(Workspace workspace, String name) {
		ModElement element = workspace.getModElementByName(name);
		return element == null ? null : new Target(element.getTypeString(), () -> returnType(
				element.getGeneratableElement() instanceof net.mcreator.element.types.Procedure procedure
						&& procedure.procedurexml != null ? new JsonPrimitive(procedure.procedurexml) : null, element));
	}

	/**
	 * The type a procedure returns. Upstream records it as element metadata only when it generates the procedure, so
	 * the blocks decide; the metadata is the fallback for a body that cannot be read.
	 */
	private static String returnType(JsonElement xml, ModElement stored) {
		if (isString(xml)) {
			try {
				DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
				factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
				factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
				factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
				factory.setExpandEntityReferences(false);
				Document document = factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml.getAsString())));
				Element start = BlocklyBlockUtil.getStartBlock(document, "event_trigger");
				// Only top-level blocks can return; upstream rejects return blocks inside statements and skips disabled ones.
				if (start != null) for (Element block : BlocklyBlockUtil.getBlockProcedureStartingWithNext(start)) {
					if (block.getAttribute("type").startsWith("return_") && block.getAttribute("disabled-reasons").isEmpty()
							&& !block.getAttribute("disabled").equals("true")
							&& XMLUtil.getFirstChildrenWithName(block, "value") != null)
						return block.getAttribute("type").substring("return_".length());
				}
				if (start != null) return null;
			} catch (Exception unreadable) {
				// The procedure validator reports an unreadable body.
			}
		}
		return stored != null && stored.getMetadata("return_type") instanceof String recorded
				? recorded.toLowerCase(Locale.ROOT) : null;
	}

	private static List<Reference> references(Class<?> storage, JsonObject values) {
		List<Reference> references = new ArrayList<>();
		// A value supplied as an alias is also stored at the top level; report the spelling the caller used.
		if (values.get("fields") instanceof JsonObject aliases) fields(storage, aliases, "/fields", references, 0);
		fields(storage, values, "", references, 0);
		return references;
	}

	private static void fields(Class<?> kind, JsonObject object, String path, List<Reference> out, int depth) {
		for (Field field : kind.getFields()) {
			if (Modifier.isStatic(field.getModifiers()) || Modifier.isTransient(field.getModifiers())) continue;
			collect(field.getGenericType(), object.get(field.getName()), path + "/" + escape(field.getName()), out, depth + 1);
		}
	}

	private static void collect(Type type, JsonElement json, String path, List<Reference> out, int depth) {
		if (json == null || json.isJsonNull() || depth > MAX_DEPTH) return;
		Class<?> kind = type instanceof Class<?> plain ? plain
				: type instanceof ParameterizedType parameterized && parameterized.getRawType() instanceof Class<?> raw
				? raw : null;
		if (kind == null) return;
		if (Procedure.class.isAssignableFrom(kind)) {
			procedure(kind, json, path, out);
		} else if (GUIComponent.class.isAssignableFrom(kind)) {
			if (!(json instanceof JsonObject component) || !(component.get("data") instanceof JsonObject data)
					|| !isString(component.get("type"))) return;
			Class<?> actual = GUIComponent.getTypeMappings().get(component.get("type").getAsString());
			if (actual != null) fields(actual, data, path + "/data", out, depth);
		} else if (kind.isArray() || Collection.class.isAssignableFrom(kind)) {
			if (!(json instanceof JsonArray array)) return;
			Type item = kind.isArray() ? kind.getComponentType()
					: type instanceof ParameterizedType parameterized ? parameterized.getActualTypeArguments()[0] : Object.class;
			for (int index = 0; index < array.size(); index++)
				collect(item, array.get(index), path + "/" + index, out, depth + 1);
		} else if (Map.class.isAssignableFrom(kind)) {
			if (!(json instanceof JsonObject object) || !(type instanceof ParameterizedType parameterized)) return;
			for (String key : object.keySet())
				collect(parameterized.getActualTypeArguments()[1], object.get(key), path + "/" + escape(key), out, depth + 1);
		} else if (json instanceof JsonObject object && !kind.isPrimitive() && !kind.isEnum() && !kind.isInterface()
				&& !kind.getName().startsWith("java.") && !kind.isAnnotationPresent(JsonAdapter.class)) {
			fields(kind, object, path, out, depth);
		}
	}

	private static void procedure(Class<?> kind, JsonElement json, String path, List<Reference> out) {
		boolean returnsValue = RetvalProcedure.class.isAssignableFrom(kind);
		JsonElement name = json instanceof JsonObject object ? object.get("name") : returnsValue ? null : json;
		if (!isString(name)) return;
		String text = name.getAsString();
		// The adapter for plain procedures strips this prefix; the return-value adapters read the name as it is.
		if (!returnsValue && text.startsWith(NameMapper.MCREATOR_PREFIX))
			text = text.substring(NameMapper.MCREATOR_PREFIX.length());
		if (text.isBlank() || text.equals("null")) return;
		out.add(new Reference(json.isJsonObject() ? path + "/name" : path, text, RETURN_TYPES.get(kind)));
	}

	private static boolean isString(JsonElement value) {
		return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString();
	}

	private static Class<?> storageClass(String type) {
		// Procedure and code bodies have their own validation.
		if (type == null || type.equals("code") || type.equals("procedure")) return null;
		try {
			return ModElementTypeLoader.getModElementType(type).getModElementStorageClass();
		} catch (RuntimeException exception) {
			return null;
		}
	}

	private static String topField(String path) {
		String[] parts = path.split("/");
		return parts.length > 2 && parts[1].equals("fields") ? parts[2] : parts[1];
	}

	private static String escape(String text) {
		return text.replace("~", "~0").replace("/", "~1");
	}
}
