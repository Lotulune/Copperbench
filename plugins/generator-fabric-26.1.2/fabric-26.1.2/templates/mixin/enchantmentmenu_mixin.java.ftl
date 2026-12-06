<#--
 # This file is part of Fabric-Generator-MCreator.
 # Copyright (C) 2020-2026, Goldorion, opensource contributors
 #
 # Fabric-Generator-MCreator is free software: you can redistribute it and/or modify
 # it under the terms of the GNU General Public License as published by
 # the Free Software Foundation, either version 3 of the License, or
 # (at your option) any later version.
 #
 # Fabric-Generator-MCreator is distributed in the hope that it will be useful,
 # but WITHOUT ANY WARRANTY; without even the implied warranty of
 # MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 # GNU General Public License for more details.
 #
 # You should have received a copy of the GNU General Public License
 # along with Fabric-Generator-MCreator. If not, see <https://www.gnu.org/licenses/>.
-->

<#-- @formatter:off -->
package ${package}.mixin;

<#-- Explicit port of the Minecraft 26.1.2 EnchantmentMenu.slotsChanged cost roll: copying CFR-decompiled lines by number breaks whenever the decompiler output shifts -->
@Mixin(EnchantmentMenu.class)
public abstract class EnchantmentMenuMixin {

	@Unique
	private static final HashMap<Block, Integer> VALUES = new HashMap<>() {{
		<#list w.getGElementsOfType('block')?filter(e -> e.enchantPowerBonus gt 0) as block>
		put(${JavaModName}Blocks.${block.getModElement().getRegistryNameUpper()}, ${block.enchantPowerBonus?round});
		</#list>
	}};

	@Final @Shadow private Container enchantSlots;
	@Final @Shadow private ContainerLevelAccess access;
	@Final @Shadow private RandomSource random;
	@Final @Shadow private DataSlot enchantmentSeed;

	@Shadow private List<EnchantmentInstance> getEnchantmentList(RegistryAccess registryAccess, ItemStack itemStack, int slot, int enchantmentCost) {
		throw new AssertionError();
	}

	@Unique private final EnchantmentMenu self = (EnchantmentMenu) (Object) this;

	@Inject(method = "slotsChanged(Lnet/minecraft/world/Container;)V", at = @At(value = "TAIL"))
	public void slotsChangedInject(Container container, CallbackInfo ci) {
		if (container != this.enchantSlots)
			return;
		ItemStack itemStack = container.getItem(0);
		if (itemStack.isEmpty() || !itemStack.isEnchantable())
			return;
		this.access.execute((level, pos) -> {
			int bookcases = 0;
			boolean customBookcases = false;
			for (BlockPos offset : EnchantingTableBlock.BOOKSHELF_OFFSETS) {
				if (EnchantingTableBlock.isValidBookShelf(level, pos, offset)) {
					bookcases++;
					continue;
				}
				Integer bonus = VALUES.get(level.getBlockState(pos.offset(offset)).getBlock());
				if (bonus != null && level.getBlockState(pos.offset(offset.getX() / 2, offset.getY(), offset.getZ() / 2)).is(BlockTags.ENCHANTMENT_POWER_TRANSMITTER)) {
					bookcases += bonus;
					customBookcases = true;
				}
			}
			<#-- Without custom bookcases vanilla has already rolled the same costs -->
			if (!customBookcases)
				return;
			IdMap<Holder<Enchantment>> holders = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).asHolderIdMap();
			this.random.setSeed(this.enchantmentSeed.get());
			for (int i = 0; i < 3; ++i) {
				self.costs[i] = EnchantmentHelper.getEnchantmentCost(this.random, i, bookcases, itemStack);
				self.enchantClue[i] = -1;
				self.levelClue[i] = -1;
				if (self.costs[i] < i + 1)
					self.costs[i] = 0;
			}
			for (int i = 0; i < 3; ++i) {
				if (self.costs[i] <= 0)
					continue;
				List<EnchantmentInstance> list = this.getEnchantmentList(level.registryAccess(), itemStack, i, self.costs[i]);
				if (list.isEmpty())
					continue;
				EnchantmentInstance enchantment = list.get(this.random.nextInt(list.size()));
				self.enchantClue[i] = holders.getId(enchantment.enchantment());
				self.levelClue[i] = enchantment.level();
			}
			self.broadcastChanges();
		});
	}

}
<#-- @formatter:on -->