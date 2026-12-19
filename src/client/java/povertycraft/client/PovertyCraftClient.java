package povertycraft.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingContext;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import povertycraft.MarketPackets;
import povertycraft.PovertyCraft;

public final class PovertyCraftClient implements ClientModInitializer {
    private static final int BALANCE_COLOR = 0xFFF5DB82;
    private static long balance;
    private static boolean balanceKnown;
    private static MarketPackets.SalePreview salePreview;

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(MarketPackets.Balance.TYPE, (packet, context) -> {
            balance = packet.cents();
            balanceKnown = true;
            if (context.client().gui.screen() instanceof ShopScreen shop) {
                shop.refresh();
            }
        });
        ClientPlayNetworking.registerGlobalReceiver(MarketPackets.Offers.TYPE, (packet, context) ->
                context.client().gui.setScreen(new ShopScreen(packet.entries())));
        ClientPlayNetworking.registerGlobalReceiver(MarketPackets.SalePreview.TYPE, (packet, context) ->
                salePreview = packet);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            ShopScreen.clearCategoryCache();
            ShopOriginIcons.clear();
            balanceKnown = false;
            balance = 0;
            salePreview = null;
        });

        KeyMapping open = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.povertycraft.shop",
                InputConstants.KEY_R, KeyMapping.Category.INVENTORY), KeyMappingContext.IN_GAME);
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (open.consumeClick()) {
                if (client.player != null && ClientPlayNetworking.canSend(MarketPackets.OpenShop.TYPE)) {
                    ClientPlayNetworking.send(new MarketPackets.OpenShop());
                }
            }
        });

        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, PovertyCraft.id("wallet"),
                graphics -> {
                    var client = Minecraft.getInstance();
                    if (balanceKnown && client.player != null && client.gui.screen() == null) {
                        graphics.text(client.font, balanceText(), 8, 8, BALANCE_COLOR, true);
                    }
                });

        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (!(screen instanceof InventoryScreen || screen instanceof CraftingScreen)
                    || !ClientPlayNetworking.canSend(MarketPackets.Sell.TYPE)) {
                return;
            }
            var container = (AbstractContainerScreen<?>) screen;
            var panel = SalePanel.forScreen(container);
            var button = Button.builder(Component.translatable("povertycraft.sell"),
                    clicked -> ClientPlayNetworking.send(new MarketPackets.Sell(container.getMenu().containerId)))
                    .bounds(panel.buttonX(container), panel.buttonY(container), panel.buttonWidth(), 20).build();
            Screens.getWidgets(screen).add(button);
            ScreenEvents.afterTick(screen).register(current -> {
                button.setX(panel.buttonX(container));
                button.setY(panel.buttonY(container));
            });
            ScreenEvents.afterExtract(screen).register((current, graphics) -> {
                if (balanceKnown) {
                    panel.drawBalance(container, graphics, client.font, balanceText());
                }
                panel.drawSalePreview(container, graphics, client.font, salePreviewText(container));
            });
        });
    }

    static long balance() {
        return balance;
    }

    static Component balanceText() {
        return Component.literal(PovertyCraft.money(balance));
    }

    static Component salePreviewText(AbstractContainerScreen<?> screen) {
        var preview = salePreview;
        if (preview == null || preview.containerId() != screen.getMenu().containerId || preview.cents() < 0) {
            return Component.literal("—");
        }
        return Component.literal(PovertyCraft.money(preview.cents()));
    }
}
