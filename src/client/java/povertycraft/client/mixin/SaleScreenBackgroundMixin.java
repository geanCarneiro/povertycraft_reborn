package povertycraft.client.mixin;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import povertycraft.MarketPackets;
import povertycraft.client.SalePanel;

@Mixin({InventoryScreen.class, CraftingScreen.class})
public abstract class SaleScreenBackgroundMixin {
    @Inject(method = "extractBackground", at = @At("TAIL"))
    private void drawSalePanel(GuiGraphicsExtractor graphics, CallbackInfo callback) {
        if (ClientPlayNetworking.canSend(MarketPackets.Sell.TYPE)) {
            var screen = (AbstractContainerScreen<?>) (Object) this;
            SalePanel.forScreen(screen).drawBackground(screen, graphics);
        }
    }
}
