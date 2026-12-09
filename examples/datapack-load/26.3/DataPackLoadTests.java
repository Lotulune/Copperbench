package copperbench.datapack;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Runs in the Fabric 26.3 GameTest host after the Copperbench-built ZIP was copied, unchanged, into the host
 * world's datapacks folder. Every case reads the pack through the running server, not through the ZIP file.
 * Minecraft 26.3 selects tests through the {@code test_instance} files next to this class; this entrypoint
 * registers the functions they name.
 */
public final class DataPackLoadTests {
    private static final String PACK_ID = "file/copperbench_dp.zip";

    public DataPackLoadTests() {
        Registry.register(BuiltInRegistries.TEST_FUNCTION, test("pack_enabled"), this::packIsDiscoveredAndEnabled);
        Registry.register(BuiltInRegistries.TEST_FUNCTION, test("function_runs"), this::functionFromThePackRuns);
        Registry.register(BuiltInRegistries.TEST_FUNCTION, test("recipe_registered"), this::recipeFromThePackIsRegistered);
        Registry.register(BuiltInRegistries.TEST_FUNCTION, test("tag_loaded"), this::generatedTagFromThePackIsLoaded);
    }

    private static Identifier test(String path) { return Identifier.fromNamespaceAndPath("cbdp_probe", path); }
    private static Identifier pack(String path) { return Identifier.fromNamespaceAndPath("cbdp", path); }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }

    private void packIsDiscoveredAndEnabled(GameTestHelper h) {
        var packs = h.getLevel().getServer().getPackRepository();
        require(packs.getAvailableIds().contains(PACK_ID), "Pack not discovered; available: " + packs.getAvailableIds());
        require(packs.getSelectedIds().contains(PACK_ID), "Pack not enabled; selected: " + packs.getSelectedIds());
        h.succeed();
    }

    /** A hand-written function written through Core runs and changes the world. */
    private void functionFromThePackRuns(GameTestHelper h) {
        var server = h.getLevel().getServer();
        var function = server.getFunctions().get(pack("mark"));
        require(function.isPresent(), "Function cbdp:mark is not loaded");
        BlockPos target = new BlockPos(1, 2, 1);
        var source = server.createCommandSourceStack().withLevel(h.getLevel())
                .withPosition(Vec3.atBottomCenterOf(h.absolutePos(target))).withSuppressedOutput();
        server.getFunctions().execute(function.get(), source);
        h.assertBlockPresent(Blocks.GOLD_BLOCK, target);
        h.succeed();
    }

    /** A hand-written recipe JSON written through Core is registered with its result. */
    private void recipeFromThePackIsRegistered(GameTestHelper h) {
        var holder = h.getLevel().recipeAccess().byKey(ResourceKey.create(Registries.RECIPE, pack("stick_to_nuggets")));
        require(holder.isPresent(), "Recipe cbdp:stick_to_nuggets is not loaded");
        var input = CraftingInput.of(1, 1, List.of(new ItemStack(Items.STICK)));
        var recipe = (CraftingRecipe) holder.get().value();
        require(recipe.matches(input, h.getLevel()), "A stick must match cbdp:stick_to_nuggets");
        ItemStack result = recipe.assemble(input);
        require(result.is(Items.GOLD_NUGGET) && result.getCount() == 2, "Unexpected recipe result " + result);
        h.succeed();
    }

    /** A tag added to the workspace registry is rendered by the generator and loaded. */
    private void generatedTagFromThePackIsLoaded(GameTestHelper h) {
        TagKey<Item> tag = TagKey.create(Registries.ITEM, pack("probe_items"));
        require(new ItemStack(Items.STICK).is(tag), "Item tag cbdp:probe_items does not contain minecraft:stick");
        h.succeed();
    }
}
