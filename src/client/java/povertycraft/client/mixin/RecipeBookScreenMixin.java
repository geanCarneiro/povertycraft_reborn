package povertycraft.client.mixin;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.screens.inventory.AbstractRecipeBookScreen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.recipebook.RecipeBookComponent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import povertycraft.MarketPackets;

@Mixin(AbstractRecipeBookScreen.class)
public abstract class RecipeBookScreenMixin {
    @Shadow @Final private RecipeBookComponent<?> recipeBookComponent;

    @Inject(method = "initButton", at = @At("HEAD"), cancellable = true)
    private void hideRecipeBookOnSaleScreens(CallbackInfo callback) {
        Object screen = this;
        if ((screen instanceof InventoryScreen || screen instanceof CraftingScreen)
                && ClientPlayNetworking.canSend(MarketPackets.Sell.TYPE)) {
            recipeBookComponent.setVisible(false);
            callback.cancel();
        }
    }
}
