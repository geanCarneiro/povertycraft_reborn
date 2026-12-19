package povertycraft.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.CrafterBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import povertycraft.economy.CrafterOwner;

import java.util.Optional;

@Mixin(CrafterBlock.class)
public abstract class CrafterBlockMixin {
    @Inject(method = "setPlacedBy", at = @At("TAIL"))
    private void assignOwner(Level level, BlockPos pos, BlockState state, LivingEntity placer,
                             ItemStack stack, CallbackInfo callback) {
        if (placer instanceof ServerPlayer player && level.getBlockEntity(pos) instanceof CrafterOwner crafter) {
            crafter.povertycraft$claim(player.getUUID());
        }
    }

    @Inject(method = "dispenseFrom", at = @At("HEAD"), cancellable = true)
    private void disableRedstoneCrafting(BlockState state, ServerLevel level, BlockPos pos, CallbackInfo callback) {
        callback.cancel();
    }

    @Inject(method = "getPotentialResults", at = @At("HEAD"), cancellable = true)
    private static void disableCraftingPreview(ServerLevel level, CraftingInput input,
                                               CallbackInfoReturnable<Optional<RecipeHolder<CraftingRecipe>>> callback) {
        callback.setReturnValue(Optional.empty());
    }
}
