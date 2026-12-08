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

	@Test void harnessWrappersThatTheGeneratorLacksAreReported() {
		var featureBlocks = BlocklyLoader.INSTANCE.getBlockLoader(BlocklyEditorType.FEATURE).getDefinedBlocks();
		// shape of the GTFeatureBlocks harness for block holder sets; feature_container is defined in JavaScript
		String harness = """
				<xml><block type="feature_container"><value name="feature"><block type="feature_no_op"></block></value>
				<next><block type="placement_block_predicate_filter"><value name="condition">
				<block type="block_predicate_matching_blocks"><value name="blockSet"><block type="block_holderset_tag">
				</block></value></block></value></block></next></block></xml>""";

		// Minecraft 1.20.1 templates cover block holder sets but not the placement and predicate around them
		assertEquals("placement_block_predicate_filter", BlocklyTestUtil.findUnsupportedBlock(harness, featureBlocks,
				Set.of("feature_no_op", "block_holderset_tag", "block_holderset_list")));
		assertEquals("block_predicate_matching_blocks", BlocklyTestUtil.findUnsupportedBlock(harness, featureBlocks,
				Set.of("feature_no_op", "block_holderset_tag", "placement_block_predicate_filter")));
		assertNull(BlocklyTestUtil.findUnsupportedBlock(harness, featureBlocks, Set.of("feature_no_op",
				"block_holderset_tag", "placement_block_predicate_filter", "block_predicate_matching_blocks")));
	}
}
