<#--
 # This file is part of Fabric-Generator-MCreator.
 # Copyright (C) 2012-2020, Pylo
 # Copyright (C) 2020-2026, Pylo, opensource contributors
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
<#include "../mcitems.ftl">
<#include "../procedures.java.ftl">

/*
 *	MCreator note: This file will be REGENERATED on each build.
 */

package ${package}.init;

<#assign itemextensions = w.getGElementsOfType("itemextension")?filter(e -> e.hasDispenseBehavior)>
<#assign specialentities = w.getGElementsOfType("specialentity")>
<@javacompress>
public class ${JavaModName}DispenseBehaviors {

	public static void load() {
			<#list itemextensions as extension>
			DispenserBlock.registerBehavior(${mappedMCItemToItem(extension.item)},
			<#if hasProcedure(extension.dispenseSuccessCondition)>
			new OptionalDispenseItemBehavior() {
				public ItemStack execute(BlockSource blockSource, ItemStack stack) {
					ItemStack itemstack = stack.copy();
					Level world = blockSource.getLevel();
					Direction direction = blockSource.getBlockState().getValue(DispenserBlock.FACING);
					int x = blockSource.getPos().getX();
					int y = blockSource.getPos().getY();
					int z = blockSource.getPos().getZ();

					this.setSuccess(<@procedureOBJToConditionCode extension.dispenseSuccessCondition/>);

					<#if hasProcedure(extension.dispenseResultItemstack)>
						boolean success = this.isSuccess();
						<#if hasReturnValueOf(extension.dispenseResultItemstack, "itemstack")>
							return <@procedureOBJToItemstackCode extension.dispenseResultItemstack, false/>;
						<#else>
							<@procedureOBJToCode extension.dispenseResultItemstack/>
							if (success) {
								itemstack.shrink(1);
							}
							return itemstack;
						</#if>
					<#else>
						if (this.isSuccess()) {
							itemstack.shrink(1);
						}
						return itemstack;
					</#if>
				}
			}
			<#else>
			new DefaultDispenseItemBehavior() {
				public ItemStack execute(BlockSource blockSource, ItemStack itemstack) {
					<#if hasProcedure(extension.dispenseResultItemstack)>
						<#if hasReturnValueOf(extension.dispenseResultItemstack, "itemstack")>
							return <@procedureCode extension.dispenseResultItemstack, {
								"x": "blockSource.getPos().getX()",
								"y": "blockSource.getPos().getY()",
								"z": "blockSource.getPos().getZ()",
								"itemstack": "itemstack.copy()",
								"world": "blockSource.getLevel()",
								"direction": "blockSource.getBlockState().getValue(DispenserBlock.FACING)",
								"success": "true" <#-- Dispense success condition defaults to true if not specified -->
							}, false/>;
						<#else>
							<@procedureCode extension.dispenseResultItemstack, {
								"x": "blockSource.getPos().getX()",
								"y": "blockSource.getPos().getY()",
								"z": "blockSource.getPos().getZ()",
								"itemstack": "itemstack.copy()",
								"world": "blockSource.getLevel()",
								"direction": "blockSource.getBlockState().getValue(DispenserBlock.FACING)",
								"success": "true" <#-- Dispense success condition defaults to true if not specified -->
							}/>
							itemstack.shrink(1);
							return itemstack;
						</#if>
					<#else>
						itemstack.shrink(1);
						return itemstack;
					</#if>
				}
			}
			</#if>
			);
			</#list>
			<#list specialentities as entity>
			DispenserBlock.registerBehavior(${JavaModName}Items.${entity.getModElement().getRegistryNameUpper()},
					new DefaultDispenseItemBehavior() {
						@Override protected ItemStack execute(BlockSource blockSource, ItemStack itemstack) {
							Direction direction = blockSource.getBlockState().getValue(DispenserBlock.FACING);
							BlockPos spawnPos = blockSource.getPos().relative(direction);
							Entity entity = ${JavaModName}Entities.${entity.getModElement().getRegistryNameUpper()}.create(blockSource.getLevel());
							if (entity == null)
								return super.execute(blockSource, itemstack);
							entity.setPos(spawnPos.getX() + 0.5D, spawnPos.getY() + 0.5D, spawnPos.getZ() + 0.5D);
							entity.setYRot(direction.toYRot());
							if (!blockSource.getLevel().noCollision(entity, entity.getBoundingBox()))
								return super.execute(blockSource, itemstack);
							blockSource.getLevel().addFreshEntity(entity);
							itemstack.shrink(1);
							return itemstack;
						}
					});
			</#list>
	}

}</@javacompress>
<#-- @formatter:on -->