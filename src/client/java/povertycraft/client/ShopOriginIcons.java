package povertycraft.client;

import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.TextureResources;
import povertycraft.PovertyCraft;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

final class ShopOriginIcons {
    private static final int MAX_BYTES = 4 * 1024 * 1024, MAX_DIMENSION = 1024;
    private static final Map<String, Optional<TextureResources>> icons = new HashMap<>();

    private ShopOriginIcons() {}

    static Optional<TextureResources> get(String namespace) {
        return icons.computeIfAbsent(namespace, ShopOriginIcons::load);
    }

    private static Optional<TextureResources> load(String namespace) {
        var mod = FabricLoader.getInstance().getModContainer(namespace);
        if (mod.isEmpty()) return Optional.empty();
        try {
            var path = mod.get().getMetadata().getIconPath(64).flatMap(mod.get()::findPath);
            if (path.isEmpty()) return Optional.empty();
            try (var stream = Files.newInputStream(path.get())) {
                byte[] bytes = stream.readNBytes(MAX_BYTES + 1);
                if (bytes.length < 24 || bytes.length > MAX_BYTES) return Optional.empty();
                var header = ByteBuffer.wrap(bytes);
                if (header.getLong(0) != 0x89504E470D0A1A0AL || header.getInt(12) != 0x49484452) return Optional.empty();
                int width = header.getInt(16), height = header.getInt(20);
                if (width < 1 || height < 1 || width > MAX_DIMENSION || height > MAX_DIMENSION) return Optional.empty();
                try (var image = NativeImage.read(bytes)) {
                    return Optional.of(TextureResources.from2dImage(() -> "PovertyCraft origin " + namespace, image));
                }
            }
        } catch (IOException | RuntimeException exception) {
            PovertyCraft.LOGGER.debug("Could not load shop origin icon for {}", namespace, exception);
            return Optional.empty();
        }
    }

    static boolean draw(GuiGraphicsExtractor graphics, String namespace, int x, int y) {
        var icon = get(namespace);
        if (icon.isEmpty()) return false;
        var texture = icon.get();
        graphics.blit(texture.textureView(), texture.sampler(), x, y, 16, 16, 0, 0, 1, 1);
        return true;
    }

    static void clear() {
        icons.values().forEach(icon -> icon.ifPresent(TextureResources::close));
        icons.clear();
    }
}
