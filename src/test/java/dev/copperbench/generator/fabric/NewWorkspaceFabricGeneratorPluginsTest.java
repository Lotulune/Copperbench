/*
 * Copyright (C) 2026 Copperbench contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package dev.copperbench.generator.fabric;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NewWorkspaceFabricGeneratorPluginsTest {

	@Test void incompleteGeneratorsDoNotOverrideTheUpstreamStableDefault() throws Exception {
		for (Path yaml : List.of(
				Path.of("plugins/generator-fabric-26.2/fabric-26.2/generator.yaml"),
				Path.of("plugins/generator-26.2/neoforge-26.2/generator.yaml"),
				Path.of("plugins/generator-fabric-26.1.2/fabric-26.1.2/generator.yaml"),
				Path.of("plugins/generator-26.1.x/neoforge-26.1.2/generator.yaml"),
				Path.of("plugins/generator-26.1.x/datapack-26.1.x/generator.yaml"),
				Path.of("plugins/generator-26.1.x/resourcepack-26.1.x/generator.yaml"),
				Path.of("plugins/generator-1.21.1/fabric-1.21.1/generator.yaml"))) {
			assertTrue(Files.readString(yaml).contains("status: experimental"), yaml.toString());
		}
		assertTrue(Files.readString(Path.of("plugins/generator-1.21.1/neoforge-1.21.1/generator.yaml"))
				.contains("status: lts"));
	}

	@Test void maintenance1201FabricLoaderMetadataMatchesBuildDependency() throws Exception {
		Path build = Path.of("plugins/generator-1.20.1/fabric-1.20.1/workspacebase/build.gradle");
		Path metadata = Path.of(
				"plugins/generator-1.20.1/fabric-1.20.1/templates/modbase/fabric.mod.json.ftl");
		assertTrue(Files.readString(build).contains("fabric-loader:0.15.11"), build.toString());
		assertTrue(Files.readString(metadata).contains("\"fabricloader\": \">=0.15.11\""),
				"generated metadata must not require a newer Loader than the generated build resolves");
	}

	@Test void advancementTemplatesIgnoreTheLegacyNoFunctionSentinel() throws Exception {
		for (Path template : List.of(
				Path.of("plugins/generator-1.21.1/datapack-1.21.1/templates/advancement.json.ftl"),
				Path.of("plugins/generator-26.1.x/datapack-26.1.x/templates/advancement.json.ftl"))) {
			assertTrue(Files.readString(template)
					.contains("data.rewardFunction?has_content && data.rewardFunction != \"No function\""),
					template.toString());
		}
	}

	@Test void fabric262PluginPinsMinecraft26_2() throws Exception {
		Path yaml = Path.of("plugins/generator-fabric-26.2/fabric-26.2/generator.yaml");
		Path wrapper = Path.of(
				"plugins/generator-fabric-26.2/fabric-26.2/workspacebase/gradle/wrapper/gradle-wrapper.properties");
		assertTrue(Files.isRegularFile(yaml));
		String text = Files.readString(yaml);
		assertTrue(text.contains("buildfileversion: 0.158.0"));
		assertTrue(text.contains("datapack-26.1.x"));
		assertTrue(Files.readString(wrapper).contains("gradle-9.7.0-bin.zip"));
		assertTrue(Files.readString(Path.of("plugins/generator-fabric-26.2/plugin.json"))
				.contains("\"id\": \"generator-fabric-26.2\""));
	}

	@Test void fabric1211PluginUses1211ImportsAndResourceLocation() throws Exception {
		Path yaml = Path.of("plugins/generator-1.21.1/fabric-1.21.1/generator.yaml");
		Path gradle = Path.of("plugins/generator-1.21.1/fabric-1.21.1/workspacebase/build.gradle");
		Path item = Path.of("plugins/generator-1.21.1/fabric-1.21.1/templates/item/item.java.ftl");
		assertTrue(Files.isRegularFile(yaml));
		String text = Files.readString(yaml);
		assertTrue(text.contains("buildfileversion: 0.116.15"));
		assertTrue(text.contains("datapack-1.21.1"));
		assertTrue(text.contains("neoforge-1.21.1"));
		assertFalse(text.contains("neoforge-26.1.2"));
		assertTrue(Files.readString(gradle).contains("VERSION_21"));
		assertTrue(Files.readString(gradle).contains("net.fabricmc.fabric-loom-remap"));
		assertTrue(Files.readString(gradle).contains("mappings loom.officialMojangMappings()"));
		assertTrue(Files.readString(gradle).contains("modImplementation \"net.fabricmc:fabric-loader"));
		assertTrue(Files.readString(item).contains("ResourceLocation"));
		assertFalse(Files.readString(item).contains("Identifier.parse"));
		Path attributes = Path.of("plugins/generator-1.21.1/fabric-1.21.1/mappings/attributes.yaml");
		assertTrue(Files.isRegularFile(attributes));
		// No scalar override: the datapack-1.21.1 list template maps custom attributes to JSON ids, as on neoforge-1.21.1.
		assertFalse(Files.readString(attributes).contains("_mcreator_map_template"));
	}

	@Test void neoforge262PluginPinsNeoForge262() throws Exception {
		Path yaml = Path.of("plugins/generator-26.2/neoforge-26.2/generator.yaml");
		assertTrue(Files.isRegularFile(yaml));
		assertTrue(Files.readString(yaml).contains("buildfileversion: 26.2.0.63"));
		assertTrue(Files.readString(Path.of("plugins/generator-26.2/plugin.json")).contains("\"id\": \"generator-26.2\""));
		assertTrue(Files.readString(Path.of(
						"plugins/generator-26.2/neoforge-26.2/workspacebase/gradle/wrapper/gradle-wrapper.properties"))
				.contains("gradle-9.7.0-bin.zip"));
	}

	@Test void maintenance1201PluginsUseJava17AndGradle88() throws Exception {
		assertTrue(Files.readString(Path.of("plugins/generator-1.20.1/fabric-1.20.1/generator.yaml"))
				.contains("buildfileversion: 0.92.2"));
		String fabric1201Gradle = Files.readString(
				Path.of("plugins/generator-1.20.1/fabric-1.20.1/workspacebase/build.gradle"));
		assertTrue(fabric1201Gradle.contains("VERSION_17"));
		assertTrue(fabric1201Gradle.contains("mappings loom.officialMojangMappings()"));
		assertTrue(fabric1201Gradle.contains("modImplementation \"net.fabricmc:fabric-loader"));
		assertTrue(Files.readString(Path.of(
						"plugins/generator-1.20.1/fabric-1.20.1/workspacebase/gradle/wrapper/gradle-wrapper.properties"))
				.contains("gradle-8.8-bin.zip"));
		assertTrue(Files.readString(Path.of("plugins/generator-1.20.1/neoforge-1.20.1/workspacebase/build.gradle"))
				.contains("net.neoforged.gradle.userdev"));
		assertTrue(Files.readString(Path.of("plugins/generator-1.20.1/neoforge-1.20.1/generator.yaml"))
				.contains("buildfileversion: 47.1.106"));
		assertTrue(Files.readString(Path.of("plugins/generator-1.20.1/plugin.json"))
				.contains("\"id\": \"generator-1.20.1\""));
	}

	@Test void fabricRuntimeMetadataMatchesEachTrackJavaVersion() throws Exception {
		assertTrue(Files.readString(Path.of(
				"plugins/generator-1.20.1/fabric-1.20.1/templates/modbase/fabric.mod.json.ftl"))
				.contains("\"java\": \">=17\""));
		assertTrue(Files.readString(Path.of(
				"plugins/generator-1.21.1/fabric-1.21.1/templates/modbase/fabric.mod.json.ftl"))
				.contains("\"java\": \">=21\""));
	}

	/** These templates once used 1.21.2+ signatures, so generated mods failed to compile on 1.21.1. */
	@Test void fabric1211TemplatesUse1211Signatures() throws Exception {
		Path root = Path.of("plugins/generator-1.21.1/fabric-1.21.1");
		String triggers = Files.readString(root.resolve("utils/triggers.java.ftl"));
		assertTrue(triggers.contains("Block neighborBlock, BlockPos fromPos, boolean moving)"));
		assertTrue(triggers.contains("Entity entity, float distance)"));
		String tool = Files.readString(root.resolve("templates/tool.java.ftl"));
		assertFalse(tool.contains(".attributes(SwordItem.createAttributes("), "Vanilla 1.21.1 only accepts an int damage");
		Map<String, List<String>> removed = Map.of(
				"templates/block/block.java.ftl", List.of("ParticleLeavesBlock", "overrideLootTable", "overrideDescription"),
				"templates/block/blockentity.java.ftl", List.of("preRemoveSideEffects"),
				"templates/block/blockentity_renderer.java.ftl", List.of("@SubscribeEvent", "EntityRenderersEvent"),
				"templates/gui/gui_container.java.ftl", List.of("ContainerInput"),
				"templates/item/item.java.ftl", List.of("RangeSelectItemModelProperty", "ItemOwner"),
				"templates/elementinits/itemproperties.java.ftl", List.of("ItemModelProperty", "ID_MAPPER"),
				"templates/modbase/mod_client.java.ftl", List.of("LegacyOverrideSelectItemModel"),
				"templates/biome/tree_fruits_decorator.java.ftl", List.of("mcc.getMethod"));
		for (var entry : removed.entrySet()) {
			String source = Files.readString(root.resolve(entry.getKey()));
			for (String api : entry.getValue()) assertFalse(source.contains(api), entry.getKey() + " uses " + api);
		}
		assertFalse(Files.exists(root.resolve("templates/item/overrides_model.java.ftl")));
		assertTrue(Files.readString(root.resolve("templates/elementinits/itemproperties.java.ftl"))
				.contains("ItemProperties.register("));
	}

	/**
	 * Fabric 1.21.1 reuses NeoForge 1.21.1 element templates and once carried Minecraft 1.21.2+ and Fabric 26.x
	 * names, so generated mods failed to compile. These guards keep every override on APIs that exist in
	 * Minecraft 1.21.1 and Fabric API 0.116.
	 */
	@Test void fabric1211TemplatesAvoidLaterMinecraftFabricAndNeoForgeApis() throws Exception {
		Path root = Path.of("plugins/generator-1.21.1/fabric-1.21.1");
		List<String> laterApis = List.of("ServerLevelEvents", "END_LEVEL_TICK", "FuelValueEvents", "SpecialModelRenderers",
				"PROVIDES_BANNER_PATTERNS", ".repairable(", ".enchantable(", "Projectile.spawnProjectile", "causeUseVibration",
				"canInteractWithLevel", "TEMPT_RANGE", "LevelBasedPermissionSet", "getRespawnData", "getRespawnConfig",
				"ServerClockManager", "TeleportTransition", "DataComponents.EQUIPPABLE", "addValidBlock(", "FabricPotionBrewingBuilder",
				"neoforge:separate_transforms");
		try (var files = Files.walk(root)) {
			for (Path file : files.filter(f -> f.toString().endsWith(".ftl")).toList()) {
				String source = Files.readString(file);
				for (String api : laterApis) assertFalse(source.contains(api), root.relativize(file) + " uses " + api);
			}
		}
		assertTrue(Files.readString(root.resolve("utils/triggers.java.ftl")).contains("wasExploded(Level world, BlockPos pos, Explosion e)"));
		// Patching CFR-decompiled vanilla text only fails loudly in tests, so the portal logic is an explicit port
		for (String template : List.of("blockportal", "portalshape", "teleporter")) {
			String source = Files.readString(root.resolve("templates/dimension/" + template + ".java.ftl"));
			assertFalse(source.contains("mcc.getMethod") || source.contains("mcc.getClassBody"), template);
		}
		// Fabric registers plain objects, not NeoForge DeferredHolders
		try (var mappings = Files.list(root.resolve("mappings"))) {
			for (Path mapping : mappings.toList())
				assertFalse(Files.readString(mapping).contains(".get()"), mapping.toString());
		}
		// The imported NeoForge item models use the separate_transforms loader for GUI textures, which Fabric cannot load
		for (String model : List.of("item", "tool", "rangeditem", "item_cmodel", "item_cmodel_obj", "item_model_blocking"))
			assertTrue(Files.exists(root.resolve("templates/json/" + model + ".json.ftl")), model);
		assertTrue(Files.readString(root.resolve("item.definition.yaml")).contains("guiTexture]"));
		assertTrue(Files.readString(root.resolve("tool.definition.yaml")).contains("field_exclusions: [guiTexture]"));
		assertTrue(Files.readString(root.resolve("templates/elementinits/itemrenderers.java.ftl")).contains("BuiltinItemRendererRegistry"));
	}

	/** Each of these once compiled but stopped the generated mod's dedicated server from starting on Minecraft 1.21.1. */
	@Test void fabric1211TemplatesKeepTheDedicatedServerStarting() throws Exception {
		Path root = Path.of("plugins/generator-1.21.1/fabric-1.21.1");
		// Every trigger is created in common init, so client-only Fabric API events must stay behind an environment check
		for (String trigger : List.of("entity_spawns", "entity_joins_world", "mod_clientload"))
			assertTrue(Files.readString(root.resolve("triggers/" + trigger + ".java.ftl"))
					.contains("getEnvironmentType() == EnvType.CLIENT"), trigger);
		// 1.21.1 checks bookshelves inside a lambda of EnchantmentMenu.slotsChanged, which a slotsChanged injector never matches
		assertFalse(Files.exists(root.resolve("templates/mixin/enchantmentmenu_mixin.java.ftl")));
		assertTrue(Files.readString(root.resolve("templates/mixin/enchantingtableblock_mixin.java.ftl")).contains("method = \"isValidBookShelf("));
		// Fabric API 0.116 rejects stripping between blocks without the axis property, so the block strips with axes itself
		assertFalse(Files.readString(root.resolve("templates/elementinits/blocks.java.ftl")).contains("StrippableBlockRegistry"));
		String block = Files.readString(root.resolve("templates/block/block.java.ftl"));
		assertTrue(block.contains("ItemInteractionResult useItemOn("));
		// Vanilla 1.21.1 WallBlock has no collision shape for states added by custom properties
		assertTrue(block.contains("<#if data.blockBase?has_content && data.blockBase == \"Wall\">"));
	}

	/** fabric-26.2 inherits these templates from fabric-26.1.2. */
	private static final List<Path> FABRIC_TRACKS = List.of(Path.of("plugins/generator-1.20.1/fabric-1.20.1"),
			Path.of("plugins/generator-1.21.1/fabric-1.21.1"), Path.of("plugins/generator-fabric-26.1.2/fabric-26.1.2"));

	/** Every trigger is created in common init, so a client-only Fabric API event stops a dedicated server from starting. */
	@Test void fabricClientOnlyTriggerEventsStayBehindAnEnvironmentCheckOnEveryTrack() throws Exception {
		for (Path track : FABRIC_TRACKS) {
			try (var triggers = Files.list(track.resolve("triggers"))) {
				for (Path trigger : triggers.toList()) {
					String source = Files.readString(trigger);
					if (source.contains("ClientEntityEvents") || source.contains("ClientLifecycleEvents") || source.contains("ClientTickEvents"))
						assertTrue(source.contains("getEnvironmentType() == EnvType.CLIENT"), trigger.toString());
				}
			}
		}
	}

	/**
	 * Patching CFR-decompiled vanilla source fails loudly only in tests. In the product a pattern that no longer matches
	 * is skipped, so a decompiler change would silently break the generated mod (seen on 26.1.2, whose PortalShape
	 * constructor became private).
	 */
	@Test void fabricTemplatesDoNotPatchDecompiledVanillaSourceOnAnyTrack() throws Exception {
		for (Path track : FABRIC_TRACKS) {
			for (String template : List.of("dimension/blockportal", "dimension/portalshape", "dimension/teleporter",
					"biome/tree_fruits_decorator")) {
				String source = Files.readString(track.resolve("templates/" + template + ".java.ftl"));
				assertFalse(source.contains("mcc.getMethod") || source.contains("mcc.getClassBody") || source.contains("mcc.getCodeFor"),
						template + " in " + track);
			}
		}
		// The 26.1.2 enchanting mixin once copied EnchantmentMenu.slotsChanged by decompiled line numbers
		assertFalse(Files.readString(FABRIC_TRACKS.get(2).resolve("templates/mixin/enchantmentmenu_mixin.java.ftl")).contains("mcc."));
	}

	/** Runtime-only traps of the 1.21.1 port that also apply to Minecraft 1.20.1 and Fabric API 0.92. */
	@Test void fabric1201TemplatesKeepTheDedicatedServerStartingAndPortalsTravelling() throws Exception {
		Path root = FABRIC_TRACKS.get(0);
		// 1.20.1 also checks bookshelves inside a lambda of EnchantmentMenu.slotsChanged
		assertFalse(Files.exists(root.resolve("templates/mixin/enchantmentmenu_mixin.java.ftl")));
		assertTrue(Files.readString(root.resolve("templates/mixin/enchantmenttableblock_mixin.java.ftl"))
				.contains("method = \"isValidBookShelf("));
		// A vanilla 1.20.1 portal block always leads to the Nether, so the generated block teleports by itself
		assertTrue(Files.readString(root.resolve("templates/dimension/blockportal.java.ftl")).contains("FabricDimensions.teleport("));
		// The imported NeoForge item models use the separate_transforms loader for GUI textures, which Fabric cannot load
		for (String model : List.of("item", "tool", "rangeditem", "item_cmodel", "item_cmodel_obj", "item_model_blocking"))
			assertFalse(Files.readString(root.resolve("templates/json/" + model + ".json.ftl")).contains("neoforge:separate_transforms"), model);
		assertTrue(Files.readString(root.resolve("item.definition.yaml")).contains("guiTexture]"));
		assertTrue(Files.readString(root.resolve("tool.definition.yaml")).contains("field_exclusions: [guiTexture]"));
		// The configured tree names the custom decorator types, so an unregistered decorator stops the world from loading
		String biome = Files.readString(root.resolve("biome.definition.yaml"));
		for (String decorator : List.of("tree_fruits_decorator", "tree_leave_decorator", "tree_trunk_decorator", "elementinits/biomedecorators"))
			assertTrue(biome.contains("template: " + (decorator.contains("/") ? decorator : "biome/" + decorator) + ".java.ftl"), decorator);
		// FabricBrewingRecipeRegistry rejects a custom potion that is not registered yet
		String mod = Files.readString(root.resolve("templates/modbase/mod.java.ftl"));
		assertTrue(mod.indexOf("BrewingRecipes.load();") > mod.indexOf("Potions.load();"));
		assertTrue(Files.readString(root.resolve("recipe.definition.yaml")).contains("template: elementinits/brewingrecipes.java.ftl"));
		// The menu state packet is registered in common init, so its server handler must not touch client classes
		String menuState = Files.readString(root.resolve("templates/gui/gui_msg_menustate.java.ftl"));
		String serverHandler = menuState.substring(menuState.indexOf("handleMenuState("), menuState.indexOf("@Environment(EnvType.CLIENT)"));
		assertFalse(serverHandler.contains("Minecraft.getInstance()") || serverHandler.contains("LocalPlayer"));
		// LootParams.Builder.create rejects parameters outside the chosen set when the procedure runs
		assertFalse(Files.readString(root.resolve("procedures/world_loot_table_foreach.java.ftl")).contains("LootContextParamSets.EMPTY"));
		// Fabric API rejects natural spawns in the MISC group, and a #biome tag is not a valid ResourceLocation path
		String livingEntity = Files.readString(root.resolve("templates/livingentity/livingentity.java.ftl"));
		assertTrue(livingEntity.contains("data.mobSpawningType.getUnmappedValue() != \"misc\""));
		assertTrue(livingEntity.contains("BiomeSelectors.tag("));
		// The biomes init casts NoiseGeneratorSettings to the interface its mixin adds; Fabric Loader 0.15 bundles
		// MixinExtras 0.3, which has no @WrapMethod
		assertTrue(biome.contains("template: biome/mixin_noisegeneratorsettings.java.ftl"));
		String noiseMixin = Files.readString(root.resolve("templates/biome/mixin_noisegeneratorsettings.java.ftl"));
		assertTrue(noiseMixin.contains("@ModifyReturnValue(") && !noiseMixin.contains("@WrapMethod("));
		// A flower block reads its suspicious stew effect in its constructor
		assertTrue(mod.indexOf("MobEffects.load();") < mod.indexOf("Blocks.load();"));
		// Minecraft refuses an offset block with a collision shape unless its shape is dynamic
		assertTrue(Files.readString(root.resolve("templates/block/block.java.ftl")).contains("data.offsetType != \"NONE\")"));
		// 1.20.1 has no data-driven paintings or banner patterns, so the vanilla tags naming them would fail to load
		assertFalse(Files.readString(root.resolve("painting.definition.yaml")).contains("painting_variant/"));
		assertFalse(Files.readString(root.resolve("bannerpattern.definition.yaml")).contains("/banner_pattern/"));
		assertTrue(mod.contains("Paintings.load();") && mod.contains("BannerPatterns.load();"));
		// 1.20.1 reads the bounds of a uniform int provider from a value object
		assertTrue(Files.readString(root.resolveSibling("datapack-1.20.1").resolve("templates/dimension/dimension_type.json.ftl"))
				.contains("\"value\": {"));
		// The block loot table comes from neoforge-1.20.1: a 1.21 item predicate fails to parse or matches every tool
		String blockLoot = Files.readString(root.resolveSibling("neoforge-1.20.1").resolve("templates/json/block_loot_table.json.ftl"));
		assertTrue(blockLoot.contains("\"items\": [ \"minecraft:shears\" ]"));
		assertFalse(blockLoot.contains("\"minecraft:enchantments\""));
		// Tags and recipes name sign wall variants and armor pieces as they are registered
		assertTrue(Files.readString(root.resolve("utils/mcitems_json.ftl")).contains("<#return \"${modid}:\" + handleExtension(mappedBlock, customelement)>"));
		// blocksitems has no mapping for custom elements, so a custom block in a tree or ore would be named CUSTOM:...
		String mcitems = Files.readString(root.resolve("utils/mcitems.ftl"));
		String blockStateJson = mcitems.substring(mcitems.indexOf("<#function mappedMCItemToBlockStateJSON"));
		assertTrue(blockStateJson.substring(0, blockStateJson.indexOf("</#function>")).contains("startsWith(\"CUSTOM:\")"));
	}

	@Test void fabric2612TemplatesKeepTheDedicatedServerStarting() throws Exception {
		Path root = FABRIC_TRACKS.get(2);
		// Fabric API rejects natural spawns in the MISC group
		assertTrue(Files.readString(root.resolve("templates/livingentity/livingentity.java.ftl"))
				.contains("<#if data.mobSpawningType.getUnmappedValue() != \"misc\">"));
		// sub_blocks only exists inside the chunk loop, so the chunked load() must list every block
		String blocks = Files.readString(root.resolve("templates/elementinits/blocks.java.ftl"));
		assertFalse(blocks.substring(blocks.lastIndexOf("<#if has_chunks>")).contains("sub_blocks"));
	}

	/**
	 * Minecraft before 26.1 draws every block and fluid without a registered layer as solid, so transparent pixels turn
	 * black. Fabric 1.21.1 lost its registrations when its templates came from a 26.x generator (2026-12-09 trial).
	 */
	@Test void fabric1201And1211RegisterTheRenderLayersOfTransparentBlocksAndFluids() throws Exception {
		Path fabric1201 = FABRIC_TRACKS.get(0);
		Path fabric1211 = FABRIC_TRACKS.get(1);
		for (Path track : List.of(fabric1201, fabric1211)) {
			String client = Files.readString(track.resolve("templates/modbase/mod_client.java.ftl"));
			assertTrue(client.contains(">${JavaModName}Blocks.clientLoad();</#if>"), track.toString());
			assertTrue(Files.readString(track.resolve("templates/elementinits/blocks.java.ftl"))
					.contains("_PORTAL, RenderType.translucent());"), track.toString());
			assertTrue(Files.readString(track.resolve("templates/elementinits/fluids.java.ftl"))
					.contains("BlockRenderLayerMap.INSTANCE.putFluids(RenderType.translucent(), "), track.toString());
			// The templates use the transparency type, so the block editor has to offer it
			assertFalse(Files.readString(track.resolve("block.definition.yaml")).contains("transparencyType"), track.toString());
		}

		String blocks = Files.readString(fabric1211.resolve("templates/elementinits/blocks.java.ftl"));
		assertTrue(blocks.contains("BlockRenderLayerMap.INSTANCE.putBlock(${block.getModElement().getRegistryNameUpper()}, "
				+ "RenderType.${renderLayer(block)}());"));
		for (var layer : Map.of("cutout", "cutout", "cutout_mipped", "cutoutMipped", "translucent", "translucent").entrySet())
			assertTrue(blocks.contains("block.getRenderType() == \"" + layer.getKey() + "\"><#return \"" + layer.getValue() + "\">"),
					layer.getKey());
		// Any workspace with blocks, not only one with tinted blocks, has to reach the registrations
		assertTrue(Files.readString(fabric1211.resolve("templates/modbase/mod_client.java.ftl"))
				.contains("<#if types[\"base_blocks\"]?has_content>${JavaModName}Blocks.clientLoad();</#if>"));

		assertTrue(Files.readString(fabric1201.resolve("templates/elementinits/blocks.java.ftl")).contains("Block.clientInit();"));
		assertTrue(Files.readString(fabric1201.resolve("templates/plant/plant.java.ftl")).contains("RenderType.cutoutMipped());"));
		String block = Files.readString(fabric1201.resolve("templates/block/block.java.ftl"));
		for (String layer : List.of("cutout", "cutoutMipped", "translucent"))
			assertTrue(block.contains("RenderType." + layer + "());"), layer);
	}

	/** From 26.1 on Minecraft picks the layer from the sprite's transparency, and Fabric API has no BlockRenderLayerMap. */
	@Test void laterFabricTracksLeaveRenderLayersToMinecraft() throws Exception {
		for (Path track : List.of(FABRIC_TRACKS.get(2), Path.of("plugins/generator-fabric-26.2/fabric-26.2"),
				Path.of("plugins/generator-fabric-26.3/fabric-26.3"))) {
			try (var files = Files.walk(track)) {
				for (Path file : files.filter(f -> f.toString().endsWith(".ftl")).toList())
					assertFalse(Files.readString(file).contains("BlockRenderLayerMap"), file.toString());
			}
		}
	}

	/** NeoForge before 26.1 reads the layer from the block model instead. */
	@Test void neoforge1201And1211BlockModelsDeclareTheirRenderType() throws Exception {
		for (Path track : List.of(Path.of("plugins/generator-1.20.1/neoforge-1.20.1"),
				Path.of("plugins/generator-1.21.1/neoforge-1.21.1"))) {
			for (String model : List.of("block", "block_all_fixed", "block_cmodel", "block_cmodel_obj", "block_grass_model",
					"block_model_tb", "block_model_tbs", "plant_double_bottom", "dimension_portal_ew", "dimension_portal_ns"))
				assertTrue(Files.readString(track.resolve("templates/json/" + model + ".json.ftl")).contains("\"render_type\":"),
						model + " in " + track);
			assertTrue(Files.readString(track.resolve("templates/elementinits/fluids.java.ftl"))
					.contains("ItemBlockRenderTypes.setRenderLayer("), track.toString());
		}
	}

	@Test void fabric1211ServerPlayerMixinTargetsTheBooleanDropSignature() throws Exception {
		Path template = Path.of("plugins/generator-1.21.1/fabric-1.21.1/templates/mixin/serverplayer_mixin.java.ftl");
		String source = Files.readString(template);
		assertTrue(source.contains("method = \"drop(Z)Z\""), template.toString());
		assertFalse(source.contains("method = \"drop(Z)V\""), template.toString());
	}

	@Test void fabric1211CommandsMixinTargetsTheVoidPerformCommandSignature() throws Exception {
		Path template = Path.of("plugins/generator-1.21.1/fabric-1.21.1/templates/mixin/commands_mixin.java.ftl");
		String source = Files.readString(template);
		assertTrue(source.contains("performCommand(Lcom/mojang/brigadier/ParseResults;Ljava/lang/String;)V"),
				template.toString());
		assertTrue(source.contains("CallbackInfo ci"), template.toString());
		assertTrue(source.contains("ci.cancel();"), template.toString());
		assertFalse(source.contains("CallbackInfoReturnable<Integer>"), template.toString());
		assertFalse(source.contains("Ljava/lang/String;)I"), template.toString());
	}

	@Test void fabric1211RepairItemRecipeMixinMatchesTheProviderAwareAssembleSignature() throws Exception {
		Path template = Path.of(
				"plugins/generator-1.21.1/fabric-1.21.1/templates/mixin/repairitemrecipemixin.java.ftl");
		String source = Files.readString(template);
		assertTrue(source.contains("CraftingInput;Lnet/minecraft/core/HolderLookup$Provider;)"), template.toString());
		assertTrue(source.contains("HolderLookup.Provider registryAccess"), template.toString());
		assertTrue(source.contains("cancellable = true"), template.toString());
	}

	/**
	 * Minecraft before 1.21.2 reads worn armor from textures/models/armor. The templates of both tracks came from a later
	 * generator whose textures/entity/equipment folder these versions never look in, so worn armor had no texture.
	 */
	@Test void fabric1201And1211KeepArmorTexturesWhereMinecraftReadsThem() throws Exception {
		Path fabric1201 = FABRIC_TRACKS.get(0);
		Path fabric1211 = FABRIC_TRACKS.get(1);
		for (Path track : List.of(fabric1201, fabric1211)) {
			String yaml = Files.readString(track.resolve("generator.yaml"));
			assertTrue(yaml.contains("\narmor_textures_dir: \"@MODASSETSROOT/textures/models/armor\""), track.toString());
			// ArmorTextureFolderMigration moves the textures of workspaces made before the fix out of this folder
			assertTrue(yaml.contains("\nlegacy_armor_textures_dir: \"@MODASSETSROOT/textures/entity/equipment/humanoid\""),
					track.toString());
			assertFalse(Files.readString(track.resolve("workspacebase/build.gradle")).contains("equipment"), track.toString());
		}
		// 1.20.1 looks up a bare material name in the minecraft namespace; Fabric API resolves a namespaced one
		assertTrue(Files.readString(fabric1201.resolve("templates/armor.java.ftl"))
				.contains("return \"${modid}:${data.armorTextureFile}\";"));
		assertTrue(Files.readString(fabric1211.resolve("templates/armor/armor.java.ftl")).contains(
				"new ArmorMaterial.Layer(ResourceLocation.fromNamespaceAndPath(${JavaModName}.MODID, \"${data.armorTextureFile}\"))"));

		for (Path track : List.of(FABRIC_TRACKS.get(2), Path.of("plugins/generator-fabric-26.2/fabric-26.2"),
				Path.of("plugins/generator-fabric-26.3/fabric-26.3"))) {
			String yaml = Files.readString(track.resolve("generator.yaml"));
			assertTrue(yaml.contains("\narmor_textures_dir: \"@MODASSETSROOT/textures/entity/equipment/humanoid\""), track.toString());
			assertFalse(yaml.contains("legacy_armor_textures_dir"), track.toString());
		}
	}

	/** The keys Minecraft builds itself: a block item uses its block's key, a game rule uses its id without the mod id. */
	@Test void fabric1201And1211LanguageKeysMatchTheOnesMinecraftLooksUp() throws Exception {
		// The id each track's template registers the rule under, as the language key names it
		var ruleIds = Map.of(FABRIC_TRACKS.get(0), Map.entry("${gamerule.getModElement().getRegistryName()}", "@registryname"),
				FABRIC_TRACKS.get(1), Map.entry("${StringUtils.lowercaseFirstLetter(gamerule.getModElement().getName())}", "@lc1_name"));
		for (var track : ruleIds.entrySet()) {
			String plant = Files.readString(track.getKey().resolve("plant.definition.yaml"));
			assertTrue(plant.matches("(?s).*- key: block\\.@modid\\.@registryname\\R    mapto: name\\R.*"), track.getKey().toString());
			assertFalse(plant.contains("key: item."), track.getKey().toString());

			String id = track.getValue().getValue();
			String rule = Files.readString(track.getKey().resolve("gamerule.definition.yaml"));
			assertTrue(rule.matches("(?s).*- key: gamerule\\." + id + "\\R    mapto: displayName\\R.*"), track.getKey().toString());
			assertTrue(rule.matches("(?s).*- key: gamerule\\." + id + "\\.description\\R    mapto: description\\R?.*"),
					track.getKey().toString());
			String template = Files.readString(track.getKey().resolve("templates/elementinits/gamerules.java.ftl"));
			assertTrue(template.contains("GameRuleRegistry.register(\"" + track.getValue().getKey() + "\","), track.getKey().toString());
		}
	}

	/** The block templates of both tracks register every tint, so the block editor has to offer the choice. */
	@Test void fabric1201And1211OfferBlockTints() throws Exception {
		for (Path track : FABRIC_TRACKS.subList(0, 2)) {
			String definition = Files.readString(track.resolve("block.definition.yaml"));
			String exclusions = definition.substring(definition.indexOf("\nfield_exclusions: ["));
			assertFalse(exclusions.substring(0, exclusions.indexOf(']')).contains("tintType"), track.toString());
			String template = Files.readString(track.resolve("templates/block/block.java.ftl"));
			for (String tint : List.of("Grass", "Foliage", "Birch foliage", "Spruce foliage", "Default foliage", "Water", "Sky", "Fog"))
				assertTrue(template.contains("data.tintType == \"" + tint + "\""), tint + " in " + track);
		}
	}

	/** A tint without its own branch falls into the last one, water fog. Fabric 1.21.1 plants tint no item. */
	@Test void fabric1201And1211PlantsHandleTheFixedFoliageTints() throws Exception {
		String plant1201 = Files.readString(FABRIC_TRACKS.get(0).resolve("templates/plant/plant.java.ftl"));
		String plant1211 = Files.readString(FABRIC_TRACKS.get(1).resolve("templates/plant/plant.java.ftl"));
		int item = plant1201.indexOf("data.isItemTinted");
		for (String tint : List.of("Default foliage", "Birch foliage", "Spruce foliage"))
			for (String colors : List.of(plant1201.substring(0, item), plant1201.substring(item), plant1211))
				assertTrue(colors.contains("data.tintType == \"" + tint + "\""), tint);
	}

	/** The server asks the armor for its sound whenever it is put on, and cannot play null. */
	@Test void fabric1201ArmorWithoutAnEquipSoundReturnsTheSilentSound() throws Exception {
		String armor = Files.readString(FABRIC_TRACKS.get(0).resolve("templates/armor.java.ftl"));
		String equipSound = armor.substring(armor.indexOf("getEquipSound()"), armor.indexOf("getRepairIngredient()"));
		assertTrue(equipSound.contains("return SoundEvents.EMPTY;"), equipSound);
		assertFalse(equipSound.contains("return null"), equipSound);
	}

	/** The model Fabric API hands to an armor renderer is the wearer's own, which covers the whole body. */
	@Test void fabric1211ArmorWithoutACustomModelRendersTheVanillaArmorModel() throws Exception {
		String armor = Files.readString(FABRIC_TRACKS.get(1).resolve("templates/armor/armor_client.java.ftl"));
		for (String part : List.of("helmet", "body", "leggings", "boots"))
			assertTrue(armor.matches("(?s).*<#if " + part + "CustomModel>\\R(?:(?!</#if>\\R\\t{4}}).)*"
					+ "<#else>\\R\\t+armorModel = vanillaArmorModel\\(slot\\);\\R.*"), part);
		assertFalse(armor.contains("model = contextModel"));
		assertTrue(armor.contains("slot == EquipmentSlot.LEGS ? ModelLayers.PLAYER_INNER_ARMOR : ModelLayers.PLAYER_OUTER_ARMOR"));
		assertTrue(armor.contains("model.setAllVisible(false);"));
	}

	@Test void maintenance1201OverridesModernDatapackPathsAndFormat() throws Exception {
		for (Path generator : List.of(
				Path.of("plugins/generator-1.20.1/fabric-1.20.1"),
				Path.of("plugins/generator-1.20.1/neoforge-1.20.1"))) {
			String generatorYaml = Files.readString(generator.resolve("generator.yaml"));
			assertTrue(generatorYaml.contains("structures_dir: \"@MODDATAROOT/structures\""));
			assertFalse(generatorYaml.contains("structures_dir: \"@MODDATAROOT/structure\""));
			assertTrue(Files.readString(generator.resolve("templates/pack.mcmeta.ftl"))
					.contains("\"pack_format\": 15"), generator.toString());
			assertTrue(Files.readString(generator.resolve("recipe.definition.yaml")).contains("/recipes/"));
			assertTrue(Files.readString(generator.resolve("loottable.definition.yaml")).contains("/loot_tables/"));
			assertTrue(Files.readString(generator.resolve("achievement.definition.yaml")).contains("/advancements/"));
			assertTrue(Files.readString(generator.resolve("function.definition.yaml")).contains("/functions/"));
			try (var definitions = Files.list(generator)) {
				for (Path definition : definitions.filter(path -> path.getFileName().toString().endsWith(".definition.yaml")).toList()) {
					assertFalse(Files.readString(definition).matches(
							"(?s).*@MODDATAROOT/(loot_table|recipe|advancement|function|structure|predicate|item_modifier)/.*"),
							definition + " writes to a 1.21 data folder that Minecraft 1.20.1 does not read");
				}
			}
		}
	}

	@Test void itemModelBooleanPredicatesCompareAgainstTheRequestedValue() throws Exception {
		for (Path template : List.of(
				Path.of("plugins/generator-fabric-26.1.2/fabric-26.1.2/templates/item/overrides_model.java.ftl"),
				fabric262Template("templates/item/overrides_model.java.ftl"),
				Path.of("plugins/generator-26.1.x/neoforge-26.1.2/templates/item/overrides_model.java.ftl"),
				neoforge262Template("templates/item/overrides_model.java.ftl"))) {
			String source = Files.readString(template);
			assertTrue(source.contains("property.get(itemStack, level, entity, seed, displayContext) == value"),
					template.toString());
			assertFalse(source.contains("|| !value"), template.toString());
		}
	}

	@Test void fabricDoesNotSilentlyMapUnsupportedNeoForgeAttributesToArmor() throws Exception {
		for (Path mapping : List.of(
				Path.of("plugins/generator-fabric-26.1.2/fabric-26.1.2/mappings/attributes.yaml"),
				Path.of("plugins/generator-fabric-26.2/fabric-26.2/mappings/attributes.yaml"))) {
			String source = Files.readString(mapping);
			assertTrue(source.contains("_unsupported:"), mapping.toString());
			assertTrue(source.contains("- SWIM_SPEED"), mapping.toString());
			assertTrue(source.contains("- NAMETAG_RENDER_DISTANCE"), mapping.toString());
			assertFalse(source.contains("Attributes.ARMOR"), mapping.toString());
		}
	}

	@Test void minecraft262MapsEveryLegacyDyedBundleToTheConsolidatedBundleCollection() throws Exception {
		var colors = List.of("WHITE:white", "ORANGE:orange", "MAGENTA:magenta", "LIGHT_BLUE:lightBlue",
				"YELLOW:yellow", "LIME:lime", "PINK:pink", "GRAY:gray", "LIGHT_GRAY:lightGray", "CYAN:cyan",
				"PURPLE:purple", "BLUE:blue", "BROWN:brown", "GREEN:green", "RED:red", "BLACK:black");
		for (Path mapping : List.of(
				Path.of("plugins/generator-fabric-26.2/fabric-26.2/mappings/blocksitems.yaml"),
				Path.of("plugins/generator-26.2/neoforge-26.2/mappings/blocksitems.yaml"))) {
			String source = Files.readString(mapping);
			for (String color : colors) {
				String[] parts = color.split(":", 2);
				assertTrue(source.contains("Items." + parts[0] + "_BUNDLE:"),
						mapping + " is missing the legacy " + parts[0] + " bundle key");
				assertTrue(source.contains("Items.DYED_BUNDLE." + parts[1] + "()"),
						mapping + " does not map " + parts[0] + " bundle to the 26.2 collection accessor");
			}
		}
	}

	@Test void workspaceGeneratorsShareGradle97ExceptMaintenance1201() throws Exception {
		String wrappers = Files.readString(Path.of(
				"plugins/generator-1.21.1/fabric-1.21.1/workspacebase/gradle/wrapper/gradle-wrapper.properties"))
				+ Files.readString(Path.of(
				"plugins/generator-1.21.1/neoforge-1.21.1/workspacebase/gradle/wrapper/gradle-wrapper.properties"))
				+ Files.readString(Path.of(
				"plugins/generator-26.1.x/neoforge-26.1.2/workspacebase/gradle/wrapper/gradle-wrapper.properties"))
				+ Files.readString(Path.of(
				"plugins/generator-fabric-26.1.2/fabric-26.1.2/workspacebase/gradle/wrapper/gradle-wrapper.properties"));
		assertTrue(wrappers.contains("gradle-9.7.0-bin.zip"));
		assertFalse(wrappers.contains("gradle-9.6.1-bin.zip"));
		assertTrue(Files.readString(Path.of(
						"plugins/generator-1.20.1/fabric-1.20.1/workspacebase/gradle/wrapper/gradle-wrapper.properties"))
				.contains("gradle-8.8-bin.zip"));
	}

	@Test void workspaceGeneratorsAllowReliableDistributionDownloads() throws Exception {
		try (var paths = Files.walk(Path.of("plugins"))) {
			List<Path> wrappers = paths.filter(path -> path.getFileName().toString().equals("gradle-wrapper.properties"))
					.filter(path -> path.toString().contains("workspacebase")).toList();
			assertFalse(wrappers.isEmpty(), "No workspace generator Gradle wrappers were found");
			for (Path wrapper : wrappers) {
				assertTrue(Files.readString(wrapper).contains("networkTimeout=60000"), wrapper.toString());
			}
		}
	}

	@Test void fabricAlwaysGeneratesMixinAndEventInfrastructure() throws Exception {
		for (Path yaml : List.of(
				Path.of("plugins/generator-1.20.1/fabric-1.20.1/generator.yaml"),
				Path.of("plugins/generator-1.21.1/fabric-1.21.1/generator.yaml"),
				Path.of("plugins/generator-fabric-26.1.2/fabric-26.1.2/generator.yaml"),
				Path.of("plugins/generator-fabric-26.2/fabric-26.2/generator.yaml"))) {
			String text = Files.readString(yaml);
			String infrastructure = text.substring(text.indexOf("# Mixins"), text.indexOf("java_models:"));
			assertFalse(infrastructure.contains("condition:"), yaml.toString());
			for (String required : List.of("LivingEntityMixin.java", "PlayerMixin.java", "ItemStackMixin.java",
					"BlockItemMixin.java", "BoneMealItemMixin.java", "CommandsMixin.java", "ExperienceOrbMixin.java",
					"LivingEntityEvents.java", "PlayerEvents.java", "BlockEvents.java", "ItemEvents.java",
					"MiscEvents.java"))
				assertTrue(infrastructure.contains(required), yaml + " does not generate " + required);
		}
	}

	@Test void neoforgeAlwaysProvidesNetworkingUsedByProcedureTriggers() throws Exception {
		Path maintenance = Path.of("plugins/generator-1.20.1/neoforge-1.20.1/templates/modbase/mod.java.ftl");
		String maintenanceText = Files.readString(maintenance);
		assertTrue(maintenanceText.contains("SimpleChannel PACKET_HANDLER"), maintenance.toString());
		assertTrue(maintenanceText.contains("void addNetworkMessage("), maintenance.toString());

		for (Path template : List.of(
				Path.of("plugins/generator-1.21.1/neoforge-1.21.1/templates/modbase/mod.java.ftl"),
				Path.of("plugins/generator-26.1.x/neoforge-26.1.2/templates/modbase/mod.java.ftl"),
				neoforge262Template("templates/modbase/mod.java.ftl"))) {
			String text = Files.readString(template);
			assertFalse(text.contains("<#if w.hasElementsOfType(\"gui\") || w.hasElementsOfType(\"keybind\")"
					+ " || w.hasVariables()>"), template.toString());
			assertTrue(text.contains("modEventBus.addListener(this::registerNetworking);"), template.toString());
			assertTrue(text.contains("void addNetworkMessage("), template.toString());
		}
	}

	@Test void modernNeoforgeOnlyRegistersMainClassWhenGeneratedEventHandlersExist() throws Exception {
		for (Path template : List.of(
				Path.of("plugins/generator-1.21.1/neoforge-1.21.1/templates/modbase/mod.java.ftl"),
				Path.of("plugins/generator-26.1.x/neoforge-26.1.2/templates/modbase/mod.java.ftl"),
				neoforge262Template("templates/modbase/mod.java.ftl"))) {
			String text = Files.readString(template);
			int registration = text.indexOf("NeoForge.EVENT_BUS.register(this);");
			assertTrue(registration >= 0, template + " is missing main event-bus registration");
			int procedureGuard = text.lastIndexOf("<#if w.hasElementsOfType(\"procedure\")>", registration);
			int guardEnd = text.indexOf("</#if>", registration);
			assertTrue(procedureGuard >= 0 && guardEnd > registration,
					template + " must not register an event-listener-free main class");
		}
	}

	@Test void allEightJavaTracksExposeStableNativeHookUserCodeBlocks() throws Exception {
		for (Path template : List.of(
				Path.of("plugins/generator-1.20.1/fabric-1.20.1/templates/modbase/mod.java.ftl"),
				Path.of("plugins/generator-1.20.1/neoforge-1.20.1/templates/modbase/mod.java.ftl"),
				Path.of("plugins/generator-1.21.1/fabric-1.21.1/templates/modbase/mod.java.ftl"),
				Path.of("plugins/generator-1.21.1/neoforge-1.21.1/templates/modbase/mod.java.ftl"),
				Path.of("plugins/generator-fabric-26.1.2/fabric-26.1.2/templates/modbase/mod.java.ftl"),
				Path.of("plugins/generator-26.1.x/neoforge-26.1.2/templates/modbase/mod.java.ftl"),
				fabric262Template("templates/modbase/mod.java.ftl"),
				neoforge262Template("templates/modbase/mod.java.ftl"))) {
			String text = Files.readString(template);
			for (String block : List.of("mod constructor", "mod init", "mod methods")) {
				assertTrue(text.contains("// Start of user code block " + block), template + " missing " + block);
				assertTrue(text.contains("// End of user code block " + block), template + " missing " + block);
			}
		}
	}

	@Test void minecraft262GeneratorsInheritUnchangedFilesFromTheir261Baseline() throws Exception {
		assertInheritsBaseline(FABRIC_262, FABRIC_261, "fabric-26.1.2", "generator-fabric-26.1.2");
		assertInheritsBaseline(NEOFORGE_262, NEOFORGE_261, "neoforge-26.1.2", "generator-26.1.x");
	}

	private static final Path FABRIC_262 = Path.of("plugins/generator-fabric-26.2/fabric-26.2");
	private static final Path FABRIC_261 = Path.of("plugins/generator-fabric-26.1.2/fabric-26.1.2");
	private static final Path NEOFORGE_262 = Path.of("plugins/generator-26.2/neoforge-26.2");
	private static final Path NEOFORGE_261 = Path.of("plugins/generator-26.1.x/neoforge-26.1.2");

	/** Folders resolved through generator imports. Mappings merge key by key, so each track keeps its own copy. */
	private static final List<String> IMPORTED_FOLDERS = List.of("templates", "procedures", "triggers", "aitasks",
			"cmdargs", "utils", "features");

	private static Path fabric262Template(String relative) {
		return ownOrBaseline(FABRIC_262, FABRIC_261, relative);
	}

	private static Path neoforge262Template(String relative) {
		return ownOrBaseline(NEOFORGE_262, NEOFORGE_261, relative);
	}

	/** Mirrors generator import order: a file in the 26.2 folder wins, otherwise the 26.1.2 baseline is used. */
	private static Path ownOrBaseline(Path generator, Path baseline, String relative) {
		Path own = generator.resolve(relative);
		return Files.isRegularFile(own) ? own : baseline.resolve(relative);
	}

	private static void assertInheritsBaseline(Path generator, Path baseline, String baselineGenerator,
			String baselinePlugin) throws Exception {
		String yaml = Files.readString(generator.resolve("generator.yaml")).replace("\r\n", "\n");
		assertTrue(yaml.contains("import:\n  - " + baselineGenerator + ":\n    exclude:\n      - mappings\n"),
				generator + " must import " + baselineGenerator + " first and keep its own mappings");
		assertTrue(Files.readString(generator.getParent().resolve("plugin.json"))
				.contains("\"" + baselinePlugin + "\""), generator + " must declare its baseline plugin dependency");
		for (String folder : IMPORTED_FOLDERS) {
			Path root = generator.resolve(folder);
			if (!Files.isDirectory(root))
				continue;
			try (var paths = Files.walk(root)) {
				for (Path own : paths.filter(Files::isRegularFile).toList()) {
					Path inherited = baseline.resolve(generator.relativize(own));
					assertFalse(Files.isRegularFile(inherited) && Files.mismatch(own, inherited) == -1,
							own + " duplicates the imported baseline file and should be removed");
				}
			}
		}
	}

	@Test void resourcePackClientEmitsTheReadinessMarker() throws Exception {
		Path loader = Path.of("plugins/generator-1.21.1/resourcepack-1.21.1/workspacebase/packloader/src/main/java/"
				+ "net/mcreator/packloader/PackLoaderMod.java");
		assertTrue(Files.readString(loader).contains("COPPERBENCH_RESOURCE_PACK_READY"));
	}

}
