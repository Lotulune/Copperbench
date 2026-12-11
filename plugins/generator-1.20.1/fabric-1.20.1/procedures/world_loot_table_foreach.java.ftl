<#include "mcelements.ftl">
<#-- @formatter:off -->
<#-- Minecraft 1.20.1 rejects loot parameters outside the chosen set, so the set lists exactly the parameters given here -->
if (!world.isClientSide() && world.getServer() != null) {
	BlockPos _bpLootTblWorld = ${toBlockPos(input$x, input$y, input$z)};
	for (ItemStack itemstackiterator : world.getServer().getLootData().getLootTable(${toResourceLocation(input$location)})
			.getRandomItems(new LootParams.Builder((ServerLevel) world)
					.withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(_bpLootTblWorld))
					.withParameter(LootContextParams.BLOCK_STATE, world.getBlockState(_bpLootTblWorld))
					.withOptionalParameter(LootContextParams.BLOCK_ENTITY, world.getBlockEntity(_bpLootTblWorld))
					.create(LootContextParamSet.builder().required(LootContextParams.ORIGIN).required(LootContextParams.BLOCK_STATE)
							.optional(LootContextParams.BLOCK_ENTITY).build()))) {
		${statement$foreach}
	}
}
<#-- @formatter:on -->