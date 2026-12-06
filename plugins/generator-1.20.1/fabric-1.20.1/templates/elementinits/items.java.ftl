<#--
 # This file is part of Fabric-Generator-MCreator.
 # Copyright (C) 2020-2023, Goldorion, opensource contributors
 #
 # Fabric-Generator-MCreator is free software: you can redistribute it and/or modify
 # it under the terms of the GNU Lesser General Public License as published by
 # the Free Software Foundation, either version 3 of the License, or
 # (at your option) any later version.

 # Fabric-Generator-MCreator is distributed in the hope that it will be useful,
 # but WITHOUT ANY WARRANTY; without even the implied warranty of
 # MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 # GNU Lesser General Public License for more details.
 #
 # You should have received a copy of the GNU Lesser General Public License
 # along with Fabric-Generator-MCreator.  If not, see <https://www.gnu.org/licenses/>.
-->

<#-- @formatter:off -->
/*
 *	MCreator note: This file will be REGENERATED on each build.
 */

<#compress>
package ${package}.init;

<#assign hasBlocks = false>
<#assign hasShields = w.getGElementsOfType("tool")?filter(e -> e.toolType == "Shield")?size != 0>

public class ${JavaModName}Items {

	<#list items as item>
		<#if item.getModElement().getTypeString() == "armor">
			<#if item.enableHelmet>
				public static Item ${item.getModElement().getRegistryNameUpper()}_HELMET;
			</#if>
			<#if item.enableBody>
				public static Item ${item.getModElement().getRegistryNameUpper()}_CHESTPLATE;
			</#if>
			<#if item.enableLeggings>
				public static Item ${item.getModElement().getRegistryNameUpper()}_LEGGINGS;
			</#if>
			<#if item.enableBoots>
				public static Item ${item.getModElement().getRegistryNameUpper()}_BOOTS;
			</#if>
		<#elseif item.getModElement().getTypeString() == "livingentity">
			public static Item ${item.getModElement().getRegistryNameUpper()}_SPAWN_EGG;
		<#elseif item.getModElement().getTypeString() == "fluid">
			<#if item.generateBucket>public static Item ${item.getModElement().getRegistryNameUpper()}_BUCKET;</#if>
		<#elseif item.getModElement().getTypeString() == "dimension">
			<#if item.hasIgniter()>public static Item ${item.getModElement().getRegistryNameUpper()};</#if>
		<#else>
			public static Item ${item.getModElement().getRegistryNameUpper()};
		</#if>
	</#list>

	public static void load() {
		<#list items as item>
			<#if item.getModElement().getTypeString() == "armor">
				<#if item.enableHelmet>
					${item.getModElement().getRegistryNameUpper()}_HELMET = register("${item.getModElement().getRegistryName()}_helmet", new ${item.getModElement().getName()}Item.Helmet());
				</#if>
				<#if item.enableBody>
					${item.getModElement().getRegistryNameUpper()}_CHESTPLATE = register("${item.getModElement().getRegistryName()}_chestplate", new ${item.getModElement().getName()}Item.Chestplate());
				</#if>
				<#if item.enableLeggings>
					${item.getModElement().getRegistryNameUpper()}_LEGGINGS = register("${item.getModElement().getRegistryName()}_leggings", new ${item.getModElement().getName()}Item.Leggings());
				</#if>
				<#if item.enableBoots>
					${item.getModElement().getRegistryNameUpper()}_BOOTS = register("${item.getModElement().getRegistryName()}_boots", new ${item.getModElement().getName()}Item.Boots());
				</#if>
			<#elseif item.getModElement().getTypeString() == "livingentity">
				${item.getModElement().getRegistryNameUpper()}_SPAWN_EGG = register("${item.getModElement().getRegistryName()}_spawn_egg", new SpawnEggItem(${JavaModName}Entities.${item.getModElement().getRegistryNameUpper()},
						${item.spawnEggBaseColor.getRGB()}, ${item.spawnEggDotColor.getRGB()}, new Item.Properties()));
				<#if !item.creativeTabs?has_content>
					ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.SPAWN_EGGS).register(content -> content.accept(${item.getModElement().getRegistryNameUpper()}_SPAWN_EGG));
				</#if>
			<#elseif item.getModElement().getTypeString() == "block" && item.blockBase! == "Sign">
				${item.getModElement().getRegistryNameUpper()} = register("${item.getModElement().getRegistryName()}", new SignItem(<@blockItemProperties item/>,
						${JavaModName}Blocks.${item.getModElement().getRegistryNameUpper()}, ${JavaModName}Blocks.${item.getWallRegistryNameUpper()}));
			<#elseif item.getModElement().getTypeString() == "block" && item.blockBase! == "HangingSign">
				${item.getModElement().getRegistryNameUpper()} = register("${item.getModElement().getRegistryName()}", new HangingSignItem(${JavaModName}Blocks.${item.getModElement().getRegistryNameUpper()},
						${JavaModName}Blocks.${item.getWallRegistryNameUpper()}, <@blockItemProperties item/>));
			<#elseif item.getModElement().getTypeString() == "block" || item.getModElement().getTypeString() == "plant">
				${item.getModElement().getRegistryNameUpper()} = register("${item.getModElement().getRegistryName()}", new BlockItem(${JavaModName}Blocks.${item.getModElement().getRegistryNameUpper()}, <@blockItemProperties item/>));
			<#elseif item.getModElement().getTypeString() == "fluid">
				<#if item.generateBucket>
					${item.getModElement().getRegistryNameUpper()}_BUCKET = register("${item.getModElement().getRegistryName()}_bucket", new ${item.getModElement().getName()}Item(new Item.Properties()));
				</#if>
			<#elseif item.getModElement().getTypeString() == "dimension">
				<#if item.hasIgniter()>
					${item.getModElement().getRegistryNameUpper()} = register("${item.getModElement().getRegistryName()}", new ${item.getModElement().getName()}Item());
				</#if>
			<#else>
				${item.getModElement().getRegistryNameUpper()} = register("${item.getModElement().getRegistryName()}", new ${item.getModElement().getName()}Item());
			</#if>
		</#list>
	}

	<#-- Item model properties of custom items are registered by ${JavaModName}ItemProperties on the client -->
	<#if hasShields>
	@Environment(EnvType.CLIENT) public static void clientLoad() {
		<#list items as item>
			<#if item.getModElement().getTypeString() == "tool" && item.toolType == "Shield">
				registerBlockingProperty(${item.getModElement().getRegistryNameUpper()});
			</#if>
		</#list>
	}
	</#if>

	private static Item register(String registryName, Item item) {
		return Registry.register(BuiltInRegistries.ITEM, new ResourceLocation(${JavaModName}.MODID, registryName), item);
	}

	<#if hasShields>
	@Environment(EnvType.CLIENT) private static void registerBlockingProperty(Item item) {
	    ItemProperties.register(item, new ResourceLocation("blocking"), (ClampedItemPropertyFunction) ItemProperties.getProperty(Items.SHIELD, new ResourceLocation("blocking")));
	}
	</#if>

}
</#compress>
<#macro blockItemProperties block>
new Item.Properties()
<#if block.maxStackSize != 64>.stacksTo(${block.maxStackSize})</#if>
<#if block.rarity != "COMMON">.rarity(Rarity.${block.rarity})</#if>
<#if block.immuneToFire>.fireResistant()</#if>
</#macro>
<#-- @formatter:on -->
