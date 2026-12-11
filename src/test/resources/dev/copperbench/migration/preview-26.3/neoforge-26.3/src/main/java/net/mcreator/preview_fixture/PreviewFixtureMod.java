package net.mcreator.preview_fixture;

@net.neoforged.fml.common.Mod("preview_fixture")
public class PreviewFixtureMod {
	public static final String MODID = "preview_fixture";
	private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(MODID);
	private static final net.neoforged.neoforge.registries.DeferredRegister.Blocks BLOCKS = net.neoforged.neoforge.registries.DeferredRegister.createBlocks(MODID);
	private static final net.neoforged.neoforge.registries.DeferredRegister.Items ITEMS = net.neoforged.neoforge.registries.DeferredRegister.createItems(MODID);

	public PreviewFixtureMod(net.neoforged.bus.api.IEventBus modBus) {
		var camp_postBlock = BLOCKS.registerBlock("camp_post", net.mcreator.preview_fixture.block.camp_postBlock::new);
		ITEMS.registerSimpleBlockItem("camp_post", camp_postBlock, properties -> properties.stacksTo(64).rarity(net.minecraft.world.item.Rarity.COMMON));
		ITEMS.registerItem("camp_badge", net.mcreator.preview_fixture.item.camp_badgeItem::new);
		BLOCKS.register(modBus);
		ITEMS.register(modBus);
		LOGGER.info("COPPERBENCH_P263_NEOFORGE_INITIALIZED");
		// Start of user code block mod init
		// End of user code block mod init
	}
}