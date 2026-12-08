package dev.copperbench.generator;

import dev.copperbench.core.application.BlockFieldContract;
import dev.copperbench.testing.McreatorTestRuntime;
import net.mcreator.element.types.Block;
import net.mcreator.generator.Generator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BlockStateFormatSupportTest {

	private static final List<String> KEPT_BLOCK_TEMPLATES = List.of("fabric-1.20.1", "neoforge-1.20.1", "fabric-1.21.1",
			"fabric-26.1.2", "neoforge-26.1.2", "fabric-26.2", "neoforge-26.2", "fabric-26.3", "neoforge-26.3");

	@BeforeAll static void initialize() throws Exception {
		McreatorTestRuntime.ensureInitialized();
	}

	@Test void onlyUpstreamBlockTemplatesOfferMultipartBlockStates() {
		assertTrue(BlockStateFormatSupport.multipartSupported(Generator.GENERATOR_CACHE.get("neoforge-1.21.1")));
		for (String id : KEPT_BLOCK_TEMPLATES)
			assertFalse(BlockStateFormatSupport.multipartSupported(Generator.GENERATOR_CACHE.get(id)), id);
		// a generator without block templates offers no block state format at all
		assertFalse(BlockStateFormatSupport.multipartSupported(Generator.GENERATOR_CACHE.get("datapack-1.21.1")));
	}

	@Test void generationRefusesMultipartOnlyWhereTheBlockTemplatesLackIt() {
		Block block = new Block(null);
		assertNull(BlockStateFormatSupport.unsupportedFormat(block, Generator.GENERATOR_CACHE.get("fabric-1.21.1")));

		block.multipartModel = true;
		assertNull(BlockStateFormatSupport.unsupportedFormat(block, Generator.GENERATOR_CACHE.get("neoforge-1.21.1")));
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
