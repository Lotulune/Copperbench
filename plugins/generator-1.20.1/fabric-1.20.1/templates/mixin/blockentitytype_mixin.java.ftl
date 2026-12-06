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

<#-- Minecraft 1.20.1 has no API to add blocks to a block entity type, so the sign types accept the mod sign blocks here -->
@Mixin(BlockEntityType.class)
public abstract class BlockEntityTypeMixin {

	@Inject(method = "isValid(Lnet/minecraft/world/level/block/state/BlockState;)Z", at = @At("HEAD"), cancellable = true)
	private void copperbench$acceptModSigns(BlockState state, CallbackInfoReturnable<Boolean> cir) {
		Object type = this;
		if ((type == BlockEntityType.SIGN && ${JavaModName}WoodTypes.SIGNS.contains(state.getBlock()))
				|| (type == BlockEntityType.HANGING_SIGN && ${JavaModName}WoodTypes.HANGING_SIGNS.contains(state.getBlock())))
			cir.setReturnValue(true);
	}

}
<#-- @formatter:on -->