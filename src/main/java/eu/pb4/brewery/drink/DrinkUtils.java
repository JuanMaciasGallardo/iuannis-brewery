package eu.pb4.brewery.drink;

import eu.pb4.brewery.BreweryInit;
import eu.pb4.brewery.item.BrewComponents;
import eu.pb4.brewery.item.BrewItems;
import eu.pb4.brewery.item.IngredientMixtureItem;
import eu.pb4.brewery.item.comp.BrewData;
import eu.pb4.brewery.item.comp.CookingData;
import net.minecraft.world.item.ItemStackTemplate;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

public class DrinkUtils {
    @Nullable
    public static DrinkType getType(ItemStack stack) {
        if (stack.has(BrewComponents.BREW_DATA)) {
            if (Objects.requireNonNull(stack.get(BrewComponents.BREW_DATA)).type().isPresent()) {
                return BreweryInit.DRINK_TYPES.get(Objects.requireNonNull(stack.get(BrewComponents.BREW_DATA)).type().get());
            }
        }

        return null;
    }

    @Nullable
    public static Identifier getTypeId(ItemStack stack) {
        if (stack.has(BrewComponents.BREW_DATA)) {
            if (Objects.requireNonNull(stack.get(BrewComponents.BREW_DATA)).type().isPresent()) {
                return Objects.requireNonNull(stack.get(BrewComponents.BREW_DATA)).type().get();
            }
        }

        return null;
    }

    public static double getQuality(ItemStack stack) {
        if (stack.has(BrewComponents.BREW_DATA)) {
            return Objects.requireNonNull(stack.get(BrewComponents.BREW_DATA)).quality();
        }

        return -1;
    }

    public static String getBarrelType(ItemStack stack) {
        if (stack.has(BrewComponents.BREW_DATA)) {
            return Objects.requireNonNull(stack.get(BrewComponents.BREW_DATA)).barrelType();
        }

        return "";
    }

    public static boolean getDistillationStatus(ItemStack stack) {
        if (stack.has(BrewComponents.BREW_DATA)) {
            var type = getType(stack);
            if (type != null) {
                return Objects.requireNonNull(stack.get(BrewComponents.BREW_DATA)).distillations() >= type.distillationRuns();
            }
        }

        return false;
    }

    public static int getDistillationCount(ItemStack stack) {
        if (stack.has(BrewComponents.BREW_DATA)) {
            return Objects.requireNonNull(stack.get(BrewComponents.BREW_DATA)).distillations();
        }

        return 0;
    }

    public static Block getHeatSource(ItemStack stack) {
        if (stack.has(BrewComponents.COOKING_DATA)) {
            return Objects.requireNonNull(stack.get(BrewComponents.COOKING_DATA)).heatSource();
        }

        return Blocks.FIRE;
    }


    public static ItemStack getContainer(ItemStack stack) {
        if (stack.has(BrewComponents.COOKING_DATA)) {
            return Objects.requireNonNull(stack.get(BrewComponents.COOKING_DATA)).container().map(ItemStackTemplate::create).orElse(ItemStack.EMPTY);
        }

        return new ItemStack(Items.GLASS_BOTTLE);
    }

    public static boolean canBeDistillated(ItemStack stack) {
        var type = DrinkUtils.getType(stack);
        if (stack.is(BrewItems.INGREDIENT_MIXTURE)) {
            return !findTypesForDistillation(stack).isEmpty();
        }
        return stack.is(BrewItems.DRINK_ITEM) && type != null && type.requireDistillation()
                && !getDistillationStatus(stack)
                && type.canProcess(BrewingStep.DISTILLATION, stack.getOrDefault(BrewComponents.BREW_DATA, BrewData.DEFAULT));
    }

    public static List<DrinkType> findTypesForDistillation(ItemStack stack) {
        var data = stack.getOrDefault(BrewComponents.BREW_DATA, BrewData.DEFAULT);
        return findTypes(IngredientMixtureItem.getIngredients(stack), getHeatSource(stack), getContainer(stack),
                type -> type.requireDistillation() && (type.brewingOrder().isPresent()
                        ? type.canProcess(BrewingStep.DISTILLATION, data) : type.barrelInfo().isEmpty()));
    }

    public static ItemStack distill(ItemStack stack) {
        if (!canBeDistillated(stack)) {
            return stack;
        }
        if (!stack.is(BrewItems.INGREDIENT_MIXTURE)) {
            stack.update(BrewComponents.BREW_DATA, BrewData.DEFAULT, BrewData::distillate);
            return stack;
        }

        double quality = -1;
        DrinkType match = null;
        for (var type : findTypesForDistillation(stack)) {
            var q = type.cookingQualityMult().expression()
                    .setVariable(ExpressionUtil.AGE_KEY, getCookingInTicks(stack, 0) / 20d).evaluate();
            if (q > quality) {
                quality = q;
                match = type;
            }
        }
        if (match == null || quality < 0) {
            return stack.transmuteCopy(BrewItems.FAILED_DRINK_ITEM, stack.getCount());
        }
        var drink = stack.transmuteCopy(BrewItems.DRINK_ITEM, stack.getCount());
        var data = stack.getOrDefault(BrewComponents.BREW_DATA, BrewData.DEFAULT);
        drink.set(BrewComponents.BREW_DATA, new BrewData(Optional.of(BreweryInit.DRINK_TYPE_ID.get(match)),
                quality * 10, data.barrelType(), data.distillations() + 1, data.age()));
        return drink;
    }

    public static boolean canAge(ItemStack stack, Identifier barrelType) {
        var type = getType(stack);
        var data = stack.getOrDefault(BrewComponents.BREW_DATA, BrewData.DEFAULT);
        if (stack.is(BrewItems.DRINK_ITEM)) {
            return type != null && !type.barrelInfo().isEmpty()
                    && (type.brewingOrder().isEmpty() || type.getBarrelInfo(barrelType) != null)
                    && (data.barrelType().isEmpty() || data.barrelType().equals(barrelType.toString()) || data.age() <= 0)
                    && type.canProcess(BrewingStep.AGING, data);
        }
        if (!stack.is(BrewItems.INGREDIENT_MIXTURE)) {
            return false;
        }
        var types = findTypes(IngredientMixtureItem.getIngredients(stack), barrelType, getHeatSource(stack), getContainer(stack));
        // Keep the existing handling of unmatched mixtures; matched recipes must respect their order.
        return types.isEmpty() || types.stream().anyMatch(candidate -> candidate.canProcess(BrewingStep.AGING, data));
    }

    public static double getAgeInTicks(ItemStack stack) {
        return getAgeInTicks(stack, Double.MIN_VALUE);
    }

    public static double getAgeInTicks(ItemStack stack, double defaultValue) {
        if (stack.has(BrewComponents.BREW_DATA)) {
            return Objects.requireNonNull(stack.get(BrewComponents.BREW_DATA)).age();
        }

        return defaultValue;
    }

    public static double getCookingAgeInTicks(ItemStack stack) {
        return getCookingInTicks(stack, Double.MIN_VALUE);
    }

    public static double getCookingInTicks(ItemStack stack, double defaultValue) {
        if (stack.has(BrewComponents.COOKING_DATA)) {
            return Objects.requireNonNull(stack.get(BrewComponents.COOKING_DATA)).time();
        }

        return defaultValue;
    }

    public static double getAgeInSeconds(ItemStack stack) {
        return getAgeInTicks(stack) / 20d;
    }

    public static double getCookingAgeInSeconds(ItemStack stack) {
        return getCookingAgeInTicks(stack) / 20d;
    }

    public static ItemStack createDrink(Identifier type, int age, double quality, int distillated, Block heatingSource) {
        return createDrink(type, age, quality, distillated, new CookingData(0, List.of(), heatingSource, Optional.empty()));
    }
    public static ItemStack createDrink(Identifier type, int age, double quality, int distillated, CookingData cookingData) {
        var stack = new ItemStack(BrewItems.DRINK_ITEM);

        var definition = BreweryInit.DRINK_TYPES.get(type);
        var barrelType = age > 0 && definition != null ? generatedBarrelType(definition) : "";
        stack.set(BrewComponents.BREW_DATA, new BrewData(Optional.of(type), quality, barrelType, distillated, age));
        stack.set(BrewComponents.COOKING_DATA, cookingData);
        return stack;
    }

    public static ItemStack createFinishedDrink(Identifier id, double quality) {
        var type = Objects.requireNonNull(BreweryInit.DRINK_TYPES.get(id));
        var stack = createDrink(id, 0, quality, type.distillationRuns(), Blocks.AIR);
        if (type.brewingOrder().isPresent() && !type.barrelInfo().isEmpty()) {
            var data = stack.getOrDefault(BrewComponents.BREW_DATA, BrewData.DEFAULT);
            var barrelType = generatedBarrelType(type);
            var barrel = type.getBarrelInfo(Identifier.parse(barrelType));
            stack.set(BrewComponents.BREW_DATA, data.withAging(barrelType, barrel.baseTime() * 20d));
        }
        return stack;
    }

    private static String generatedBarrelType(DrinkType type) {
        if (type.brewingOrder().isEmpty() || type.barrelInfo().isEmpty()) {
            return "";
        }
        var barrel = type.barrelInfo().getFirst().type();
        return (barrel.equals(DrinkType.BarrelInfo.ANY) ? Identifier.withDefaultNamespace("oak") : barrel).toString();
    }

    public static List<DrinkType> findTypes(List<ItemStack> ingredients, Identifier barrelType, Block heatSource, ItemStack container) {
        return findTypes(ingredients, heatSource, container, type ->
                (barrelType == null && type.barrelInfo().isEmpty()) || (barrelType != null && type.getBarrelInfo(barrelType) != null));
    }

    private static List<DrinkType> findTypes(List<ItemStack> ingredients, Block heatSource, ItemStack container, Predicate<DrinkType> filter) {
        if (ingredients.isEmpty()) {
            return List.of();
        }
        var list = new ArrayList<DrinkType>();
        base:
        for (var type : BreweryInit.DRINK_TYPES.values()) {
            if (filter.test(type) && !type.ingredients().isEmpty()
                    && (type.heatSource().isEmpty() || type.heatSource().get().contains(BuiltInRegistries.BLOCK.wrapAsHolder(heatSource)))
                    && type.requiredContainer().test(container)) {
                var ing = new ArrayList<ItemStack>(ingredients.size());
                for (var i : ingredients) {
                    ing.add(i.copy());
                }

                for (var ingredient : type.ingredients()) {
                    int count = ingredient.count();
                    for (var stack : ing) {
                        if (!stack.isEmpty() && matchesIngredient(ingredient, stack)) {
                            count -= stack.getCount();
                            if (count < 0) {
                                continue base;
                            } else {
                                stack.setCount(0);
                            }
                        }
                    }

                    if (count != 0) {
                        continue base;
                    }
                }
                list.add(type);
            }
        }

        return list;
    }

    private static boolean matchesIngredient(DrinkType.BrewIngredient ingredient, ItemStack stack) {
        if (ingredient.items().contains(stack.getItem())) {
            return true;
        }

        if (!stack.is(BrewItems.DRINK_ITEM)) {
            return false;
        }

        var typeId = getTypeId(stack);
        var type = getType(stack);
        return typeId != null && type != null && type.isFinished(stack) && ingredient.drinks().contains(typeId);
    }
}
