package povertycraft.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import povertycraft.client.mixin.ContainerScreenAccessor;

public final class SalePanel {
    private static final SalePanel INVENTORY = new SalePanel(
            "inventory", new Area(133, 22, 39, 30), new Area(98, 57, 72, 20), new Area(133, 18, 39, 34));
    private static final SalePanel WORKBENCH = new SalePanel(
            "crafting_table", new Area(86, 25, 69, 35), new Area(95, 45, 70, 20), new Area(95, 20, 70, 22));
    private final Identifier texture;
    private final Area oldResult;
    private final Area button;
    private final Area preview;

    private record Area(int x, int y, int width, int height) {}

    private SalePanel(String texture, Area oldResult, Area button, Area preview) {
        this.texture = Identifier.withDefaultNamespace("textures/gui/container/" + texture + ".png");
        this.oldResult = oldResult;
        this.button = button;
        this.preview = preview;
    }

    public static SalePanel forScreen(AbstractContainerScreen<?> screen) {
        return screen instanceof InventoryScreen ? INVENTORY : WORKBENCH;
    }

    int buttonX(AbstractContainerScreen<?> screen) {
        return left(screen) + button.x();
    }

    int buttonY(AbstractContainerScreen<?> screen) {
        return top(screen) + button.y();
    }

    int buttonWidth() {
        return button.width();
    }

    public void drawBackground(AbstractContainerScreen<?> screen, GuiGraphicsExtractor graphics) {
        // Sample a flat background pixel from the same container texture.
        graphics.blit(GuiPipeline.TEXTURED, texture, left(screen) + oldResult.x(), top(screen) + oldResult.y(),
                160, 62, oldResult.width(), oldResult.height(), 1, 1, 256, 256);
    }

    void drawBalance(AbstractContainerScreen<?> screen, GuiGraphicsExtractor graphics, Font font, Component text) {
        int right = left(screen) + ((ContainerScreenAccessor) screen).povertycraft$getWidth();
        graphics.text(font, text, right - font.width(text), Math.max(2, top(screen) - 12), 0xFFF5DB82, true);
    }

    void drawSalePreview(AbstractContainerScreen<?> screen, GuiGraphicsExtractor graphics, Font font, Component text) {
        int x = left(screen) + preview.x() + preview.width() / 2;
        int y = top(screen) + preview.y() + preview.height() / 2;
        int textWidth = font.width(text);
        float scale = Math.min(1f, preview.width() / (float) Math.max(1, textWidth));
        var pose = graphics.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(scale);
        graphics.text(font, text, -textWidth / 2, -4, 0xFF404040, false);
        pose.popMatrix();
    }

    private static int left(AbstractContainerScreen<?> screen) {
        return ((ContainerScreenAccessor) screen).povertycraft$getLeft();
    }

    private static int top(AbstractContainerScreen<?> screen) {
        return ((ContainerScreenAccessor) screen).povertycraft$getTop();
    }
}
