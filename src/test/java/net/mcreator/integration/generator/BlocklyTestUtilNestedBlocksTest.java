package net.mcreator.integration.generator;

import dev.copperbench.testing.McreatorTestRuntime;
import net.mcreator.blockly.data.BlocklyLoader;
import net.mcreator.blockly.data.ToolboxBlock;
import net.mcreator.ui.blockly.BlocklyEditorType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class BlocklyTestUtilNestedBlocksTest {

	@BeforeAll static void initialize() throws Exception {
		McreatorTestRuntime.ensureInitialized();
	}

	@Test void toolboxDefaultsThatNestUnsupportedBlocksOfTheSameEditorAreReported() {
		ToolboxBlock itemDamaged = BlocklyLoader.INSTANCE.getBlockLoader(BlocklyEditorType.JSON_TRIGGER)
				.getDefinedBlocks().get("item_damaged");
		assertNotNull(itemDamaged);

		// Minecraft 1.20.1 has item predicates but no data components
		assertEquals("data_component_predicate_damage",
				BlocklyTestUtil.findUnsupportedNestedBlock(itemDamaged, Set.of("item_damaged", "item_predicate")));
		assertNull(BlocklyTestUtil.findUnsupportedNestedBlock(itemDamaged,
				Set.of("item_damaged", "item_predicate", "data_component_predicate_damage")));
	}
}
