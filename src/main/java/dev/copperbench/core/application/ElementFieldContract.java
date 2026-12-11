package dev.copperbench.core.application;

import com.google.gson.*;
import dev.copperbench.release.ElementCoverageCatalog;
import dev.copperbench.release.GeneratorElementCapabilityCatalog;
import net.mcreator.element.GeneratableElement;
import net.mcreator.element.ModElementTypeLoader;
import net.mcreator.element.types.interfaces.NonNullMappable;
import net.mcreator.generator.Generator;
import net.mcreator.minecraft.DataListLoader;
import java.lang.reflect.Modifier;
import java.util.*;

/** Versioned, side-effect-free creation discovery; available means all input shapes were projected. */
public final class ElementFieldContract {
    private ElementFieldContract() {}
    public static boolean supports(String type) { return Set.of("item", "recipe", "tool", "armor", "livingentity", "specialentity").contains(type); }
    public static boolean modelledCreator(String type) { return Set.of("tool", "armor", "livingentity", "specialentity").contains(type); }
    public static Set<String> requiredOnCreate(String type) {
        return switch (type) {
            case "livingentity" -> Set.of("mobModelTexture");
            case "specialentity" -> Set.of("entityTexture");
            case "armor" -> Set.of("armorTextureFile");
            default -> Set.of();
        };
    }

    public static BlockFieldContract.Issue validateCreation(String type, JsonObject raw) {
        if (!modelledCreator(type)) return null;
        JsonObject values = BlockFieldContract.merged(raw);
        var defaults = StructuredElementDefaults.forType(type, null, null, "");
        JsonObject effective = ElementFieldCodec.gson().toJsonTree(defaults).getAsJsonObject();
        for (var entry : values.entrySet()) effective.add(entry.getKey(), entry.getValue());
        for (var field : defaults.getClass().getFields()) {
            if (Modifier.isStatic(field.getModifiers()) || Modifier.isTransient(field.getModifiers())) continue;
            if (values.has(field.getName())) {
                var issue = GenericFieldInputContract.validate(field, values.get(field.getName()), BlockFieldContract.path(raw, field.getName()));
                if (issue != null) return issue;
            }
        }
        for (String name : requiredForGeneration(type, effective).stream().sorted().toList()) {
            JsonElement value = effective.get(name);
            if (value == null || value.isJsonNull() || value.isJsonPrimitive() && value.getAsString().isBlank())
                return new BlockFieldContract.Issue("FIELD_REQUIRED", BlockFieldContract.path(raw, name),
                        "Supply " + name + (requiredOnCreate(type).contains(name)
                                ? " using an imported " + textureKind(type) + " texture from this workspace."
                                : " before generating this element."));
        }
        return null;
    }

    private static String textureKind(String type) { return type.equals("armor") ? "armor" : "entity"; }

    /** @param effective the values to generate, with the creation defaults filled in */
    static Set<String> requiredForGeneration(String type, JsonObject effective) {
        return switch (type) {
            case "tool" -> Set.of("texture", "customModelName");
            case "livingentity" -> Set.of("mobModelTexture", "mobModelName", "aixml");
            case "specialentity" -> Set.of("entityTexture", "itemTexture");
            case "armor" -> {
                // A piece that is switched off generates no item, so it needs no item texture.
                Set<String> required = new HashSet<>(Set.of("armorTextureFile"));
                for (String piece : List.of("Helmet", "Body", "Leggings", "Boots"))
                    if (new JsonPrimitive(true).equals(effective.get("enable" + piece))) required.add("texture" + piece);
                yield required;
            }
            default -> Set.of();
        };
    }
    public static boolean known(String type) {
        return ElementCoverageCatalog.isFirstParty(type) || ElementCoverageCatalog.BEDROCK_ADDON_NOT_APPLICABLE.contains(type);
    }

    public static JsonObject discover(String type, String generatorId) {
        if (!known(type)) throw new IllegalArgumentException("Unknown element type: " + type);
        if (generatorId == null) generatorId = "";
        var decision = GeneratorElementCapabilityCatalog.decision(generatorId, type);
        JsonObject result = new JsonObject();
        result.addProperty("elementType", type); result.addProperty("generatorId", generatorId);
        result.addProperty("contractVersion", "1"); result.addProperty("complete", false);
        result.addProperty("availability", decision.reasonCode().equals("GENERATOR_NOT_LOADED") ? "not_exposed" :
                decision.generatable() ? "not_exposed" : "unsupported");
        result.addProperty("reasonCode", decision.reasonCode());
        result.add("fields", new JsonArray());
        result.add("alternatives", new Gson().toJsonTree(List.of(Map.of("operation", "get_mod_element_editor",
                "requires", List.of("elementId"), "scope", "existing_element"))));
        if (!decision.generatable()) return result;
        if (!supports(type)) {
            // Block, procedure, function, code and similar types are created through their own contract. Hand it over
            // instead of a bare not_exposed, so this answer agrees with get_workspace_environment's fieldContracts.
            JsonObject dedicated = FieldContractProjection.dedicated(type, generatorId);
            if (dedicated == null) { result.addProperty("reasonCode", "FIELD_CONTRACT_NOT_EXPOSED"); return result; }
            result.addProperty("reasonCode", "FIELD_CONTRACT_DEDICATED");
            result.add("dedicatedContract", dedicated);
            JsonObject environment = new JsonObject();
            environment.addProperty("operation", "get_workspace_environment"); environment.add("requires", new JsonArray());
            environment.addProperty("scope", "creation"); environment.addProperty("path", "/fieldContracts/" + type);
            JsonArray alternatives = new JsonArray(); alternatives.add(environment);
            result.getAsJsonArray("alternatives").forEach(alternatives::add);
            result.add("alternatives", alternatives);
            return result;
        }
        try {
            var configuration = Generator.GENERATOR_CACHE.get(generatorId);
            var upstream = ModElementTypeLoader.getModElementType(type);
            var included = configuration.getSupportedDefinitionFields(upstream);
            var excluded = configuration.getUnsupportedDefinitionFields(upstream);
            GeneratableElement defaults = StructuredElementDefaults.forType(type, null, null, "");
            JsonArray fields = new JsonArray();
            Set<String> covered = new HashSet<>();
            for (var field : upstream.getModElementStorageClass().getFields()) {
                if (Modifier.isStatic(field.getModifiers()) || Modifier.isFinal(field.getModifiers()) || Modifier.isTransient(field.getModifiers())) continue;
                String name = field.getName(); covered.add(name);
                if (!PreviewElementFields.writable(generatorId, type, name)) continue;
                JsonObject descriptor = descriptor(name, PreviewElementFields.inputSchema(generatorId, field));
                Object value = field.get(defaults);
                descriptor.add("default", value == null ? JsonNull.INSTANCE : ElementFieldCodec.gson().toJsonTree(value, field.getGenericType()));
                descriptor.addProperty("defaultStage", "creation_before_generation_validation");
                descriptor.addProperty("requiredOnCreate", requiredOnCreate(type).contains(name));
                if (requiredOnCreate(type).contains(name))
                    descriptor.addProperty("guidance", type.equals("armor") ? armorTextureGuidance(configuration)
                            : "Import an entity texture into this workspace before creation.");
                descriptor.addProperty("requiredByGenerator", field.isAnnotationPresent(javax.annotation.Nonnull.class));
                if (field.isAnnotationPresent(NonNullMappable.class))
                    descriptor.addProperty("generatorDefault", field.getAnnotation(NonNullMappable.class).value());
                var condition = FieldInputProjection.condition(field);
                if (condition != null) descriptor.add("requiredWhen", condition);
                if (type.equals("item") && name.equals("useDuration")) descriptor.add("defaultWhen", foodUseDurationDefault());
                boolean used = (included == null || included.contains(name)) && (excluded == null || !excluded.contains(name));
                descriptor.addProperty("generatorSupport", used ? "declared" : "excluded");
                if (name.equals("name")) {
                    descriptor.remove("default"); descriptor.addProperty("readOnlyAfterCreate", true);
                    descriptor.addProperty("defaultFrom", type.equals("recipe") ? "payload.name" : "displayName");
                }
                if (type.equals("livingentity") && name.equals("mobName")) {
                    descriptor.remove("default"); descriptor.addProperty("defaultFrom", "displayName");
                }
                if (type.equals("armor") && Set.of("helmetName", "bodyName", "leggingsName", "bootsName").contains(name)) {
                    descriptor.remove("default"); descriptor.addProperty("defaultFrom", "displayName");
                }
                fields.add(descriptor);
            }
            for (String name : ElementMappingSupport.fields(type).stream().sorted().toList()) {
                if (covered.contains(name) || !PreviewElementFields.writable(generatorId, type, name)) continue;
                JsonObject shape = name.equals("maxStackSize") ? FieldInputProjection.schema(net.mcreator.element.types.Item.class.getField("stackSize")) : FieldInputProjection.typed("string");
                JsonObject descriptor = descriptor(name, shape); descriptor.addProperty("requiredOnCreate", false);
                descriptor.addProperty("generatorSupport", Set.of("modelResource", "textureBase64").contains(name) ? "product_metadata_backend_dependent" : "product");
                if (name.equals("maxStackSize")) { descriptor.addProperty("aliasOf", "/stackSize"); descriptor.addProperty("default", 64); }
                else if (name.equals("displayName")) descriptor.addProperty("defaultFrom", "readable_payload_name");
                else descriptor.addProperty("default", "");
                // Observed 2026-11-16: the MCreator definition has no such field, so the value was stored but never generated.
                if (name.equals("textureBase64")) descriptor.addProperty("guidance",
                        "Stored as product metadata only; a workspace opened from a .mcreator file does not generate it. "
                                + "Import the PNG with import_asset to src/main/resources/assets/<modid>/textures/item/<name>.png "
                                + "and set texture to <name>.");
                fields.add(descriptor);
            }
            result.add("fields", fields);
            result.addProperty("availability", "available"); result.addProperty("complete", true);
            result.addProperty("reasonCode", "FIELD_CONTRACT_AVAILABLE");
            result.addProperty("compatibilityPath", "/fields");
            result.addProperty("aliasPolicy", "Top-level and /fields values must agree when both are provided; stackSize and maxStackSize must agree.");
            result.addProperty("unknownFields", "Rejected; stored unknown nested fields require review before rewriting.");
            result.addProperty("maxInputDepth", 64);
            JsonObject restrictions = new JsonObject();
            restrictions.add("includedFields", included == null ? JsonNull.INSTANCE : new Gson().toJsonTree(included));
            restrictions.add("excludedFields", excluded == null ? new JsonArray() : new Gson().toJsonTree(excluded));
            restrictions.addProperty("source", "active_generator_definition");
            restrictions.addProperty("scope", "Declared template coverage; excluded fields may persist but have no promised generated effect. References and contextual requirements are checked during generation.");
            result.add("generatorRestrictions", restrictions);
            result.add("minimalExample", example(type));
            result.add("createRequired", new Gson().toJsonTree(List.of("elementType", "name")));
            JsonObject identity = FieldInputProjection.typed("string");
            identity.addProperty("pattern", ElementMappingSupport.ELEMENT_NAME.pattern());
            result.add("createNameSchema", identity);
            result.addProperty("scope", "Complete creation/edit input metadata; inputSchema uses JSON Schema with reference and valueConstraints annotations for contextual rules. Generation and gameplay still require their own acceptance.");
        } catch (ReflectiveOperationException | IllegalArgumentException exception) {
            result.addProperty("availability", "not_exposed"); result.addProperty("complete", false);
            result.add("fields", new JsonArray()); result.addProperty("reasonCode", "FIELD_SHAPE_NOT_EXPOSED");
        }
        return result;
    }

    /** Mirrors {@link StructuredElementDefaults#applyFoodDefaults}; the plain default stays the non-food value. */
    private static JsonArray foodUseDurationDefault() {
        JsonObject food = new JsonObject();
        food.addProperty("path", "/isFood"); food.addProperty("equals", true);
        food.addProperty("value", StructuredElementDefaults.FOOD_USE_DURATION);
        food.addProperty("appliesWhen", "food_enabled_without_explicit_value");
        food.addProperty("scope", "Applied when isFood becomes true (on create, or on an update of an item that was not food) "
                + "and the request supplies no useDuration. An explicit useDuration, including 0, is kept; "
                + "existing food items are not changed.");
        JsonArray result = new JsonArray(); result.add(food);
        return result;
    }

    private static String armorTextureGuidance(net.mcreator.generator.GeneratorConfiguration configuration) {
        String folder = configuration.getSpecificRoot("armor_textures_dir");
        return "Before creation, import the worn texture as two PNG files, <name>_layer_1.png (helmet, chestplate, boots) "
                + "and <name>_layer_2.png (leggings)" + (folder == null ? "" : ", into "
                + folder.replace("@MODASSETSROOT", "src/main/resources/assets/<modid>"))
                + ". Then set armorTextureFile to <name>.";
    }

    private static JsonObject descriptor(String name, JsonObject schema) {
        JsonObject result = new JsonObject(); result.addProperty("path", "/" + name);
        result.addProperty("compatibilityPath", "/fields/" + name); result.add("inputSchema", schema);
        return result;
    }

    private static JsonObject example(String type) {
        JsonObject payload = new JsonObject(), values = new JsonObject();
        payload.addProperty("elementType", type); payload.addProperty("name", "discovery_" + type);
        if (type.equals("item")) {
            values.addProperty("displayName", "Discovery Item"); values.addProperty("stackSize", 16);
            values.addProperty("texture", "minecraft:barrier");
        } else if (type.equals("recipe")) {
            values.addProperty("recipeType", "Crafting"); values.addProperty("recipeShapeless", true);
            JsonArray slots = new JsonArray(); slots.add("Items.STICK");
            for (int i = 1; i < 9; i++) slots.add("");
            values.add("recipeSlots", slots); values.addProperty("recipeReturnStack", "Items.DIAMOND");
        } else if (type.equals("livingentity")) {
            values.addProperty("mobModelTexture", "imported_entity.png");
        } else if (type.equals("specialentity")) {
            values.addProperty("entityTexture", "imported_boat");
        } else if (type.equals("armor")) {
            values.addProperty("armorTextureFile", "imported_armor");
        }
        payload.add("initialValues", values); return payload;
    }

    /** Pages vanilla mapping values from the installed generator; never downloads or initializes a workspace. */
    public static JsonObject referenceOptions(String type, String generatorId, String mappingSource, String search, int offset, int limit) {
        JsonObject contract = discover(type, generatorId);
        Set<String> sources = new HashSet<>(); collectMappingSources(contract.get("fields"), sources);
        if (!sources.contains(mappingSource)) throw new IllegalArgumentException("Mapping source is not published by this element contract");
        if (offset < 0 || limit < 1 || limit > 200) throw new IllegalArgumentException("offset must be nonnegative and limit must be 1..200");
        var configuration = Generator.GENERATOR_CACHE.get(generatorId);
        var mapping = configuration.getMappingLoader().getMapping(mappingSource);
        Set<?> unsupported = mapping != null && mapping.get("_unsupported") instanceof Collection<?> values ? Set.copyOf(values) : Set.of();
        var entries = DataListLoader.loadDataList(mappingSource).stream()
                .filter(e -> mapping != null && mapping.containsKey(e.getName()) && !unsupported.contains(e.getName()))
                .filter(e -> e.getName().toLowerCase(Locale.ROOT).contains(search.toLowerCase(Locale.ROOT)))
                .sorted(Comparator.comparing(net.mcreator.minecraft.DataListEntry::getName)).toList();
        JsonObject result = new JsonObject(); result.addProperty("elementType", type); result.addProperty("generatorId", generatorId);
        result.addProperty("mappingSource", mappingSource); result.addProperty("scope", "vanilla_generator_mappings");
        result.addProperty("total", entries.size()); result.addProperty("offset", offset); result.addProperty("limit", limit);
        result.addProperty("truncated", (long)offset + limit < entries.size());
        JsonArray options = new JsonArray();
        entries.stream().skip(offset).limit(limit).forEach(e -> {
            JsonObject option = new JsonObject(); option.addProperty("value", e.getName()); option.addProperty("label", e.getReadableName());
            option.add("requiredApis", e.getRequiredAPIs() == null ? new JsonArray() : new Gson().toJsonTree(e.getRequiredAPIs())); options.add(option);
        });
        result.add("options", options); result.addProperty("workspaceOperation", "list_mod_elements");
        return result;
    }

    private static void collectMappingSources(JsonElement value, Set<String> result) {
        if (value.isJsonArray()) value.getAsJsonArray().forEach(v -> collectMappingSources(v, result));
        else if (value.isJsonObject()) {
            if (value.getAsJsonObject().has("mappingSource")) result.add(value.getAsJsonObject().get("mappingSource").getAsString());
            value.getAsJsonObject().entrySet().forEach(e -> collectMappingSources(e.getValue(), result));
        }
    }
}
