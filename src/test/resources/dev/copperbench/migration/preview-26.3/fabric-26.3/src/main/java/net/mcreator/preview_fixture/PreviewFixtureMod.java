package net.mcreator.preview_fixture;

public class PreviewFixtureMod implements net.fabricmc.api.ModInitializer {
	public static final String MODID = "preview_fixture";
	private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(MODID);

	@Override
	public void onInitialize() {
		var camp_postBlockKey = net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.BLOCK, net.minecraft.resources.Identifier.fromNamespaceAndPath(MODID, "camp_post"));
		var camp_postBlock = net.minecraft.core.Registry.register(net.minecraft.core.registries.BuiltInRegistries.BLOCK, camp_postBlockKey,
				new net.mcreator.preview_fixture.block.camp_postBlock(net.minecraft.world.level.block.state.BlockBehaviour.Properties.of().setId(camp_postBlockKey)));
		var camp_postItemKey = net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.ITEM, net.minecraft.resources.Identifier.fromNamespaceAndPath(MODID, "camp_post"));
		net.minecraft.core.Registry.register(net.minecraft.core.registries.BuiltInRegistries.ITEM, camp_postItemKey,
				new net.minecraft.world.item.BlockItem(camp_postBlock, new net.minecraft.world.item.Item.Properties().setId(camp_postItemKey).useBlockDescriptionPrefix().stacksTo(64).rarity(net.minecraft.world.item.Rarity.COMMON)));
		var camp_badgeKey = net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.ITEM, net.minecraft.resources.Identifier.fromNamespaceAndPath(MODID, "camp_badge"));
		net.minecraft.core.Registry.register(net.minecraft.core.registries.BuiltInRegistries.ITEM, camp_badgeKey, new net.mcreator.preview_fixture.item.camp_badgeItem(new net.minecraft.world.item.Item.Properties().setId(camp_badgeKey)));
		LOGGER.info("COPPERBENCH_P263_FABRIC_INITIALIZED");
		// Start of user code block mod init
		// End of user code block mod init
	}
}