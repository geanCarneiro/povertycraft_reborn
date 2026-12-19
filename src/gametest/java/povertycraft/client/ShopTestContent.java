package povertycraft.client;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

public final class ShopTestContent implements ModInitializer {
    static Item categorized, uncategorized;

    @Override
    public void onInitialize() {
        categorized = registerItem("categorized");
        uncategorized = registerItem("uncategorized");
        for (String name : new String[]{"first", "second"}) {
            var tab = FabricCreativeModeTab.builder().title(Component.literal("Test " + name))
                    .icon(() -> new ItemStack(categorized))
                    .displayItems((parameters, output) -> output.accept(categorized)).build();
            Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, id(name), tab);
        }
        CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.TOOLS_AND_UTILITIES)
                .register(output -> output.accept(categorized));
    }

    private static Item registerItem(String name) {
        var id = id(name);
        var key = ResourceKey.create(Registries.ITEM, id);
        return Registry.register(BuiltInRegistries.ITEM, id, new Item(new Item.Properties().setId(key)));
    }

    private static Identifier id(String name) {
        return Identifier.fromNamespaceAndPath("povertycraft-test", name);
    }
}
