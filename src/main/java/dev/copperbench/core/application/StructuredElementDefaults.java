package dev.copperbench.core.application;

import com.google.gson.JsonObject;
import net.mcreator.element.GeneratableElement;
import net.mcreator.element.parts.*;
import net.mcreator.element.parts.procedure.LogicProcedure;
import net.mcreator.element.parts.procedure.StringListProcedure;
import net.mcreator.element.types.Armor;
import net.mcreator.element.types.Item;
import net.mcreator.element.types.Block;
import net.mcreator.element.types.Recipe;
import net.mcreator.element.types.Tool;
import net.mcreator.element.types.LivingEntity;
import net.mcreator.element.types.SpecialEntity;
import net.mcreator.element.types.interfaces.LimitedOptions;
import net.mcreator.workspace.Workspace;
import net.mcreator.workspace.elements.ModElement;
import java.lang.reflect.Modifier;
import java.util.List;

/** Pure construction defaults shared by discovery and the persisted definition adapter. */
public final class StructuredElementDefaults {
    /** Use duration in ticks that the desktop Item editor sets when "is food" is ticked on a new item. */
    public static final int FOOD_USE_DURATION = 32;

    private StructuredElementDefaults() {}

    public static Block block(ModElement element, Workspace workspace, String displayName) {
        Block block = new Block(element);
        block.name = displayName;
        block.customModelName = "Normal";
        block.renderType = 10;
        block.texture = new TextureHolder(workspace, "minecraft:stone");
        block.transparencyType = "SOLID";
        block.colorOnMap = new MapColor(workspace, "DEFAULT");
        block.noteBlockInstrument = new NoteBlockInstrument(workspace, "harp");
        block.aiPathNodeType = new AIPathNodeType(workspace, "DEFAULT");
        block.soundOnStep = new StepSound(workspace, "STONE");
        block.luminance = new net.mcreator.element.parts.procedure.NumberProcedure(null, 0);
        block.inventoryStackSize = 99;
        block.frequencyPerChunks = 10;
        block.frequencyOnChunk = 16;
        block.maxGenerateHeight = 64;
        // Match the block editor: drop the block itself once. The int field otherwise stays 0, which generates
        // a loot table that drops air.
        block.dropAmount = 1;
        block.customDrop = new MItemBlock(workspace, "");
        return block;
    }

    public static Item item(ModElement element, Workspace workspace, String displayName) {
        Item item = new Item(element);
        item.name = displayName;
        item.customModelName = "Normal";
        item.stackSize = 64;
        item.toolType = 1;
        item.animation = new ItemUseAnimation(workspace, "eat");
        item.texture = new TextureHolder(workspace, "minecraft:barrier");
        fillStrings(item);
        return item;
    }

    /**
     * Applies the Item editor's food default after structured values were written to {@code item}: when food is
     * switched on (on creation, or by an update of an item that was not food) and the request supplies no
     * {@code useDuration}, the item gets {@link #FOOD_USE_DURATION}. A stored 0 would generate food that is eaten
     * instantly. An explicit {@code useDuration}, including 0, is kept, and existing food items are left alone.
     *
     * @param item       the definition after the request's values were applied
     * @param wasFood    whether the definition was food before the request's values were applied
     * @param values     the request's values with {@code fields} aliases merged to the top level
     */
    public static void applyFoodDefaults(Item item, boolean wasFood, JsonObject values) {
        if (item.isFood && !wasFood && !values.has("useDuration")) item.useDuration = FOOD_USE_DURATION;
    }

    public static Recipe recipe(ModElement element, Workspace workspace, String name) {
        Recipe recipe = new Recipe(element);
        recipe.name = name;
        recipe.recipeType = "Crafting";
        recipe.recipeSlots = new MItemBlock[9];
        for (int index = 0; index < recipe.recipeSlots.length; index++)
            recipe.recipeSlots[index] = new MItemBlock(workspace, "");
        recipe.recipeReturnStack = new MItemBlock(workspace, "");
        fillStrings(recipe);
        return recipe;
    }

    public static GeneratableElement forType(String type, ModElement element, Workspace workspace, String name) {
        return switch (type) {
            case "item" -> item(element, workspace, name);
            case "recipe" -> recipe(element, workspace, name);
            case "tool" -> tool(element, workspace, name);
            case "armor" -> armor(element, workspace, name);
            case "livingentity" -> livingEntity(element, workspace, name);
            case "specialentity" -> specialEntity(element, workspace, name);
            default -> throw new IllegalArgumentException("No structured creation defaults for " + type);
        };
    }

    private static Tool tool(ModElement element, Workspace workspace, String name) {
        Tool tool = new Tool(element);
        tool.name = name;
        tool.toolType = "Pickaxe";
        tool.customModelName = "Normal";
        tool.texture = new TextureHolder(workspace, "minecraft:iron_pickaxe");
        tool.efficiency = 4;
        tool.enchantability = 2;
        tool.damageVsEntity = 4;
        tool.usageCount = 100;
        fillStrings(tool);
        return tool;
    }

    /**
     * What the desktop armor editor starts with: a full set in the combat tab with its durability, protection and
     * model part defaults. That editor also makes the user pick the textures. The four item textures fall back to
     * vanilla iron armor, as the tool texture does; the worn texture has no such fallback and stays empty.
     */
    private static Armor armor(ModElement element, Workspace workspace, String name) {
        Armor armor = new Armor(element);
        armor.enableHelmet = armor.enableBody = armor.enableLeggings = armor.enableBoots = true;
        armor.textureHelmet = new TextureHolder(workspace, "minecraft:iron_helmet");
        armor.textureBody = new TextureHolder(workspace, "minecraft:iron_chestplate");
        armor.textureLeggings = new TextureHolder(workspace, "minecraft:iron_leggings");
        armor.textureBoots = new TextureHolder(workspace, "minecraft:iron_boots");
        if (!name.isBlank()) {
            armor.helmetName = name + " Helmet";
            armor.bodyName = name + " Chestplate";
            armor.leggingsName = name + " Leggings";
            armor.bootsName = name + " Boots";
        }
        armor.creativeTabs.add(new TabEntry(workspace, "COMBAT"));
        armor.maxDamage = 15;
        armor.damageValueHelmet = 2;
        armor.damageValueBody = 6;
        armor.damageValueLeggings = 5;
        armor.damageValueBoots = 2;
        armor.enchantability = 9;
        armor.equipSound = new Sound(workspace, "");
        // The editor reads these without a null check when it opens the element.
        armor.helmetSpecialInformation = new StringListProcedure(null, List.of());
        armor.bodySpecialInformation = new StringListProcedure(null, List.of());
        armor.leggingsSpecialInformation = new StringListProcedure(null, List.of());
        armor.bootsSpecialInformation = new StringListProcedure(null, List.of());
        armor.helmetGlowCondition = new LogicProcedure(null, false);
        armor.bodyGlowCondition = new LogicProcedure(null, false);
        armor.leggingsGlowCondition = new LogicProcedure(null, false);
        armor.bootsGlowCondition = new LogicProcedure(null, false);
        armor.helmetPiglinNeutral = new LogicProcedure(null, false);
        armor.bodyPiglinNeutral = new LogicProcedure(null, false);
        armor.leggingsPiglinNeutral = new LogicProcedure(null, false);
        armor.bootsPiglinNeutral = new LogicProcedure(null, false);
        armor.helmetModelPart = "Helmet";
        armor.bodyModelPart = "Body";
        armor.armsModelPartL = "Arms L";
        armor.armsModelPartR = "Arms R";
        armor.leggingsModelPartL = "Leggings L";
        armor.leggingsModelPartR = "Leggings R";
        armor.bootsModelPartL = "Boots L";
        armor.bootsModelPartR = "Boots R";
        armor.helmetModelTexture = armor.bodyModelTexture = armor.leggingsModelTexture = armor.bootsModelTexture
                = "From armor";
        fillStrings(armor);
        return armor;
    }

    private static LivingEntity livingEntity(ModElement element, Workspace workspace, String name) {
        LivingEntity entity = new LivingEntity(element);
        entity.mobName = name;
        entity.mobModelName = "Biped";
        entity.mobBehaviourType = "Creature";
        entity.modelWidth = 0.6;
        entity.modelHeight = 1.8;
        entity.health = 10;
        entity.movementSpeed = 0.3;
        entity.mobSpawningType = new MobSpawnType(workspace, "creature");
        entity.hasSpawnEgg = true;
        entity.spawnEggBaseColor = new java.awt.Color(0xc47c32);
        entity.spawnEggDotColor = new java.awt.Color(0x67492c);
        entity.spawningProbability = 20;
        entity.minNumberOfMobsPerGroup = 4;
        entity.maxNumberOfMobsPerGroup = 4;
        entity.equipmentMainHand = new MItemBlock(workspace, "");
        entity.equipmentOffHand = new MItemBlock(workspace, "");
        entity.equipmentHelmet = new MItemBlock(workspace, "");
        entity.equipmentBody = new MItemBlock(workspace, "");
        entity.equipmentLeggings = new MItemBlock(workspace, "");
        entity.equipmentBoots = new MItemBlock(workspace, "");
        entity.mobDrop = new MItemBlock(workspace, "");
        try {
            entity.aixml = LivingEntity.class.getField("aixml")
                    .getAnnotation(net.mcreator.blockly.data.BlocklyXML.class).defaultXML();
        } catch (NoSuchFieldException exception) { throw new IllegalStateException(exception); }
        fillStrings(entity);
        return entity;
    }

    private static SpecialEntity specialEntity(ModElement element, Workspace workspace, String name) {
        SpecialEntity entity = new SpecialEntity(element);
        entity.name = name;
        entity.entityType = "Boat";
        entity.itemTexture = new TextureHolder(workspace, "minecraft:oak_boat");
        fillStrings(entity);
        return entity;
    }

    public static void fillStrings(GeneratableElement definition) {
        for (var field : definition.getClass().getFields()) {
            if (Modifier.isStatic(field.getModifiers()) || field.getType() != String.class) continue;
            try {
                if (field.get(definition) != null) continue;
                var options = field.getAnnotation(LimitedOptions.class);
                field.set(definition, options != null && options.value().length > 0 ? options.value()[0] : "");
            } catch (IllegalAccessException exception) {
                throw new IllegalStateException("Cannot read public definition field " + field.getName(), exception);
            }
        }
    }
}
