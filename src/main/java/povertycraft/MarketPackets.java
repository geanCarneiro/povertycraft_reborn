package povertycraft;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;

import java.util.List;

public final class MarketPackets {
    private MarketPackets() {}

    public static void register() {
        PayloadTypeRegistry.clientboundPlay().register(Balance.TYPE, Balance.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(SalePreview.TYPE, SalePreview.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Offers.TYPE, Offers.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(OpenShop.TYPE, OpenShop.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Buy.TYPE, Buy.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Sell.TYPE, Sell.CODEC);
    }

    public record Balance(long cents) implements CustomPacketPayload {
        public static final Type<Balance> TYPE = new Type<>(PovertyCraft.id("balance"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Balance> CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_LONG, Balance::cents, Balance::new);
        @Override public Type<Balance> type() { return TYPE; }
    }

    public record SalePreview(int containerId, long cents) implements CustomPacketPayload {
        public static final Type<SalePreview> TYPE = new Type<>(PovertyCraft.id("sale_preview"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SalePreview> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, SalePreview::containerId, ByteBufCodecs.VAR_LONG, SalePreview::cents, SalePreview::new);
        @Override public Type<SalePreview> type() { return TYPE; }
    }

    public record Offer(ItemStack stack, long cost, long resale, String family, String familyLabel, int variantOrder) {
        public Offer(ItemStack stack, long cost, long resale) {
            this(stack, cost, resale, "", "", -1);
        }

        public static final StreamCodec<RegistryFriendlyByteBuf, Offer> CODEC =
                StreamCodec.composite(ItemStack.STREAM_CODEC, Offer::stack, ByteBufCodecs.VAR_LONG, Offer::cost,
                        ByteBufCodecs.VAR_LONG, Offer::resale, ByteBufCodecs.STRING_UTF8, Offer::family,
                        ByteBufCodecs.STRING_UTF8, Offer::familyLabel, ByteBufCodecs.VAR_INT, Offer::variantOrder, Offer::new);

        public Identifier item() { return BuiltInRegistries.ITEM.getKey(stack.getItem()); }
    }

    public record Offers(List<Offer> entries) implements CustomPacketPayload {
        public static final Type<Offers> TYPE = new Type<>(PovertyCraft.id("offers"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Offers> CODEC =
                StreamCodec.composite(Offer.CODEC.apply(ByteBufCodecs.list(4096)), Offers::entries, Offers::new);
        @Override public Type<Offers> type() { return TYPE; }
    }

    public record OpenShop() implements CustomPacketPayload {
        public static final Type<OpenShop> TYPE = new Type<>(PovertyCraft.id("open_shop"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenShop> CODEC = StreamCodec.unit(new OpenShop());
        @Override public Type<OpenShop> type() { return TYPE; }
    }

    public record Buy(ItemStack stack, int quantity) implements CustomPacketPayload {
        public Buy(Identifier item) { this(new ItemStack(BuiltInRegistries.ITEM.getValue(item)), 1); }
        public static final Type<Buy> TYPE = new Type<>(PovertyCraft.id("buy"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Buy> CODEC =
                StreamCodec.composite(ItemStack.OPTIONAL_UNTRUSTED_STREAM_CODEC, Buy::stack,
                        ByteBufCodecs.VAR_INT, Buy::quantity, Buy::new);
        @Override public Type<Buy> type() { return TYPE; }
    }

    public record Sell(int containerId) implements CustomPacketPayload {
        public static final Type<Sell> TYPE = new Type<>(PovertyCraft.id("sell"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Sell> CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_INT, Sell::containerId, Sell::new);
        @Override public Type<Sell> type() { return TYPE; }
    }
}
