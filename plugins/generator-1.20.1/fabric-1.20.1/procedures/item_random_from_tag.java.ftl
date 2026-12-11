<#include "mcelements.ftl">
(BuiltInRegistries.ITEM.getOrCreateTag(TagKey.create(Registries.ITEM, ${toResourceLocation(input$tag)})).getRandomElement(RandomSource.create())
		.orElseGet(() -> BuiltInRegistries.ITEM.wrapAsHolder(Items.AIR)).value())