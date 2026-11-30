package eu.pb4.brewery.mixin;

import eu.pb4.brewery.drink.DrinkUtils;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;

@Mixin(BrewingStandBlockEntity.class)
public abstract class BrewingStandBlockEntityMixin implements Container {
    @Inject(method = "isBrewable", at = @At("HEAD"), cancellable = true)
    private static void brewery$canCraft(ServerLevel serverLevel, BrewingStandBlockEntity entity, CallbackInfoReturnable<Boolean> cir) {
        if (entity.getItem(3).isEmpty()) {
            for (var i = 0; i < 3; i++) {
                if (DrinkUtils.canBeDistillated(entity.getItem(i))) {
                    cir.setReturnValue(true);
                }
            }
        }
    }

    @Inject(method = "doBrew", at = @At("HEAD"), cancellable = true)
    private static void brewery$craft(ServerLevel level, BlockPos pos, BrewingStandBlockEntity entity, CallbackInfo ci) {
        if (entity.getItem(3).isEmpty()) {
            for (var i = 0; i < 3; i++) {
                var stack = entity.getItem(i);
                if (DrinkUtils.canBeDistillated(stack)) {
                    entity.setItem(i, DrinkUtils.distill(stack));
                }
            }

            level.levelEvent(1035, pos, 0);
            ci.cancel();
        }
    }

    @Inject(method = "canPlaceItem", at = @At("TAIL"), cancellable = true)
    private void brewery$isValid(int slot, ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (DrinkUtils.canBeDistillated(stack)) {
            cir.setReturnValue(this.getItem(slot).isEmpty());
        }
    }
}
