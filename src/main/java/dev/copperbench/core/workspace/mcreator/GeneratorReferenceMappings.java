package dev.copperbench.core.workspace.mcreator;

import net.mcreator.generator.mapping.NameMapper;
import net.mcreator.minecraft.DataListEntry;
import net.mcreator.minecraft.DataListLoader;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves vanilla reference names against one generator mapping table.
 *
 * <p>An upstream {@code NameMapper} silently replaces a name that is missing from a table with the table's
 * {@code _default} entry, so {@code Items.CHARCOAL} becomes air in a 1.21.1 recipe. These tables use legacy keys
 * ({@code Items.COAL#1}) whose values name the modern constant and registry id. Such modern names are accepted here
 * as aliases of the key whose generated output they name; any other missing name is reported instead of
 * being replaced.
 */
final class GeneratorReferenceMappings {
	private static final Pattern JAVA_CONSTANT = Pattern.compile("[A-Za-z][A-Za-z0-9_]*\\.[A-Z][A-Z0-9_]*");
	private static final Pattern REGISTRY_ID = Pattern.compile("(?:minecraft:)?([a-z0-9_][a-z0-9_./-]*)");
	private static final List<String> PASS_THROUGH_PREFIXES = List.of(NameMapper.MCREATOR_PREFIX,
			NameMapper.EXTERNAL_PREFIX, "TAG:", "POTION:", "#");
	/**
	 * Tables whose fallback is another real game object. Other tables use their fallback as a deliberate
	 * "none" value (an advancement parent of {@code ROOT}, the {@code default} equipment slot), so a name
	 * missing from them is not an error.
	 */
	private static final Set<String> CHECKED_SOURCES = Set.of("blocksitems", "entities", "effects", "enchantments",
			"particles", "sounds", "biomes", "damagesources", "fluids", "villagerprofessions", "attributes",
			"projectiles", "structures", "configuredfeatures", "gameevents");
	private static final Map<Map<?, ?>, Index> INDEXES = Collections.synchronizedMap(new IdentityHashMap<>());

	private GeneratorReferenceMappings() {
	}

	sealed interface Resolution permits Mapped, Alias, Unmapped, Ambiguous {
	}

	/** The name is a table key, is empty, or reaches the generator unchanged (prefixed or no fallback). */
	record Mapped(String value) implements Resolution {
	}

	/** The name is not a key, but exactly one generated output carries it. */
	record Alias(String value, String canonical) implements Resolution {
	}

	/** The name would be replaced by the table's fallback entry. */
	record Unmapped(String value, List<String> suggestions) implements Resolution {
	}

	/** The name is carried by keys that generate different output. */
	record Ambiguous(String value, List<String> candidates) implements Resolution {
	}

	static Resolution resolve(Map<?, ?> mapping, String source, String value) {
		if (value == null || value.isEmpty() || mapping == null || !CHECKED_SOURCES.contains(source)
				|| mapping.containsKey(value))
			return new Mapped(value);
		for (String prefix : PASS_THROUGH_PREFIXES)
			if (value.startsWith(prefix)) return new Mapped(value);
		for (String prefix : bypassPrefixes(mapping))
			if (value.startsWith(prefix)) return new Mapped(value);
		// Without a fallback entry the upstream mapper emits the name itself, so nothing is silently replaced.
		if (!mapping.containsKey("_default")) return new Mapped(value);
		Index index = INDEXES.computeIfAbsent(mapping, ignored -> new Index(mapping, source));
		List<String> candidates = index.aliases.get(value);
		if (candidates == null && value.startsWith("minecraft:"))
			candidates = index.aliases.get(value.substring("minecraft:".length()));
		if (candidates == null || candidates.isEmpty()) return new Unmapped(value, index.suggestions(value));
		// A key that generates a tag (Blocks.WOOL -> #minecraft:wool) stands for a group, not the one object named.
		List<String> single = candidates.stream()
				.filter(candidate -> Index.outputs(mapping.get(candidate)).stream().noneMatch(o -> o.startsWith("#")))
				.toList();
		if (!single.isEmpty()) candidates = single;
		Map<Object, List<String>> byOutput = new LinkedHashMap<>();
		for (String candidate : candidates)
			byOutput.computeIfAbsent(mapping.get(candidate), ignored -> new ArrayList<>()).add(candidate);
		if (byOutput.size() > 1)
			return new Ambiguous(value, candidates.stream().sorted(index.preference()).limit(5).toList());
		return new Alias(value, candidates.stream().min(index.preference()).orElseThrow());
	}

	/** Explains a resolution that cannot be stored or generated; the caller adds the field location. */
	static String problem(Resolution resolution, String source, String generator) {
		return switch (resolution) {
			case Unmapped unmapped -> unmapped.value() + " is not a " + source + " value of generator " + generator
					+ ", so it would be generated as the fallback value." + (unmapped.suggestions().isEmpty() ? ""
					: " Did you mean " + String.join(", ", unmapped.suggestions()) + "?")
					+ " Use get_field_reference_options to list the supported values.";
			case Ambiguous ambiguous -> ambiguous.value() + " names different " + source + " values of generator "
					+ generator + ": " + String.join(", ", ambiguous.candidates()) + ". Choose one of them.";
			case Alias alias -> alias.value() + " is not a " + source + " value of generator " + generator
					+ "; use " + alias.canonical() + ".";
			case Mapped mapped -> mapped.value() + " is a " + source + " value of generator " + generator + ".";
		};
	}

	private static List<String> bypassPrefixes(Map<?, ?> mapping) {
		return switch (mapping.get("_bypass_prefix")) {
			case String prefix -> List.of(prefix);
			case Collection<?> prefixes -> prefixes.stream().filter(String.class::isInstance).map(String.class::cast)
					.toList();
			case null, default -> List.of();
		};
	}

	private static final class Index {
		private final Map<String, List<String>> aliases = new LinkedHashMap<>();
		private final Set<String> keys = new TreeSet<>();
		private final Set<String> published;

		private Index(Map<?, ?> mapping, String source) {
			Map<String, DataListEntry> datalist = source == null ? null : DataListLoader.loadDataMap(source);
			published = datalist == null ? Set.of() : datalist.keySet();
			for (var entry : mapping.entrySet()) {
				if (!(entry.getKey() instanceof String key) || key.startsWith("_")) continue;
				keys.add(key);
				for (String output : outputs(entry.getValue())) {
					if (JAVA_CONSTANT.matcher(output).matches()) {
						add(mapping, output, key);
						continue;
					}
					Matcher registry = REGISTRY_ID.matcher(output);
					if (registry.matches()) {
						add(mapping, registry.group(1), key);
						add(mapping, "minecraft:" + registry.group(1), key);
					}
				}
			}
		}

		private void add(Map<?, ?> mapping, String alias, String key) {
			if (mapping.containsKey(alias)) return;
			List<String> keysForAlias = aliases.computeIfAbsent(alias, ignored -> new ArrayList<>());
			if (!keysForAlias.contains(key)) keysForAlias.add(key);
		}

		/** Published names first, then plain keys before legacy {@code #n} variants, then the shortest. */
		private Comparator<String> preference() {
			return Comparator.<String, Boolean>comparing(key -> !published.contains(key))
					.thenComparing(key -> key.contains("#"))
					.thenComparingInt(String::length)
					.thenComparing(Comparator.naturalOrder());
		}

		private List<String> suggestions(String value) {
			String token = token(value);
			if (token.length() < 3) return List.of();
			Set<String> matches = new LinkedHashSet<>();
			for (String key : keys)
				if (token(key).contains(token)) matches.add(key);
			for (var alias : aliases.entrySet())
				if (token(alias.getKey()).contains(token)) matches.add(alias.getValue().stream().min(preference()).orElseThrow());
			return matches.stream().sorted(preference()).limit(5).toList();
		}

		private static String token(String value) {
			String text = value.contains(":") ? value.substring(value.lastIndexOf(':') + 1) : value;
			text = text.contains(".") ? text.substring(text.lastIndexOf('.') + 1) : text;
			int variant = text.indexOf('#');
			return (variant >= 0 ? text.substring(0, variant) : text).toLowerCase(Locale.ROOT);
		}

		private static List<String> outputs(Object value) {
			return switch (value) {
				case String text -> List.of(text);
				case Collection<?> values -> values.stream().filter(String.class::isInstance).map(String.class::cast)
						.toList();
				case null, default -> List.of();
			};
		}
	}
}
