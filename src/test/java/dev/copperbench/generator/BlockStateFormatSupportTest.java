package dev.copperbench.generator;

import dev.copperbench.core.application.BlockFieldContract;
import dev.copperbench.testing.McreatorTestRuntime;
import net.mcreator.element.ModElementType;
import net.mcreator.element.types.Block;
import net.mcreator.generator.Generator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BlockStateFormatSupportTest {

	private static final List<String> KEPT_BLOCK_TEMPLATES = List.of("fabric-1.20.1", "neoforge-1.20.1", "fabric-1.21.1",
			"fabric-26.1.2", "neoforge-26.1.2", "fabric-26.2", "neoforge-26.2");
	// The adopted 26.3 generators are synchronized from MCreator 2026.3; Goldorion Fabric 26.3 imports the NeoForge 26.3 block states template.
	private static final List<String> UPSTREAM_BLOCK_TEMPLATES = List.of("neoforge-1.21.1", "neoforge-26.3", "fabric-26.3");

	@BeforeAll static void initialize() throws Exception {
		McreatorTestRuntime.ensureInitialized();
	}

	@Test void onlyUpstreamBlockTemplatesOfferMultipartBlockStates() {
		for (String id : UPSTREAM_BLOCK_TEMPLATES)
			assertTrue(BlockStateFormatSupport.multipartSupported(Generator.GENERATOR_CACHE.get(id)), id);
		for (String id : KEPT_BLOCK_TEMPLATES) {
			var configuration = Generator.GENERATOR_CACHE.get(id);
			// the block definition must load and declare the key; an unreadable definition is not "unsupported"
			var definition = configuration.getDefinitionsProvider().getModElementDefinition(ModElementType.BLOCK);
			assertNotNull(definition, id);
			assertEquals("false", String.valueOf(definition.get(BlockStateFormatSupport.MULTIPART_KEY)), id);
			assertNotNull(definition.get("templates"), id);
			assertFalse(BlockStateFormatSupport.multipartSupported(configuration), id);
		}
		// a generator without block templates offers no block state format at all
		assertFalse(BlockStateFormatSupport.multipartSupported(Generator.GENERATOR_CACHE.get("datapack-1.21.1")));
	}

	@Test void generationRefusesMultipartOnlyWhereTheBlockTemplatesLackIt() {
		Block block = new Block(null);
		assertNull(BlockStateFormatSupport.unsupportedFormat(block, Generator.GENERATOR_CACHE.get("fabric-1.21.1")));

		block.multipartModel = true;
		for (String id : UPSTREAM_BLOCK_TEMPLATES)
			assertNull(BlockStateFormatSupport.unsupportedFormat(block, Generator.GENERATOR_CACHE.get(id)), id);
		for (String id : KEPT_BLOCK_TEMPLATES) {
			String message = BlockStateFormatSupport.unsupportedFormat(block, Generator.GENERATOR_CACHE.get(id));
			assertNotNull(message, id);
			assertTrue(message.contains("multipart block states") && message.contains("variants format"), message);
		}
	}

	@Test void structuredContractExplainsWhyMultipartIsNotWritable() {
		String reason = BlockFieldContract.unwritableReason("multipartModel", "fallback");
		assertTrue(reason.contains("Multipart block states") && reason.contains("NeoForge 1.21.1"), reason);
		assertEquals("fallback", BlockFieldContract.unwritableReason("states", "fallback"));
	}
}
