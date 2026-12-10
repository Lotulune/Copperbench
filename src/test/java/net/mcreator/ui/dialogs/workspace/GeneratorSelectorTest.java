package net.mcreator.ui.dialogs.workspace;

import dev.copperbench.testing.McreatorTestRuntime;
import net.mcreator.generator.Generator;
import net.mcreator.generator.GeneratorConfiguration;
import net.mcreator.generator.GeneratorFlavor;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** The generator selector behind the pencil button follows the same retirement rule as the generator combo boxes. */
class GeneratorSelectorTest {

	private static Set<String> choices(GeneratorFlavor flavor, boolean newWorkspace, String workspaceGenerator) {
		return GeneratorSelector.choices(Generator.GENERATOR_CACHE.values(), flavor, newWorkspace, workspaceGenerator)
				.stream().map(GeneratorConfiguration::getGeneratorName).collect(Collectors.toSet());
	}

	@Test void newWorkspaceSelectorLeavesRetiredGeneratorsOut() throws Exception {
		McreatorTestRuntime.ensureInitialized();
		for (GeneratorFlavor flavor : List.of(GeneratorFlavor.FABRIC, GeneratorFlavor.NEOFORGE)) {
			String loader = flavor.name().toLowerCase(Locale.ROOT);
			// The retired generator is still installed, so leaving it out is the selector's decision.
			assertNotNull(Generator.GENERATOR_CACHE.get(loader + "-26.1.2"));
			Set<String> ids = choices(flavor, true, null);
			assertFalse(ids.contains(loader + "-26.1.2"), ids.toString());
			for (String version : List.of("26.3", "26.2", "1.21.1", "1.20.1"))
				assertTrue(ids.contains(loader + "-" + version), ids.toString());
			assertTrue(ids.stream().allMatch(id -> id.startsWith(loader + "-")), ids.toString());
		}
	}

	@Test void existingWorkspaceKeepsOnlyItsOwnRetiredGenerator() throws Exception {
		McreatorTestRuntime.ensureInitialized();
		Set<String> ids = choices(GeneratorFlavor.FABRIC, false, "fabric-26.1.2");
		assertTrue(ids.contains("fabric-26.1.2"), ids.toString());
		// Switching to another loader stays possible, but not to that loader's retired generator.
		assertTrue(ids.contains("neoforge-26.3"), ids.toString());
		assertFalse(ids.contains("neoforge-26.1.2"), ids.toString());

		Set<String> current = choices(GeneratorFlavor.FABRIC, false, "fabric-26.3");
		assertFalse(current.contains("fabric-26.1.2"), current.toString());
	}

	@Test void listedRule() {
		assertFalse(GeneratorSelector.listed("fabric-26.1.2", null));
		assertFalse(GeneratorSelector.listed("neoforge-26.1.2", "neoforge-26.3"));
		assertTrue(GeneratorSelector.listed("neoforge-26.1.2", "neoforge-26.1.2"));
		assertTrue(GeneratorSelector.listed("fabric-26.3", null));
		// Generators outside the version track catalog are not retired.
		assertTrue(GeneratorSelector.listed("datapack-26.1.x", null));
	}
}
