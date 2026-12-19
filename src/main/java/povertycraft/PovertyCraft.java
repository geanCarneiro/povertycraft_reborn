package povertycraft;

import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.Commands;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractCraftingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import povertycraft.economy.PriceCatalog;
import povertycraft.economy.VanillaCatalog;
import povertycraft.economy.Wallets;

import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class PovertyCraft implements ModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger("PovertyCraft");
    private static PriceCatalog catalog = PriceCatalog.calculate(Map.of(), List.of());
    private static List<MarketPackets.Offer> offers = List.of();
    private static Map<Identifier, List<MarketPackets.Offer>> offersByItem = Map.of();
    private final Map<UUID, MarketPackets.SalePreview> lastPreviews = new HashMap<>();
    private static final java.util.Set<String> WARNED = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final int OPEN_SHOP_INTERVAL_TICKS = 20;
    private static final int BUY_INTERVAL_TICKS = 2;
    private static final int SELL_INTERVAL_TICKS = 5;
    private static final int OPEN_SHOP = 0, BUY = 1, SELL = 2;
    /** Server tick of each player's last accepted request, per request kind. */
    private static final Map<UUID, long[]> lastRequests = new HashMap<>();

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("povertycraft", path);
    }

    public static String money(long cents) {
        return "$" + java.math.BigDecimal.valueOf(cents, 2).toPlainString();
    }

    @Override
    public void onInitialize() {
        MarketPackets.register();
        AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) ->
                canBreak(player, level.getBlockState(pos)) ? InteractionResult.PASS : InteractionResult.FAIL);
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, entity) -> canBreak(player, state));
        ServerLifecycleEvents.SERVER_STARTED.register(server -> reloadCatalog(server));
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, resources, success) -> {
            if (success) {
                reloadCatalog(server);
            }
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> sendBalance(server, handler.player));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            lastPreviews.remove(handler.player.getUUID());
            lastRequests.remove(handler.player.getUUID());
        });
        ServerTickEvents.END_SERVER_TICK.register(this::updateSalePreviews);
        ServerPlayNetworking.registerGlobalReceiver(MarketPackets.OpenShop.TYPE, (packet, context) -> {
            if (!allowRequest(context.server(), context.player(), OPEN_SHOP, OPEN_SHOP_INTERVAL_TICKS)) return;
            sendBalance(context.server(), context.player());
            ServerPlayNetworking.send(context.player(), new MarketPackets.Offers(offers));
        });
        ServerPlayNetworking.registerGlobalReceiver(MarketPackets.Buy.TYPE,
                (packet, context) -> buy(context.server(), context.player(), packet.stack(), packet.quantity()));
        ServerPlayNetworking.registerGlobalReceiver(MarketPackets.Sell.TYPE,
                (packet, context) -> sellGrid(context.server(), context.player(), packet.containerId()));

        ServerPlayerEvents.AFTER_RESPAWN.register((previous, player, alive) -> {
            var server = player.level().getServer();
            if (!alive) {
                var wallets = Wallets.get(server);
                long balance = wallets.balance(player.getUUID());
                int retainedFifths = 5 - player.level().getDifficulty().getId();
                long retained = balance / 5 * retainedFifths + balance % 5 * retainedFifths / 5;
                wallets.setBalance(player.getUUID(), retained);
            }
            sendBalance(server, player);
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) ->
                dispatcher.register(Commands.literal("povertycraft")
                        .then(Commands.literal("preco")
                                .then(Commands.argument("item", IdentifierArgument.id()).executes(PovertyCraft::showPrice)))));
    }

    /** Survival players need the correct tool for logs and for pickaxe blocks (stone, ores) that require one. */
    public static boolean canBreak(Player player, BlockState state) {
        return canBreakLog(player, state) && canBreakMineral(player, state);
    }

    public static boolean canBreakMineral(Player player, BlockState state) {
        return player.isCreative() || !state.is(BlockTags.MINEABLE_WITH_PICKAXE)
                || !state.requiresCorrectToolForDrops() || player.hasCorrectToolForDrops(state);
    }

    public static boolean canBreakLog(Player player, BlockState state) {
        return !state.is(BlockTags.LOGS) || player.isCreative() || player.getMainHandItem().is(ItemTags.AXES);
    }

    private static int showPrice(CommandContext<CommandSourceStack> context) {
        Identifier item = IdentifierArgument.getId(context, "item");
        var quote = catalog.quote(item.toString());
        if (quote == null) {
            context.getSource().sendFailure(Component.translatable("povertycraft.no_price"));
            return 0;
        }
        var description = Component.translatable("povertycraft.price",
                item.toString(), money(quote.sell()), money(quote.buy()), quote.source());
        if (quote.limitedByPurchaseCost()) {
            description.append(" | ").append(Component.translatable("povertycraft.price_limited"));
        }
        context.getSource().sendSuccess(() -> description, false);
        return 1;
    }

    private static void reloadCatalog(MinecraftServer server) {
        var cache = server.getWorldPath(LevelResource.ROOT).resolve("data/povertycraft/raw_prices.json");
        catalog = VanillaCatalog.load(server.getResourceManager(), cache);
        offers = VanillaCatalog.offers(catalog, server.getResourceManager(), server.registryAccess());
        var indexed = new HashMap<Identifier, List<MarketPackets.Offer>>();
        for (var offer : offers) {
            indexed.computeIfAbsent(offer.item(), ignored -> new ArrayList<>()).add(offer);
        }
        offersByItem = Map.copyOf(indexed);
    }

    private static void sendBalance(MinecraftServer server, ServerPlayer player) {
        if (ServerPlayNetworking.canSend(player, MarketPackets.Balance.TYPE)) {
            ServerPlayNetworking.send(player, new MarketPackets.Balance(Wallets.get(server).balance(player.getUUID())));
        }
    }

    /** Drops requests that arrive sooner than {@code minimumTicks} after the player's previous accepted one of that kind. */
    private static boolean allowRequest(MinecraftServer server, ServerPlayer player, int kind, int minimumTicks) {
        long now = server.getTickCount();
        var last = lastRequests.computeIfAbsent(player.getUUID(), ignored -> {
            var initial = new long[3];
            java.util.Arrays.fill(initial, Long.MIN_VALUE);
            return initial;
        });
        if (last[kind] != Long.MIN_VALUE && now >= last[kind] && now - last[kind] < minimumTicks) {
            return false;
        }
        last[kind] = now;
        return true;
    }

    private static void buy(MinecraftServer server, ServerPlayer player, ItemStack requested, int quantity) {
        if (!allowRequest(server, player, BUY, BUY_INTERVAL_TICKS)) return;
        if (requested.isEmpty() || requested.getCount() != 1 || quantity < 1 || quantity > 2304 || !player.isAlive()) {
            return;
        }
        var id = BuiltInRegistries.ITEM.getKey(requested.getItem());
        var offer = offersByItem.getOrDefault(id, List.of()).stream()
                .filter(entry -> ItemStack.isSameItemSameComponents(entry.stack(), requested)).findFirst().orElse(null);
        if (offer == null) return;
        long total;
        try {
            total = Math.multiplyExact(offer.cost(), quantity);
        } catch (ArithmeticException exception) {
            return;
        }
        var wallets = Wallets.get(server);
        long balance = wallets.balance(player.getUUID());
        if (balance < total) {
            message(player, "povertycraft.insufficient_balance");
            return;
        }
        var inventory = player.getInventory();
        int space = 0;
        for (int slot = 0; slot < 36; slot++) {
            var existing = inventory.getItem(slot);
            if (existing.isEmpty()) space += offer.stack().getMaxStackSize();
            else if (ItemStack.isSameItemSameComponents(existing, offer.stack())) {
                space += Math.max(0, existing.getMaxStackSize() - existing.getCount());
            }
        }
        if (space < quantity) {
            message(player, "povertycraft.inventory_full");
            return;
        }
        int remaining = quantity;
        while (remaining > 0) {
            int batch = Math.min(remaining, offer.stack().getMaxStackSize());
            if (!inventory.add(offer.stack().copyWithCount(batch))) {
                throw new IllegalStateException("Inventory capacity changed during purchase");
            }
            remaining -= batch;
        }
        wallets.setBalance(player.getUUID(), balance - total);
        sendBalance(server, player);
    }

    private static void sellGrid(MinecraftServer server, ServerPlayer player, int containerId) {
        if (!allowRequest(server, player, SELL, SELL_INTERVAL_TICKS)) return;
        if (!(player.containerMenu instanceof AbstractCraftingMenu menu)
                || menu.containerId != containerId || !player.isAlive() || !menu.stillValid(player)) {
            return;
        }
        long total = saleTotal(menu);
        if (total == 0) {
            message(player, "povertycraft.no_sellable_items");
            return;
        }

        var wallets = Wallets.get(server);
        long balance = wallets.balance(player.getUUID());
        if (total < 0 || balance > Long.MAX_VALUE - total) {
            message(player, "povertycraft.balance_limit");
            return;
        }
        for (var slot : menu.getInputGridSlots()) {
            if (salePrice(slot.getItem()) > 0) {
                slot.set(ItemStack.EMPTY);
            }
        }
        wallets.setBalance(player.getUUID(), balance + total);
        menu.broadcastChanges();
        sendBalance(server, player);
        player.sendOverlayMessage(Component.translatable("povertycraft.sold", money(total)));
    }

    private void updateSalePreviews(MinecraftServer server) {
        for (var player : server.getPlayerList().getPlayers()) {
            var playerId = player.getUUID();
            if (!(player.containerMenu instanceof AbstractCraftingMenu menu)
                    || !ServerPlayNetworking.canSend(player, MarketPackets.SalePreview.TYPE)) {
                lastPreviews.remove(playerId);
                continue;
            }
            long total = saleTotal(menu);
            var previous = lastPreviews.get(playerId);
            if (previous == null || previous.containerId() != menu.containerId || previous.cents() != total) {
                var preview = new MarketPackets.SalePreview(menu.containerId, total);
                lastPreviews.put(playerId, preview);
                ServerPlayNetworking.send(player, preview);
            }
        }
    }

    private static long saleTotal(AbstractCraftingMenu menu) {
        try {
            long total = 0;
            for (var slot : menu.getInputGridSlots()) {
                var stack = slot.getItem();
                total = Math.addExact(total, Math.multiplyExact(salePrice(stack), stack.getCount()));
            }
            return total;
        } catch (ArithmeticException exception) {
            // An amount that cannot be represented is neither displayed nor charged.
            return -1;
        }
    }

    /** True for shulker boxes, bundles and other stacks that carry items inside. */
    public static boolean hasContents(ItemStack stack) {
        return !stack.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY).equals(ItemContainerContents.EMPTY)
                || !stack.getOrDefault(DataComponents.BUNDLE_CONTENTS, BundleContents.EMPTY).isEmpty()
                || !stack.getOrDefault(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY).isEmpty();
    }

    public static long salePrice(ItemStack stack) {
        try {
            return computeSalePrice(stack);
        } catch (ArithmeticException exception) {
            // A price that cannot be represented makes the stack unsellable instead of failing the caller (for example the server tick).
            warnOnce("overflow:" + BuiltInRegistries.ITEM.getKey(stack.getItem()),
                    "Price of {} overflows; the item is treated as not sellable", BuiltInRegistries.ITEM.getKey(stack.getItem()));
            return 0;
        }
    }

    /** Logs each distinct problem once per server run, since prices are evaluated every tick. */
    private static void warnOnce(String key, String message, Object argument) {
        if (WARNED.add(key)) {
            LOGGER.warn(message, argument);
        }
    }

    private static long computeSalePrice(ItemStack stack) {
        if (stack.isEmpty()) {
            return 0;
        }
        if (hasContents(stack)) {
            // Selling would destroy the stored items, so such stacks are not sellable.
            warnOnce("contents:" + BuiltInRegistries.ITEM.getKey(stack.getItem()),
                    "A {} with items inside is not sellable; empty it first", BuiltInRegistries.ITEM.getKey(stack.getItem()));
            return 0;
        }
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (stack.is(Items.POTION) || stack.is(Items.SPLASH_POTION) || stack.is(Items.LINGERING_POTION)) {
            return offersByItem.getOrDefault(id, List.of()).stream()
                    .filter(offer -> ItemStack.isSameItemSameComponents(offer.stack(), stack))
                    .mapToLong(MarketPackets.Offer::resale).findFirst().orElse(0);
        }
        if (VanillaCatalog.isFilledBucket(id.toString())) {
            return offersByItem.getOrDefault(id, List.of()).stream().mapToLong(MarketPackets.Offer::resale).findFirst().orElse(0);
        }
        if (stack.is(Items.ENCHANTED_BOOK)) {
            var book = catalog.quote("minecraft:book");
            return book == null || stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY).isEmpty()
                    ? 0 : Math.addExact(book.sell(), VanillaCatalog.enchantmentPremium(stack, catalog));
        }
        var quote = catalog.quote(id.toString());
        if (quote == null) {
            return 0;
        }
        long value = quote.sell();
        if (stack.isDamageableItem() && stack.getMaxDamage() > 0) {
            int maximum = stack.getMaxDamage();
            int remaining = Math.clamp(maximum - stack.getDamageValue(), 0, maximum);
            // 30% residual value plus 70% proportional to remaining durability.
            value = java.math.BigDecimal.valueOf(value).multiply(java.math.BigDecimal.valueOf(30L * maximum + 70L * remaining))
                    .divide(java.math.BigDecimal.valueOf(100L * maximum), 0, java.math.RoundingMode.DOWN).longValueExact();
        }
        return Math.addExact(value, VanillaCatalog.enchantmentPremium(stack, catalog));
    }

    public static void sellOne(MinecraftServer server, Container container, UUID owner) {
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            long value = salePrice(container.getItem(slot));
            if (value == 0) {
                continue;
            }
            var wallets = Wallets.get(server);
            long balance = wallets.balance(owner);
            if (balance > Long.MAX_VALUE - value) {
                return;
            }
            ItemStack removed = container.removeItem(slot, 1);
            if (!removed.isEmpty()) {
                wallets.setBalance(owner, balance + value);
                var player = server.getPlayerList().getPlayer(owner);
                if (player != null) {
                    sendBalance(server, player);
                }
            }
            return;
        }
    }

    private static void message(ServerPlayer player, String key) {
        player.sendOverlayMessage(Component.translatable(key));
    }
}
