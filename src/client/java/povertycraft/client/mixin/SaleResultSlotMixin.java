package povertycraft.client.mixin;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import povertycraft.MarketPackets;

@Mixin(Slot.class)
public abstract class SaleResultSlotMixin {
    @Inject(method = "isActive", at = @At("HEAD"), cancellable = true)
    private void hideUnusedCraftingResult(CallbackInfoReturnable<Boolean> callback) {
        if (!((Object) this instanceof ResultSlot)) {
            return;
        }
        var client = Minecraft.getInstance();
        if (!client.isSameThread()) {
            return;
        }
        var screen = client.gui.screen();
        if ((screen instanceof InventoryScreen || screen instanceof CraftingScreen)
                && ClientPlayNetworking.canSend(MarketPackets.Sell.TYPE)) {
            callback.setReturnValue(false);
        }
    }
}
