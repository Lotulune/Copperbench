<#include "mcelements.ftl">
(BuiltInRegistries.BLOCK.getOrCreateTag(TagKey.create(Registries.BLOCK, ${toResourceLocation(input$tag)})).getRandomElement(RandomSource.create())
	.orElseGet(() -> BuiltInRegistries.BLOCK.wrapAsHolder(Blocks.AIR)).value())