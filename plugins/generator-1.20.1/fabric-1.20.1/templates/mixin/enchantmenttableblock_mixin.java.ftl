<#--
 # This file is part of Fabric-Generator-MCreator.
 # Copyright (C) 2020-2026, Goldorion, opensource contributors
 #
 # Fabric-Generator-MCreator is free software: you can redistribute it and/or modify
 # it under the terms of the GNU General Public License as published by
 # the Free Software Foundation, either version 3 of the License, or
 # (at your option) any later version.
-->

<#-- @formatter:off -->
package ${package}.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;

<#-- Minecraft 1.20.1 checks bookshelves inside a lambda of EnchantmentMenu.slotsChanged, so the static check itself is the stable target -->
@Mixin(EnchantmentTableBlock.class)
public abstract class EnchantmentTableBlockMixin {

	<#-- Built lazily: EnchantmentTableBlock is initialised while vanilla blocks are still being created, before mod blocks exist -->
	@Unique private static Map<Block, Integer> copperbench$values;

	@Unique private static Map<Block, Integer> copperbench$values() {
		if (copperbench$values == null) {
			Map<Block, Integer> values = new HashMap<>();
			<#list w.getGElementsOfType('block')?filter(e -> e.enchantPowerBonus gt 0) as block>
			values.put(${JavaModName}Blocks.${block.getModElement().getRegistryNameUpper()}, ${block.enchantPowerBonus?round});
			</#list>
			copperbench$values = values;
		}
		return copperbench$values;
	}

	@ModifyReturnValue(method = "isValidBookShelf(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;)Z", at = @At("RETURN"))
	private static boolean copperbench$includeCustomEnchantPower(boolean original, Level level, BlockPos tablePos, BlockPos offset) {
		if (original)
			return true;
		Block block = level.getBlockState(tablePos.offset(offset)).getBlock();
		if (copperbench$values().getOrDefault(block, 0) <= 0)
			return false;
		return level.getBlockState(tablePos.offset(offset.getX() / 2, offset.getY(), offset.getZ() / 2)).is(BlockTags.ENCHANTMENT_POWER_TRANSMITTER);
	}

}
<#-- @formatter:on -->
