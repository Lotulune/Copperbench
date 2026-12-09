package dev.copperbench.generator;

import dev.copperbench.testing.McreatorTestRuntime;
import net.mcreator.element.BaseType;
import net.mcreator.element.ModElementType;
import net.mcreator.element.ModElementTypeLoader;
import net.mcreator.generator.DefinitionsProvider;
import net.mcreator.generator.Generator;
import net.mcreator.generator.GeneratorConfiguration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Generator templates read mod elements through {@code types.<key>}. The generator provides every mod element type's
 * plural name and, in base templates, {@code base_} plus each base type's plural name; any other key is missing, so a
 * condition on it is silently always false. Fabric 26.3 (Goldorion 2.10.3) shipped {@code types.configuredfeatures}
 * and {@code types.overlaies}: features, ore and plant generation and HUD overlays were never registered.
 */
class GeneratorTemplateTypeKeysTest {

	// Goldorion's Fabric mod classes call Stats.registerStats() behind types.stats. MCreator has no stat mod element
	// type and no bundled generator has a Stats template, so that condition is always false and generates nothing.
	private static final Set<String> KNOWN_UNUSED_KEYS = Set.of("stats");
	private static final Pattern TYPES_KEY = Pattern.compile(
			"(?<![A-Za-z0-9_])types(?:\\.([A-Za-z_]+)|\\[\\s*[\"']([A-Za-z_]+)[\"']\\s*])");

	@BeforeAll static void initialize() throws Exception {
		McreatorTestRuntime.ensureInitialized();
	}

	@Test void bundledTemplatesOnlyReadTypesKeysTheGeneratorProvides() throws IOException {
		Set<String> provided = new HashSet<>();
		for (ModElementType<?> type : ModElementTypeLoader.getAllModElementTypes())
			provided.add(type.getPluralName());
		for (GeneratorConfiguration configuration : Generator.GENERATOR_CACHE.values()) {
			for (ModElementType<?> type : ModElementTypeLoader.getAllModElementTypes()) {
				Map<?, ?> definition = configuration.getDefinitionsProvider().getModElementDefinition(type);
				if (definition != null && definition.get("base_types") instanceof List<?> baseTypes) {
					for (Object baseType : baseTypes) {
						String name = baseType instanceof Map<?, ?> map ? String.valueOf(map.get("type")) : baseType.toString();
						provided.add("base_" + BaseType.of(name).getPluralName());
					}
				}
			}
		}
		for (BaseType baseType : BaseType.values())
			provided.add("base_" + baseType.getPluralName());

		List<String> unknown = new ArrayList<>();
		try (Stream<Path> files = Files.walk(Path.of("plugins"))) {
			for (Path file : files.filter(Files::isRegularFile)
					.filter(f -> f.toString().endsWith(".ftl") || f.toString().endsWith(".yaml")).sorted().toList()) {
				String[] lines = new String(Files.readAllBytes(file), StandardCharsets.UTF_8).split("\n", -1);
				for (int line = 0; line < lines.length; line++) {
					Matcher matcher = TYPES_KEY.matcher(lines[line]);
					while (matcher.find()) {
						String key = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
						if (!provided.contains(key) && !KNOWN_UNUSED_KEYS.contains(key))
							unknown.add(file.toString().replace('\\', '/') + ":" + (line + 1) + " types." + key);
					}
				}
			}
		}
		assertEquals(List.of(), unknown);
	}

	@Test void fabric263FeatureInitCoversEveryConfiguredFeature() {
		// Goldorion 26.3 moved ore blocks and plants to the configuredfeature base type and limited the feature base
		// type to features with generation conditions, so Features.java must be the configuredfeature base type's
		// template for ores, plants and plain placed features to be added to biomes.
		DefinitionsProvider definitions = Generator.GENERATOR_CACHE.get("fabric-26.3").getDefinitionsProvider();
		assertTrue(globalTemplates(definitions.getBaseTypeDefinition(BaseType.CONFIGUREDFEATURE))
				.contains("elementinits/features.java.ftl"));
		assertFalse(globalTemplates(definitions.getBaseTypeDefinition(BaseType.of("feature")))
				.contains("elementinits/features.java.ftl"));
	}

	private static List<String> globalTemplates(Map<?, ?> definition) {
		if (definition == null || !(definition.get("global_templates") instanceof List<?> templates))
			return List.of();
		return templates.stream().map(template -> String.valueOf(((Map<?, ?>) template).get("template"))).toList();
	}
}
