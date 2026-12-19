package povertycraft.client.mixin;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CrafterScreen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import povertycraft.MarketPackets;

@Mixin({AbstractContainerScreen.class, InventoryScreen.class})
public abstract class SaleScreenTitleMixin {
    @ModifyArg(method = "extractLabels", index = 1,
            at = @At(value = "INVOKE", ordinal = 0,
                    target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIIZ)V"))
    private Component labelSalesScreen(Component title) {
        if (ClientPlayNetworking.canSend(MarketPackets.Sell.TYPE)) {
            Object screen = this;
            if (screen instanceof InventoryScreen || screen instanceof CraftingScreen) {
                return Component.translatable("povertycraft.sale_title");
            }
            if (screen instanceof CrafterScreen) {
                return Component.translatable("povertycraft.auto_sale_title");
            }
        }
        return title;
    }
}
