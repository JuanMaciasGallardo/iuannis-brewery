package eu.pb4.brewery.drink;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import eu.pb4.brewery.BreweryInit;
import eu.pb4.brewery.GenericModInfo;
import eu.pb4.brewery.block.BrewBlocks;
import eu.pb4.brewery.block.entity.BrewBarrelSpigotBlockEntity;
import eu.pb4.brewery.block.entity.BrewBlockEntities;
import eu.pb4.brewery.item.BookOfBreweryItem;
import eu.pb4.brewery.item.BrewComponents;
import eu.pb4.brewery.item.BrewItems;
import eu.pb4.brewery.item.comp.BrewData;
import eu.pb4.brewery.item.comp.CookingData;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class BrewingOrderTest {
    private static final Identifier OAK = Identifier.withDefaultNamespace("oak");
    private static final Identifier DRINK = Identifier.fromNamespaceAndPath("test", "brandy");

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        BrewBlocks.register();
        BrewComponents.register();
        BrewBlockEntities.register();
        BrewItems.register();
        BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(VanillaRegistries.createWorldLookup())
                .forEach(pending -> pending.apply());
        GenericModInfo.build(FabricLoader.getInstance().getModContainer(BreweryInit.MOD_ID).orElseThrow());
    }

    @BeforeEach
    void clearRecipes() {
        BreweryInit.clearData();
    }

    @Test
    void distillThenAgeKeepsAllRunsAndWaitsForReveal() {
        var type = register("cooking", "distillation", "aging");
        var barrel = barrel();
        var stack = mixture();
        assertTrue(DrinkUtils.canBeDistillated(stack));
        assertFalse(barrel.canInsert(stack));
        assertFalse(barrel.canPlaceItemThroughFace(0, stack, Direction.UP));

        stack = DrinkUtils.distill(stack);
        assertEquals(1, DrinkUtils.getDistillationCount(stack));
        assertFalse(type.isFinished(stack));
        assertFalse(barrel.canInsert(stack));
        stack = DrinkUtils.distill(roundTrip(stack));
        assertEquals(2, DrinkUtils.getDistillationCount(stack));
        assertTrue(barrel.canInsert(stack));
        assertFalse(type.isFinished(stack));

        barrel.setItem(0, stack);
        barrel.tickContents(100);
        stack = barrel.getItem(0);
        assertTrue(stack.is(BrewItems.DRINK_ITEM));
        assertFalse(type.isFinished(stack));
        assertEquals(2, DrinkUtils.getDistillationCount(stack));
        assertEquals(100, DrinkUtils.getAgeInTicks(stack));

        barrel.setItem(0, roundTrip(stack));
        barrel.tickContents(100);
        stack = barrel.getItem(0);
        assertTrue(type.isFinished(stack));
        assertEquals(2, DrinkUtils.getDistillationCount(stack));
        assertEquals(200, DrinkUtils.getAgeInTicks(stack));
        assertFalse(DrinkUtils.canBeDistillated(stack));

        var secondBarrel = barrel();
        assertTrue(secondBarrel.canInsert(stack));
        secondBarrel.setItem(0, roundTrip(stack));
        secondBarrel.tickContents(200);
        assertEquals(2, DrinkUtils.getDistillationCount(secondBarrel.getItem(0)));
        assertEquals(400, DrinkUtils.getAgeInTicks(secondBarrel.getItem(0)));
        assertTrue(type.isFinished(secondBarrel.getItem(0)));
    }

    @Test
    void ageThenDistillKeepsAgeAndCannotGoBackwards() {
        var type = register("cooking", "aging", "distillation");
        var barrel = barrel();
        var stack = mixture();
        assertFalse(DrinkUtils.canBeDistillated(stack));
        assertSame(stack, DrinkUtils.distill(stack));
        assertTrue(barrel.canInsert(stack));

        barrel.setItem(0, stack);
        barrel.tickContents(100);
        assertFalse(DrinkUtils.canBeDistillated(barrel.getItem(0)));
        barrel.tickContents(100);
        stack = barrel.getItem(0);
        assertTrue(stack.is(BrewItems.DRINK_ITEM));
        assertFalse(type.isFinished(stack));
        assertTrue(DrinkUtils.canBeDistillated(stack));

        stack = DrinkUtils.distill(stack);
        assertEquals(1, DrinkUtils.getDistillationCount(stack));
        assertFalse(barrel.canInsert(stack));
        assertFalse(type.isFinished(stack));
        stack = DrinkUtils.distill(roundTrip(stack));
        assertTrue(type.isFinished(stack));
        assertEquals(200, DrinkUtils.getAgeInTicks(stack));
        assertEquals(OAK.toString(), DrinkUtils.getBarrelType(stack));
        assertEquals(10, DrinkUtils.getQuality(stack));
        assertFalse(barrel.canInsert(stack));
    }

    @Test
    void storedOutOfOrderContentsStayIntact() {
        register("cooking", "distillation", "aging");
        var stack = mixture();
        var barrel = barrel();
        // Saved inventories can contain items that no longer match a reloaded recipe's order.
        barrel.setItem(0, stack);
        barrel.tickContents(1000);
        assertSame(stack, barrel.getItem(0));
        assertFalse(stack.has(BrewComponents.BREW_DATA));
    }

    @Test
    void legacyRecipesStillAgeFirstAndKeepDistillationsOnReinsertion() {
        var json = recipe();
        var type = DrinkType.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        BreweryInit.addDrink(DRINK, type);
        assertTrue(type.brewingOrder().isEmpty());
        assertFalse(DrinkUtils.canBeDistillated(mixture()));
        var barrel = barrel();
        barrel.setItem(0, mixture());
        barrel.tickContents(200);
        var stack = DrinkUtils.distill(DrinkUtils.distill(barrel.getItem(0)));
        assertTrue(type.isFinished(stack));
        assertTrue(barrel.canInsert(stack));
        barrel.setItem(0, stack);
        barrel.tickContents(200);
        assertEquals(2, DrinkUtils.getDistillationCount(barrel.getItem(0)));
        assertTrue(type.isFinished(barrel.getItem(0)));
    }

    @Test
    void agingKeepsTheIdentifiedOrderedRecipe() {
        var type = register("cooking", "distillation", "aging");
        var other = recipe();
        other.addProperty("base_quality_value", "20");
        BreweryInit.addDrink(Identifier.fromNamespaceAndPath("test", "other"), DrinkType.CODEC.parse(JsonOps.INSTANCE, other).getOrThrow());
        var barrel = barrel();
        barrel.setItem(0, DrinkUtils.createDrink(DRINK, 0, 10, 2, Blocks.FIRE));
        barrel.tickContents(200);
        assertSame(type, DrinkUtils.getType(barrel.getItem(0)));
        assertEquals(2, DrinkUtils.getDistillationCount(barrel.getItem(0)));
    }

    @Test
    void unfinishedDistilledDrinksCannotBeIngredients() {
        register("cooking", "distillation", "aging");
        var json = recipe();
        json.remove("barrel_definitions");
        json.remove("distillation_runs");
        json.add("ingredients", JsonParser.parseString("[{\"drinks\":[\"test:brandy\"]}]"));
        var cocktail = DrinkType.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        BreweryInit.addDrink(Identifier.fromNamespaceAndPath("test", "cocktail"), cocktail);
        var stack = DrinkUtils.distill(DrinkUtils.distill(mixture()));
        assertTrue(DrinkUtils.findTypes(List.of(stack), null, Blocks.FIRE, new ItemStack(Items.GLASS_BOTTLE)).isEmpty());
        var barrel = barrel();
        barrel.setItem(0, stack);
        barrel.tickContents(200);
        assertEquals(List.of(cocktail), DrinkUtils.findTypes(List.of(barrel.getItem(0)), null, Blocks.FIRE, new ItemStack(Items.GLASS_BOTTLE)));
    }

    @Test
    void bookShowsTheDeclaredOrderAndRunCount() {
        register("cooking", "distillation", "aging");
        BookOfBreweryItem.build(BreweryInit.DRINK_TYPES.entrySet(), 1, 1);
        var pages = BookOfBreweryItem.Gui.BOOKS.getFirst().get(DataComponents.WRITTEN_BOOK_CONTENT).getPages(false);
        var text = String.join("\n", pages.stream().map(page -> page.getString()).toList());
        var order = text.substring(text.indexOf("text.brewery.brewing_order"));
        assertTrue(order.indexOf("text.brewery.step.cooking") < order.indexOf("text.brewery.distillation_runs"));
        assertTrue(order.indexOf("text.brewery.distillation_runs") < order.indexOf("text.brewery.step.aging"));
        assertTrue(order.contains("2"));
    }

    @Test
    void rejectsInvalidOrders() {
        for (var order : List.of(
                "[]", "[\"distillation\",\"cooking\",\"aging\"]", "[\"distillation\",\"aging\"]",
                "[\"cooking\",\"aging\",\"aging\",\"distillation\"]", "[\"cooking\",\"aging\"]",
                "[\"cooking\",\"distillation\"]", "[\"cooking\",\"fermentation\",\"aging\",\"distillation\"]")) {
            var json = recipe();
            json.add("brewing_order", JsonParser.parseString(order));
            assertTrue(DrinkType.CODEC.parse(JsonOps.INSTANCE, json).error().isPresent(), order);
        }
    }

    @Test
    void supportsRecipesWithOnlyOneOrNoPostCookingStep() {
        var json = recipe();
        json.remove("barrel_definitions");
        json.add("brewing_order", JsonParser.parseString("[\"cooking\",\"distillation\"]"));
        var distillationOnly = DrinkType.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        BreweryInit.addDrink(DRINK, distillationOnly);
        var stack = DrinkUtils.distill(DrinkUtils.distill(mixture()));
        assertTrue(distillationOnly.isFinished(stack));

        json.remove("distillation_runs");
        assertTrue(DrinkType.CODEC.parse(JsonOps.INSTANCE, json).error().isPresent());
        json.add("brewing_order", JsonParser.parseString("[\"cooking\"]"));
        var cookingOnly = DrinkType.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        BreweryInit.addDrink(DRINK, cookingOnly);
        assertTrue(cookingOnly.isFinished(DrinkUtils.createDrink(DRINK, 0, 10, 0, Blocks.FIRE)));

        json = recipe();
        json.remove("distillation_runs");
        json.add("brewing_order", JsonParser.parseString("[\"cooking\",\"aging\"]"));
        var agingOnly = DrinkType.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        BreweryInit.addDrink(DRINK, agingOnly);
        var barrel = barrel();
        barrel.setItem(0, mixture());
        barrel.tickContents(200);
        assertTrue(agingOnly.isFinished(barrel.getItem(0)));
    }

    @Test
    void allBundledRecipesDecodeAndRoundTripWithoutAnOrder() throws Exception {
        try (var paths = Files.list(Path.of(System.getProperty("brewery.projectDir"), "src/main/resources/data/brewery/brewery_drinks"))) {
            for (var path : paths.filter(file -> file.toString().endsWith(".json")).toList()) {
                var type = DrinkType.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(Files.readString(path))).getOrThrow();
                assertTrue(type.brewingOrder().isEmpty(), path.toString());
                var encoded = DrinkType.CODEC.encodeStart(JsonOps.INSTANCE, type).getOrThrow();
                assertFalse(encoded.getAsJsonObject().has("brewing_order"));
                assertTrue(DrinkType.CODEC.parse(JsonOps.INSTANCE, encoded).result().isPresent());
            }
        }
    }

    @Test
    void oldRecipeFormatsRemainReadable() {
        for (int version = 1; version <= 3; version++) {
            var json = recipe();
            json.addProperty("version", version);
            json.addProperty("require_distillation", true);
            var type = DrinkType.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
            assertTrue(type.brewingOrder().isEmpty());
            assertTrue(type.requireDistillation());
        }
    }

    @Test
    void existingSavedDataAndOrderedRecipesRoundTrip() {
        var saved = JsonParser.parseString("{\"type\":\"test:brandy\",\"quality\":8.5,\"barrel\":\"minecraft:oak\",\"distillation_runs\":2,\"age\":400}");
        var data = BrewData.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        assertEquals(data, BrewData.CODEC.parse(JsonOps.INSTANCE, BrewData.CODEC.encodeStart(JsonOps.INSTANCE, data).getOrThrow()).getOrThrow());
        assertEquals(2, data.withAging("minecraft:oak", 800).distillations());

        var type = register("cooking", "distillation", "aging");
        var encoded = DrinkType.CODEC.encodeStart(JsonOps.INSTANCE, type).getOrThrow();
        assertEquals(type.brewingOrder(), DrinkType.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow().brewingOrder());
    }

    @Test
    void generatedSamplesAreFinishedButYoungDrinksAreNot() {
        for (var steps : List.of(List.of("cooking", "distillation", "aging"), List.of("cooking", "aging", "distillation"))) {
            var type = register(steps.toArray(String[]::new));
            var sample = DrinkUtils.createFinishedDrink(DRINK, 8);
            assertTrue(type.isFinished(sample));
            assertEquals(8, DrinkUtils.getQuality(sample));
            assertEquals(200, DrinkUtils.getAgeInTicks(sample));
            assertFalse(type.isFinished(DrinkUtils.createDrink(DRINK, 0, 10, 2, Blocks.AIR)));
            assertFalse(type.isFinished(DrinkUtils.createDrink(DRINK, 199, 10, 2, Blocks.AIR)));
            assertTrue(type.isFinished(DrinkUtils.createDrink(DRINK, 200, 10, 2, Blocks.AIR)));
        }
    }

    @Test
    void orderedDrinksStillFailWhenOveraged() {
        register("cooking", "distillation", "aging");
        var json = DrinkType.CODEC.encodeStart(JsonOps.INSTANCE, BreweryInit.DRINK_TYPES.get(DRINK)).getOrThrow().getAsJsonObject();
        json.addProperty("base_quality_value", "smooth_value_seconds(1, 1, 1, age) * 10");
        BreweryInit.addDrink(DRINK, DrinkType.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow());
        var barrel = barrel();
        barrel.setItem(0, DrinkUtils.distill(DrinkUtils.distill(mixture())));
        barrel.tickContents(200);
        assertTrue(barrel.getItem(0).is(BrewItems.DRINK_ITEM));
        barrel.tickContents(80);
        assertTrue(barrel.getItem(0).is(BrewItems.FAILED_DRINK_ITEM));
    }

    @Test
    void wildcardSamplesUseTheEffectiveBarrelRevealTime() {
        register("cooking", "distillation", "aging");
        var json = DrinkType.CODEC.encodeStart(JsonOps.INSTANCE, BreweryInit.DRINK_TYPES.get(DRINK)).getOrThrow().getAsJsonObject();
        json.add("barrel_definitions", JsonParser.parseString("""
                [{"type":"*","quality_value":"quality","reveal_time":10},
                 {"type":"minecraft:oak","quality_value":"quality","reveal_time":20}]
                """));
        var type = DrinkType.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        BreweryInit.addDrink(DRINK, type);
        var sample = DrinkUtils.createFinishedDrink(DRINK, 10);
        assertEquals(400, DrinkUtils.getAgeInTicks(sample));
        assertTrue(type.isFinished(sample));
    }

    private static DrinkType register(String... steps) {
        var json = recipe();
        var order = new JsonArray();
        for (var step : steps) {
            order.add(step);
        }
        json.add("brewing_order", order);
        var type = DrinkType.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
        BreweryInit.addDrink(DRINK, type);
        return type;
    }

    private static JsonObject recipe() {
        return JsonParser.parseString("""
                {"version":4,"name":{"text":"Brandy"},"color":"gold",
                 "base_quality_value":"10","alcoholic_value":"0","cooking_quality_multiplier":"1",
                 "ingredients":[{"items":["minecraft:wheat"],"count":1}],"distillation_runs":2,
                 "barrel_definitions":[{"type":"minecraft:oak","quality_value":"quality","reveal_time":10}],
                 "book_information":{"best_cooking_time":60,"best_barrel_age":10,"best_barrel_type":["oak"]}}
                """).getAsJsonObject();
    }

    private static ItemStack mixture() {
        var stack = new ItemStack(BrewItems.INGREDIENT_MIXTURE);
        stack.set(BrewComponents.COOKING_DATA, new CookingData(1200,
                List.of(new ItemStackTemplate(Items.WHEAT)), Blocks.FIRE, Optional.of(new ItemStackTemplate(Items.GLASS_BOTTLE))));
        return stack;
    }

    private static BrewBarrelSpigotBlockEntity barrel() {
        var barrel = new BrewBarrelSpigotBlockEntity(BlockPos.ZERO, BrewBlocks.BARREL_SPIGOT.defaultBlockState());
        barrel.setBarrelType(BrewBlocks.BARREL_MATERIAL_MAP.get(OAK));
        return barrel;
    }

    private static ItemStack roundTrip(ItemStack stack) {
        var copy = stack.copy();
        var data = stack.getOrDefault(BrewComponents.BREW_DATA, BrewData.DEFAULT);
        copy.set(BrewComponents.BREW_DATA, BrewData.CODEC.parse(JsonOps.INSTANCE,
                BrewData.CODEC.encodeStart(JsonOps.INSTANCE, data).getOrThrow()).getOrThrow());
        return copy;
    }
}
