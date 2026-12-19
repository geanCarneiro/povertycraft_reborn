package povertycraft.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.AbstractCraftingMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import povertycraft.MarketPackets;
import povertycraft.PovertyCraft;
import povertycraft.economy.PriceCatalog;
import povertycraft.economy.CompatibilityTest;
import povertycraft.economy.RawPriceCacheTest;
import povertycraft.economy.SecurityTest;
import povertycraft.economy.VanillaCatalog;
import povertycraft.economy.Wallets;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

public final class MarketGameTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        verifyPriceBalance();
        try (var world = context.worldBuilder().setUseConsistentSettings(true).create()) {
            var logSell = new AtomicLong();
            var dirtSell = new AtomicLong();
            var plankBuy = new AtomicLong();
            var tableSell = new AtomicLong();
            world.getServer().runOnServer(game -> {
                var catalog = VanillaCatalog.load(game.getResourceManager());
                if (catalog.quote("minecraft:coal").sell() != 62
                        || catalog.quote("minecraft:diamond").sell() != 20_000
                        || catalog.quote("minecraft:cobblestone").sell() != 31
                        || catalog.quote("minecraft:nether_star").sell() < 50_000
                        || catalog.quote("minecraft:nether_star").sell() > 100_000) {
                    throw new AssertionError("Vanilla rarity references do not match the balance");
                }
                var litter = catalog.quote("minecraft:leaf_litter");
                if (litter == null || litter.sell() <= 0 || litter.sell() >= 500_000 || litter.buy() <= litter.sell()) {
                    throw new AssertionError("Leaf litter lacks a usable natural quote: " + litter);
                }
                for (String id : List.of("pumpkin", "melon", "cactus", "sugar_cane", "bamboo", "cocoa_beans",
                        "sweet_berries", "glow_berries", "kelp", "chorus_fruit")) {
                    var quote = catalog.quote("minecraft:" + id);
                    if (quote == null || quote.sell() <= 0 || quote.sell() >= 10_000) {
                        throw new AssertionError("Renewable source is overpriced: " + id + " " + quote);
                    }
                    PovertyCraft.LOGGER.info("Renewable test {} sell={} buy={} cents", id, quote.sell(), quote.buy());
                }
                var pumpkin = catalog.quote("minecraft:pumpkin");
                var carved = catalog.quote("minecraft:carved_pumpkin");
                var seeds = catalog.quote("minecraft:pumpkin_seeds");
                var lantern = catalog.quote("minecraft:jack_o_lantern");
                if (carved == null || seeds == null || lantern == null || !carved.source().contains("interaction/")
                        || carved.sell() < pumpkin.sell() || seeds.sell() <= 0 || 4 * seeds.sell() > pumpkin.sell() * 5 / 105
                        || carved.sell() + 4 * seeds.sell() > pumpkin.buy() || lantern.sell() <= carved.sell()) {
                    throw new AssertionError("Pumpkin carving balance failed: " + List.of(pumpkin, carved, seeds, lantern));
                }
                PovertyCraft.LOGGER.info("Pumpkin carving test: pumpkin={}, carved={}, seeds={}, lantern={}", pumpkin, carved, seeds, lantern);
                var copper = catalog.quote("minecraft:copper_block");
                var copperIngot = catalog.quote("minecraft:copper_ingot");
                for (String id : List.of("exposed_copper", "weathered_copper", "oxidized_copper")) {
                    var quote = catalog.quote("minecraft:" + id);
                    if (copper == null || copperIngot == null || quote == null || quote.sell() != copper.sell()
                            || quote.buy() != copper.buy() || copper.sell() < copperIngot.sell() * 8) {
                        throw new AssertionError("Copper oxidation produced an invalid quote: " + id + " " + quote);
                    }
                }
                for (String form : List.of("copper_bulb", "copper_lantern")) {
                    var base = catalog.quote("minecraft:" + form);
                    var oxidized = catalog.quote("minecraft:oxidized_" + form);
                    var waxed = catalog.quote("minecraft:waxed_" + form);
                    if (base == null || oxidized == null || waxed == null || base.sell() != oxidized.sell()
                            || waxed.sell() < base.sell()) {
                        throw new AssertionError("Copper form lost its material value: " + form + " " + base + " " + oxidized + " " + waxed);
                    }
                }
                if (catalog.quote("minecraft:dead_bush").sell() != 500_000) {
                    throw new AssertionError("A source supplied by another namespace was ignored");
                }
                for (String id : List.of("poppy", "wheat", "blaze_rod", "spider_eye", "obsidian", "apple", "amethyst_shard",
                        "wither_skeleton_skull", "breeze_rod", "angler_pottery_sherd", "crimson_stem")) {
                    var quote = catalog.quote("minecraft:" + id);
                    if (quote == null || quote.sell() <= 0 || quote.sell() >= 500_000) {
                        throw new AssertionError("Missing usable natural source for " + id + ": " + quote);
                    }
                    PovertyCraft.LOGGER.info("Natural test {} sell={} cents", id, quote.sell());
                }
                if (catalog.quote("minecraft:poppy").sell() >= 10_000) {
                    throw new AssertionError("Common flowers were priced as extremely rare");
                }
                if (catalog.quote("minecraft:apple").sell() >= 10_000
                        || catalog.quote("minecraft:amethyst_shard").sell() >= 10_000
                        || 3 * catalog.quote("minecraft:wither_skeleton_skull").sell() >= catalog.quote("minecraft:nether_star").sell()) {
                    throw new AssertionError("Renewable or summoning sources violate the reference balance");
                }
                var concrete = catalog.quote("minecraft:black_concrete");
                var powder = catalog.quote("minecraft:black_concrete_powder");
                if (concrete == null || powder == null || Math.abs(concrete.sell() - powder.sell() * 1.05) > 2) {
                    throw new AssertionError("Concrete was not priced from its powder: " + concrete);
                }
                for (var family : List.of(
                        List.of("oak_log", "acacia_log", "birch_log", "jungle_log", "mangrove_log", "pale_oak_log", "poplar_log"),
                        List.of("oak_planks", "acacia_planks", "birch_planks", "jungle_planks", "bamboo_planks"),
                        List.of("white_wool", "red_wool", "blue_wool", "black_wool"),
                        List.of("white_wool_stairs", "red_wool_stairs", "blue_wool_stairs"),
                        List.of("sand", "red_sand"),
                        List.of("copper_block", "exposed_copper", "weathered_copper", "oxidized_copper"),
                        List.of("oak_pressure_plate", "acacia_pressure_plate", "crimson_pressure_plate"))) {
                    var reference = catalog.quote("minecraft:" + family.getFirst());
                    for (String item : family) {
                        var quote = catalog.quote("minecraft:" + item);
                        if (reference == null || quote == null || reference.sell() != quote.sell() || reference.buy() != quote.buy()) {
                            throw new AssertionError("Unequal prices within " + family + ": " + item + " " + quote);
                        }
                    }
                }
                if (catalog.quote("minecraft:wooden_pickaxe").buy() == catalog.quote("minecraft:diamond_pickaxe").buy()
                        || catalog.quote("minecraft:stone_pressure_plate").buy() == catalog.quote("minecraft:oak_pressure_plate").buy()) {
                    throw new AssertionError("Functional variants lost their distinct prices");
                }
                logSell.set(catalog.quote("minecraft:oak_log").sell());
                dirtSell.set(catalog.quote("minecraft:dirt").sell());
                plankBuy.set(catalog.quote("minecraft:oak_planks").buy());
                tableSell.set(catalog.quote("minecraft:crafting_table").sell());
                if (catalog.quote("minecraft:oak_planks").sell() >= logSell.get()) {
                    throw new AssertionError("Plank pricing was not derived from the log yield");
                }
                RawPriceCacheTest.verify(game.getResourceManager(), game.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT));
                CompatibilityTest.verify(game.getResourceManager(), game.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT));
                SecurityTest.verify(game, game.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT));
                for (var item : List.of(Items.WOODEN_PICKAXE, Items.STONE_PICKAXE, Items.DIAMOND_PICKAXE)) {
                    var stack = new ItemStack(item);
                    var id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).toString();
                    // Revenue per use: coal and cobblestone mixed by the supply ratio (1 : 4).
                    long target = stack.getMaxDamage() * (62L + 4 * catalog.quote("minecraft:cobblestone").sell()) * 10 / (5 * 11);
                    // The diamond pickaxe is already above the target through its ingredients.
                    if (catalog.quote(id).buy() < target || (item != Items.DIAMOND_PICKAXE && catalog.quote(id).buy() != target)) {
                        throw new AssertionError(id + " expected purchase target " + target + ", got " + catalog.quote(id));
                    }
                    if (stack.getMaxDamage() * catalog.quote("minecraft:cobblestone").sell() >= catalog.quote(id).buy()) {
                        throw new AssertionError(id + " can pay for itself with cobblestone");
                    }
                }
                for (var item : List.of(Items.WOODEN_AXE, Items.STONE_AXE, Items.IRON_AXE, Items.WOODEN_SHOVEL, Items.STONE_SHOVEL,
                        Items.DIAMOND_SHOVEL, Items.WOODEN_HOE, Items.IRON_HOE)) {
                    var stack = new ItemStack(item);
                    var id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).toString();
                    long target = stack.getMaxDamage() * 62L * 10 / 11;
                    if (catalog.quote(id).buy() < target) {
                        throw new AssertionError(id + " is cheaper than its purchase target " + target + ": " + catalog.quote(id));
                    }
                    // Only the axe may finance itself; shovels and hoes follow the pickaxe rule.
                    if (!id.endsWith("_axe") && stack.getMaxDamage() * catalog.quote("minecraft:dirt").sell() >= catalog.quote(id).buy()) {
                        throw new AssertionError(id + " can pay for itself with dirt");
                    }
                }
                for (String plant : List.of("rose_bush", "lilac", "peony", "short_grass", "fern", "lily_pad", "sunflower")) {
                    var quote = catalog.quote("minecraft:" + plant);
                    if (quote == null || quote.sell() >= 10_000) {
                        throw new AssertionError("Instant-break plant " + plant + " is overpriced: " + quote);
                    }
                }
                if (catalog.quote("minecraft:wheat_seeds").sell() != catalog.quote("minecraft:wheat").sell()
                        || catalog.quote("minecraft:tall_grass").sell() != catalog.quote("minecraft:short_grass").sell()
                        || catalog.quote("minecraft:large_fern").sell() != catalog.quote("minecraft:fern").sell()) {
                    throw new AssertionError("Seeds and tall plants must take the price of their product");
                }
                // Mob drops follow the effort to deal with the mob, including what it produces alive.
                long blazeRod = catalog.quote("minecraft:blaze_rod").sell();
                if (blazeRod <= catalog.quote("minecraft:gunpowder").sell()
                        || catalog.quote("minecraft:sculk_catalyst").sell() <= catalog.quote("minecraft:totem_of_undying").sell()
                        || catalog.quote("minecraft:egg").sell() >= blazeRod
                        || catalog.quote("minecraft:torchflower").sell() >= 500_000
                        || catalog.quote("minecraft:torchflower").sell() <= catalog.quote("minecraft:poppy").sell() * 100
                        || catalog.quote("minecraft:totem_of_undying").sell() >= 500_000) {
                    throw new AssertionError("Mob drop effort ordering failed");
                }
                if (catalog.quote("minecraft:torchflower").sell() <= catalog.quote("minecraft:poppy").sell()
                        || catalog.quote("minecraft:pitcher_plant").sell() <= catalog.quote("minecraft:poppy").sell()) {
                    throw new AssertionError("Rare sniffer plants lost their rarity");
                }
                long goldBuy = catalog.quote("minecraft:golden_pickaxe").buy();
                long woodBuy = catalog.quote("minecraft:wooden_pickaxe").buy();
                long goldStone = new ItemStack(Items.GOLDEN_PICKAXE).getMaxDamage() * 31L;
                if (goldBuy < woodBuy || goldBuy <= goldStone) {
                    throw new AssertionError("Golden pickaxe bypasses the initial stone balance");
                }
                var player = game.getPlayerList().getPlayers().getFirst();
                var held = player.getMainHandItem().copy();
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                if (player.isCreative() || PovertyCraft.canBreakLog(player, Blocks.OAK_LOG.defaultBlockState())) {
                    throw new AssertionError("Survival players can break logs by hand");
                }
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_PICKAXE));
                if (PovertyCraft.canBreakLog(player, Blocks.STRIPPED_OAK_LOG.defaultBlockState())) {
                    throw new AssertionError("An incorrect tool can collect logs");
                }
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WOODEN_AXE));
                if (!PovertyCraft.canBreakLog(player, Blocks.OAK_LOG.defaultBlockState())
                        || !PovertyCraft.canBreakLog(player, Blocks.STRIPPED_OAK_LOG.defaultBlockState())) {
                    throw new AssertionError("An axe cannot collect logs");
                }
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                if (PovertyCraft.canBreak(player, Blocks.STONE.defaultBlockState())
                        || PovertyCraft.canBreak(player, Blocks.DIAMOND_ORE.defaultBlockState())
                        || !PovertyCraft.canBreak(player, Blocks.DIRT.defaultBlockState())) {
                    throw new AssertionError("Hand mining rules for stone, ore and dirt are wrong");
                }
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WOODEN_PICKAXE));
                if (!PovertyCraft.canBreak(player, Blocks.STONE.defaultBlockState())
                        || PovertyCraft.canBreak(player, Blocks.DIAMOND_ORE.defaultBlockState())) {
                    throw new AssertionError("Pickaxe tier rules for stone and diamond ore are wrong");
                }
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_PICKAXE));
                if (!PovertyCraft.canBreak(player, Blocks.DIAMOND_ORE.defaultBlockState())) {
                    throw new AssertionError("An iron pickaxe cannot mine diamond ore");
                }
                player.setItemInHand(InteractionHand.MAIN_HAND, held);
                var pick = new ItemStack(Items.DIAMOND_PICKAXE);
                long newPrice = PovertyCraft.salePrice(pick);
                pick.setDamageValue(pick.getMaxDamage() / 2);
                long expected = newPrice * (30L * pick.getMaxDamage() + 70L * (pick.getMaxDamage() - pick.getDamageValue()))
                        / (100L * pick.getMaxDamage());
                if (PovertyCraft.salePrice(pick) != expected || expected >= newPrice) {
                    throw new AssertionError("Damaged equipment does not use the durability formula");
                }
                var offers = VanillaCatalog.offers(catalog, game.getResourceManager(), game.registryAccess());
                var oakOffer = offers.stream().filter(o -> o.stack().is(Items.OAK_LOG)).findFirst().orElseThrow();
                var acaciaOffer = offers.stream().filter(o -> o.stack().is(Items.ACACIA_LOG)).findFirst().orElseThrow();
                var woodPick = offers.stream().filter(o -> o.stack().is(Items.WOODEN_PICKAXE)).findFirst().orElseThrow();
                var diamondPick = offers.stream().filter(o -> o.stack().is(Items.DIAMOND_PICKAXE)).findFirst().orElseThrow();
                if (oakOffer.family().isEmpty() || !oakOffer.family().equals(acaciaOffer.family())
                        || woodPick.family().isEmpty() || !woodPick.family().equals(diamondPick.family())) {
                    throw new AssertionError("Catalog variants do not share their family");
                }
                for (var items : List.of(
                        List.of("oak_log", "crimson_stem"),
                        List.of("stone_pressure_plate", "oak_pressure_plate"),
                        List.of("copper_block", "waxed_oxidized_copper"),
                        List.of("white_wool", "red_wool"))) {
                    var first = offers.stream().filter(o -> o.item().getPath().equals(items.getFirst())).findFirst().orElseThrow();
                    var second = offers.stream().filter(o -> o.item().getPath().equals(items.getLast())).findFirst().orElseThrow();
                    if (first.family().isEmpty() || !first.family().equals(second.family())) {
                        throw new AssertionError("Automatic visual grouping failed for " + items);
                    }
                    var quote = catalog.quote(second.item().toString());
                    if (quote == null || quote.buy() != second.cost() || quote.sell() != second.resale()) {
                        throw new AssertionError("Visual grouping changed the price of " + second.item());
                    }
                }
                var pickOrder = List.of(Items.GOLDEN_PICKAXE, Items.WOODEN_PICKAXE, Items.STONE_PICKAXE,
                        Items.COPPER_PICKAXE, Items.IRON_PICKAXE, Items.DIAMOND_PICKAXE, Items.NETHERITE_PICKAXE);
                int previousRank = -1;
                for (var item : pickOrder) {
                    var offer = offers.stream().filter(o -> o.stack().is(item)).findFirst().orElseThrow();
                    if (!offer.family().equals(woodPick.family()) || offer.variantOrder() <= previousRank) {
                        throw new AssertionError("Invalid mining progression for " + offer.item() + ": " + offer.variantOrder());
                    }
                    previousRank = offer.variantOrder();
                }
                var ironAxe = offers.stream().filter(o -> o.stack().is(Items.IRON_AXE)).findFirst().orElseThrow();
                var goldAxe = offers.stream().filter(o -> o.stack().is(Items.GOLDEN_AXE)).findFirst().orElseThrow();
                var woodAxe = offers.stream().filter(o -> o.stack().is(Items.WOODEN_AXE)).findFirst().orElseThrow();
                if (ironAxe.variantOrder() != 0 || goldAxe.variantOrder() != 1 || woodAxe.variantOrder() <= 1) {
                    throw new AssertionError("Configured variant preferences were not applied");
                }
                for (String animal : List.of("horse", "nautilus")) {
                    var materials = animal.equals("horse")
                            ? List.of("leather", "copper", "iron", "golden", "diamond", "netherite")
                            : List.of("copper", "iron", "golden", "diamond", "netherite");
                    int rank = -1;
                    for (String material : materials) {
                        String id = material + "_" + animal + "_armor";
                        var offer = offers.stream().filter(o -> o.item().getPath().equals(id)).findFirst().orElseThrow();
                        var quote = catalog.quote(offer.item().toString());
                        if (!offer.family().equals("povertycraft:" + animal + "_armor") || offer.variantOrder() <= rank
                                || quote == null || quote.buy() != offer.cost() || quote.sell() != offer.resale()) {
                            throw new AssertionError("Invalid body armor grouping or order for " + id + ": " + offer);
                        }
                        rank = offer.variantOrder();
                    }
                }
                var cart = offers.stream().filter(o -> o.stack().is(Items.MINECART)).findFirst().orElseThrow();
                var chestCart = offers.stream().filter(o -> o.stack().is(Items.CHEST_MINECART)).findFirst().orElseThrow();
                var rail = offers.stream().filter(o -> o.stack().is(Items.RAIL)).findFirst().orElseThrow();
                var poweredRail = offers.stream().filter(o -> o.stack().is(Items.POWERED_RAIL)).findFirst().orElseThrow();
                if (cart.family().isEmpty() || !cart.family().equals(chestCart.family()) || chestCart.cost() <= cart.cost()
                        || rail.family().isEmpty() || !rail.family().equals(poweredRail.family()) || rail.cost() == poweredRail.cost()) {
                    throw new AssertionError("Minecart or rail variants have invalid catalog prices");
                }
                boolean waterBucket = offers.stream().anyMatch(o -> o.stack().is(Items.WATER_BUCKET)
                        && o.resale() == catalog.quote("minecraft:bucket").sell());
                boolean enchantedBook = offers.stream().anyMatch(o -> o.stack().is(Items.ENCHANTED_BOOK)
                        && !o.stack().getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY).isEmpty());
                boolean strength = offers.stream().anyMatch(o -> o.stack().is(Items.POTION)
                        && o.stack().getOrDefault(DataComponents.POTION_CONTENTS, net.minecraft.world.item.alchemy.PotionContents.EMPTY)
                        .potion().map(p -> p.is(net.minecraft.resources.Identifier.parse("minecraft:strength"))).orElse(false));
                if (!waterBucket || !enchantedBook || !strength) {
                    throw new AssertionError("Missing bucket, enchanted book or brewed potion offer");
                }
                for (String item : List.of("coal", "diamond", "ancient_debris", "nether_star", "wooden_pickaxe",
                        "stone_pickaxe", "golden_pickaxe", "iron_pickaxe", "diamond_pickaxe", "netherite_pickaxe")) {
                    var quote = catalog.quote("minecraft:" + item);
                    if (quote == null) {
                        throw new AssertionError("Missing quote for " + item);
                    }
                    PovertyCraft.LOGGER.info("Balance test {} sell={} buy={} cents", item, quote.sell(), quote.buy());
                }
                for (String item : List.of("wooden_axe", "wooden_shovel", "stone_axe", "stone_shovel", "oak_log", "oak_planks",
                        "stick", "dirt", "sand", "gravel", "short_grass", "tall_grass", "dandelion", "poppy", "wheat_seeds",
                        "oak_sapling", "oak_leaves", "flint", "string", "feather", "leather", "beef", "porkchop", "bone",
                        "rotten_flesh", "sugar_cane", "sweet_berries", "cactus", "apple", "clay_ball", "snowball",
                        "seagrass", "kelp", "lily_pad", "vine", "fern", "egg", "gunpowder", "spider_eye", "ender_pearl", "blaze_rod", "ghast_tear", "breeze_rod", "shulker_shell", "phantom_membrane", "totem_of_undying", "saddle", "sculk_catalyst", "torchflower", "torchflower_seeds", "pitcher_plant", "pitcher_pod", "armadillo_scute", "turtle_scute", "slime_ball", "iron_ingot", "wither_skeleton_skull", "nether_star", "elder_guardian_spawn_egg", "mutton", "prismarine_shard", "ink_sac", "glowstone_dust")) {
                    var quote = catalog.quote("minecraft:" + item);
                    PovertyCraft.LOGGER.info("Start test {} {}", item, quote == null ? "no quote"
                            : "sell=" + quote.sell() + " buy=" + quote.buy() + " source=" + quote.source());
                }
            });
            context.getInput().pressKey(InputConstants.KEY_E);
            context.waitForScreen(InventoryScreen.class);
            verifySalePanel(context);
            waitForSalePreview(context, "$0.00");
            var server = world.getServer();
            server.runOnServer(game -> {
                var player = game.getPlayerList().getPlayers().getFirst();
                var menu = player.inventoryMenu;
                menu.getInputGridSlots().getFirst().set(new ItemStack(Items.OAK_LOG, 8));
                menu.getInputGridSlots().get(1).set(new ItemStack(Items.DIRT, 2));
                if (menu.getResultSlot().hasItem()) {
                    throw new AssertionError("The inventory grid can still craft planks");
                }
                menu.broadcastChanges();
            });
            waitForSalePreview(context, PovertyCraft.money(8 * logSell.get() + 2 * dirtSell.get()));
            server.runOnServer(game -> {
                var menu = game.getPlayerList().getPlayers().getFirst().inventoryMenu;
                menu.getInputGridSlots().get(1).set(ItemStack.EMPTY);
                menu.broadcastChanges();
            });
            long afterLogs = 8 * logSell.get();
            waitForSalePreview(context, PovertyCraft.money(afterLogs));
            context.takeScreenshot("povertycraft-inventory");
            context.clickScreenButton("povertycraft.sell");
            context.waitFor(client -> PovertyCraftClient.balance() == afterLogs);
            waitForSalePreview(context, "$0.00");
            context.runOnClient(client -> {
                if (!PovertyCraftClient.balanceText().getString().equals(PovertyCraft.money(afterLogs))) {
                    throw new AssertionError("The balance label is not just the amount");
                }
            });
            context.runOnClient(client -> client.gui.setScreen(null));
            context.getInput().pressKey(InputConstants.KEY_R);
            context.waitForScreen(ShopScreen.class);
            context.runOnClient(client -> {
                verifyShopOrder();
                var shop = (ShopScreen) client.gui.screen();
                verifyCreativeFilters(client, shop);
                var before = shopOfferLabels(shop);
                if (!shop.mouseScrolled(shop.width / 2.0, shop.height / 2.0, 0, -1)
                        || before.equals(shopOfferLabels(shop))) {
                    throw new AssertionError("Shop scrolling did not change the visible offers");
                }
                shop.mouseScrolled(shop.width / 2.0, shop.height / 2.0, 0, 1);
                if (!before.equals(shopOfferLabels(shop))) {
                    throw new AssertionError("Shop scrolling did not restore the first offers");
                }
            });
            context.takeScreenshot("povertycraft-shop");

            context.runOnClient(client -> ClientPlayNetworking.send(
                    new MarketPackets.Buy(Identifier.withDefaultNamespace("oak_planks"))));
            long afterPurchase = afterLogs - plankBuy.get();
            context.waitFor(client -> PovertyCraftClient.balance() == afterPurchase);
            server.runOnServer(game -> {
                var player = game.getPlayerList().getPlayers().getFirst();
                if (!player.getInventory().contains(new ItemStack(Items.OAK_PLANKS))) {
                    throw new AssertionError("Purchase did not deliver the item");
                }
                if (player.inventoryMenu.getInputGridSlots().getFirst().hasItem()) {
                    throw new AssertionError("Sale left the logs in the grid");
                }
                var level = player.level();
                BlockPos pos = player.blockPosition().east(2);
                var state = Blocks.CRAFTER.defaultBlockState();
                level.setBlockAndUpdate(pos, state);
                Blocks.CRAFTER.setPlacedBy(level, pos, state, player, new ItemStack(Items.CRAFTER));
                var crafter = (CrafterBlockEntity) level.getBlockEntity(pos);
                if (crafter == null) {
                    throw new AssertionError("Placed crafter has no block entity");
                }
                crafter.setItem(0, new ItemStack(Items.DIRT, 2));
            });
            long afterAutoSale = afterPurchase + 2 * dirtSell.get();
            server.waitFor(game -> {
                var player = game.getPlayerList().getPlayers().getFirst();
                return Wallets.get(game).balance(player.getUUID()) == afterAutoSale;
            });
            context.waitFor(client -> PovertyCraftClient.balance() == afterAutoSale);
            context.runOnClient(client -> client.gui.setScreen(null));
            server.runOnServer(game -> {
                var player = game.getPlayerList().getPlayers().getFirst();
                var level = player.level();
                BlockPos pos = player.blockPosition().west(2);
                level.setBlockAndUpdate(pos, Blocks.CRAFTING_TABLE.defaultBlockState());
                player.openMenu(new SimpleMenuProvider((id, inventory, owner) ->
                        new CraftingMenu(id, inventory, ContainerLevelAccess.create(level, pos)), Component.literal("Crafting")));
                var menu = (CraftingMenu) player.containerMenu;
                menu.getInputGridSlots().getFirst().set(new ItemStack(Items.CRAFTING_TABLE));
                if (menu.getResultSlot().hasItem()) {
                    throw new AssertionError("The workbench still produces a crafting result");
                }
                menu.broadcastChanges();
            });
            context.waitForScreen(CraftingScreen.class);
            verifySalePanel(context);
            waitForSalePreview(context, PovertyCraft.money(tableSell.get()));
            context.runOnClient(client -> {
                if (!PovertyCraftClient.balanceText().getString().equals(PovertyCraft.money(afterAutoSale))) {
                    throw new AssertionError("The wallet must stay separate from the sale preview");
                }
            });
            context.takeScreenshot("povertycraft-sell");
            context.clickScreenButton("povertycraft.sell");
            context.waitFor(client -> PovertyCraftClient.balance() == afterAutoSale + tableSell.get());
            waitForSalePreview(context, "$0.00");

            server.runOnServer(game -> {
                var player = game.getPlayerList().getPlayers().getFirst();
                Wallets.get(game).setBalance(player.getUUID(), 1_000_000);
            });
            context.runOnClient(client -> client.gui.setScreen(null));
            context.getInput().pressKey(InputConstants.KEY_R);
            context.waitForScreen(ShopScreen.class);
            context.waitFor(client -> PovertyCraftClient.balance() == 1_000_000);
            context.runOnClient(client -> {
                var search = Screens.getWidgets(client.gui.screen()).stream().filter(EditBox.class::isInstance)
                        .map(EditBox.class::cast).findFirst().orElseThrow();
                search.setValue("oak_log");
            });
            context.clickScreenButton("Log  ›");
            context.clickScreenButton("›");
            context.clickScreenButton("‹");
            context.clickScreenButton("povertycraft.back");
            context.runOnClient(client -> {
                var search = Screens.getWidgets(client.gui.screen()).stream().filter(EditBox.class::isInstance)
                        .map(EditBox.class::cast).findFirst().orElseThrow();
                search.setValue("chest_minecart");
            });
            context.clickScreenButton("Minecart  ›");
            context.takeScreenshot("povertycraft-minecart");
            context.clickScreenButton("povertycraft.back");
            context.runOnClient(client -> {
                var search = Screens.getWidgets(client.gui.screen()).stream().filter(EditBox.class::isInstance)
                        .map(EditBox.class::cast).findFirst().orElseThrow();
                search.setValue("");
            });
            context.runOnClient(client -> {
                var screen = client.gui.screen();
                var search = Screens.getWidgets(screen).stream().filter(EditBox.class::isInstance)
                        .map(EditBox.class::cast).findFirst().orElseThrow();
                search.setValue("enchanted_book");
            });
            context.clickScreenButton("Enchanted Books  ›");
            context.takeScreenshot("povertycraft-shop-selection");
            context.clickScreenButton("+1");
            context.clickScreenButton("povertycraft.buy");
            context.waitFor(client -> PovertyCraftClient.balance() < 1_000_000);
            server.waitFor(game -> {
                var player = game.getPlayerList().getPlayers().getFirst();
                int count = 0;
                for (int i = 0; i < 36; i++) {
                    var stack = player.getInventory().getItem(i);
                    if (stack.is(Items.ENCHANTED_BOOK) && !stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY).isEmpty()) {
                        count += stack.getCount();
                    }
                }
                return count == 2;
            });
            verifyPurchaseRateLimit(context, server);
            verifyOpenShopRateLimit(context);
            verifySellRules(context, server);
        }
    }

    /** Pressing R every tick must open the shop only once per interval. */
    private static void verifyOpenShopRateLimit(ClientGameTestContext context) {
        context.runOnClient(client -> client.gui.setScreen(null));
        var opened = new java.util.concurrent.atomic.AtomicInteger();
        net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (screen instanceof ShopScreen) opened.incrementAndGet();
        });
        for (int i = 0; i < 30; i++) {
            context.runOnClient(client -> ClientPlayNetworking.send(new MarketPackets.OpenShop()));
            context.waitTick();
        }
        context.waitTicks(10);
        if (opened.get() < 1 || opened.get() > 4) {
            throw new AssertionError("Open-shop rate limit: 30 requests in 30 ticks opened the shop " + opened.get() + " times");
        }
        context.runOnClient(client -> client.gui.setScreen(null));
    }

    /** Containers with items inside stay in the grid, and sell requests are rate limited. */
    private static void verifySellRules(ClientGameTestContext context,
                                        net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext server) {
        var dirt = new AtomicLong();
        var containerId = new java.util.concurrent.atomic.AtomicInteger();
        server.runOnServer(game -> {
            var player = game.getPlayerList().getPlayers().getFirst();
            player.closeContainer();
            player.getInventory().clearContent();
            Wallets.get(game).setBalance(player.getUUID(), 0);
            dirt.set(PovertyCraft.salePrice(new ItemStack(Items.DIRT)));
            containerId.set(player.inventoryMenu.containerId);
            var filled = new ItemStack(Items.SHULKER_BOX);
            filled.set(DataComponents.CONTAINER, net.minecraft.world.item.component.ItemContainerContents.fromItems(
                    List.of(new ItemStack(Items.DIAMOND, 3))));
            var grid = player.inventoryMenu.getInputGridSlots();
            grid.get(0).set(filled);
            grid.get(1).set(new ItemStack(Items.DIRT, 2));
            player.inventoryMenu.broadcastChanges();
        });
        context.waitTicks(10);
        context.runOnClient(client -> ClientPlayNetworking.send(new MarketPackets.Sell(containerId.get())));
        server.waitFor(game -> Wallets.get(game).balance(game.getPlayerList().getPlayers().getFirst().getUUID()) == 2 * dirt.get());
        server.runOnServer(game -> {
            var grid = game.getPlayerList().getPlayers().getFirst().inventoryMenu.getInputGridSlots();
            if (!grid.get(1).getItem().isEmpty() || grid.get(0).getItem().getCount() != 1 || !PovertyCraft.hasContents(grid.get(0).getItem())) {
                throw new AssertionError("Selling the grid must take the dirt and leave the shulker box with its contents");
            }
            grid.get(0).set(ItemStack.EMPTY);
        });

        context.waitTicks(10);
        for (int i = 0; i < 30; i++) {
            server.runOnServer(game -> {
                var slot = game.getPlayerList().getPlayers().getFirst().inventoryMenu.getInputGridSlots().getFirst();
                if (slot.getItem().isEmpty()) slot.set(new ItemStack(Items.DIRT));
            });
            context.runOnClient(client -> ClientPlayNetworking.send(new MarketPackets.Sell(containerId.get())));
            context.waitTick();
        }
        context.waitTicks(10);
        server.runOnServer(game -> {
            long sold = (Wallets.get(game).balance(game.getPlayerList().getPlayers().getFirst().getUUID()) - 2 * dirt.get()) / dirt.get();
            if (sold < 1 || sold > 12) {
                throw new AssertionError("Sell rate limit: 30 requests in 30 ticks completed " + sold + " sales");
            }
        });
    }

    /** A burst of purchase packets sent at once must not all be honoured. */
    private static void verifyPurchaseRateLimit(ClientGameTestContext context, net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext server) {
        server.runOnServer(game -> {
            var player = game.getPlayerList().getPlayers().getFirst();
            player.getInventory().clearContent();
            Wallets.get(game).setBalance(player.getUUID(), 1_000_000);
        });
        int burst = 20;
        context.runOnClient(client -> {
            for (int i = 0; i < burst; i++) {
                ClientPlayNetworking.send(new MarketPackets.Buy(Identifier.withDefaultNamespace("oak_planks")));
            }
        });
        server.waitFor(game -> game.getPlayerList().getPlayers().getFirst().getInventory().contains(new ItemStack(Items.OAK_PLANKS)));
        context.waitTicks(40);
        server.runOnServer(game -> {
            var inventory = game.getPlayerList().getPlayers().getFirst().getInventory();
            int planks = 0;
            for (int i = 0; i < 36; i++) {
                if (inventory.getItem(i).is(Items.OAK_PLANKS)) planks += inventory.getItem(i).getCount();
            }
            if (planks < 1 || planks > burst / 2) {
                throw new AssertionError("Purchase rate limit: " + burst + " packets delivered " + planks + " planks");
            }
        });
    }

    private static List<String> shopOfferLabels(ShopScreen shop) {
        return Screens.getWidgets(shop).stream().filter(widget -> widget.getClass().getSimpleName().equals("OfferButton")
                        && widget instanceof Button && ((Button) widget).isVisible())
                .map(widget -> ((Button) widget).getMessage().getString()).toList();
    }

    private static void verifyShopOrder() {
        if (!ShopScreen.sortText("AÇÃO").equals(ShopScreen.sortText("acao"))) {
            throw new AssertionError("Shop sorting does not normalize accents and case");
        }
        var a = new ItemStack(Items.APPLE);
        var b = new ItemStack(Items.BREAD);
        var c = new ItemStack(Items.CARROT);
        a.set(DataComponents.CUSTOM_NAME, Component.literal("Árvore"));
        b.set(DataComponents.CUSTOM_NAME, Component.literal("Bala"));
        c.set(DataComponents.CUSTOM_NAME, Component.literal("Zebra"));
        var apple = new MarketPackets.Offer(a, 10, 8);
        var bread = new MarketPackets.Offer(b, 10, 8);
        var carrot = new MarketPackets.Offer(c, 10, 8);
        var expected = List.of(List.of(apple), List.of(bread), List.of(carrot));
        if (!ShopScreen.sortedGroups(List.of(carrot, bread, apple)).equals(expected)
                || !ShopScreen.sortedGroups(List.of(bread, apple, carrot)).equals(expected)) {
            throw new AssertionError("Shop order depends on the input order");
        }
        var first = new MarketPackets.Offer(new ItemStack(Items.GOLDEN_PICKAXE), 10, 8, "povertycraft:pickaxe", "", 0);
        var second = new MarketPackets.Offer(new ItemStack(Items.WOODEN_PICKAXE), 10, 8, "povertycraft:pickaxe", "", 1);
        if (!ShopScreen.sortedGroups(List.of(second, first)).equals(List.of(List.of(first, second)))) {
            throw new AssertionError("Shop variants ignored the server's progression order");
        }
    }

    private static void verifyCreativeFilters(Minecraft client, ShopScreen original) {
        if (ShopOriginIcons.get("fabricloader").isEmpty()
                || ShopOriginIcons.get("povertycraft-test").isPresent()
                || ShopOriginIcons.get("missing-shop-test-mod").isPresent()) {
            throw new AssertionError("Shop origin icons or fallback were not resolved correctly");
        }
        var categorized = new ItemStack(ShopTestContent.categorized);
        var uncategorized = new ItemStack(ShopTestContent.uncategorized);
        var apple = new ItemStack(Items.APPLE);
        var shop = new ShopScreen(List.of(new MarketPackets.Offer(categorized, 10, 8),
                new MarketPackets.Offer(uncategorized, 10, 8), new MarketPackets.Offer(apple, 10, 8)));
        try {
            client.gui.setScreen(shop);
            String tools = BuiltInRegistries.CREATIVE_MODE_TAB.getValueOrThrow(CreativeModeTabs.TOOLS_AND_UTILITIES)
                    .getDisplayName().getString();
            String food = BuiltInRegistries.CREATIVE_MODE_TAB.getValueOrThrow(CreativeModeTabs.FOOD_AND_DRINKS)
                    .getDisplayName().getString();
            if (!hasFilter(shop, false, "Test first") || !hasFilter(shop, false, "Test second") || !hasFilter(shop, false, "Other")) {
                throw new AssertionError("Creative tabs or uncategorized items are missing");
            }
            pressFilter(shop, false, "Test first");
            if (!shopOfferLabels(shop).equals(List.of(categorized.getHoverName().getString()))) {
                throw new AssertionError("A creative tab did not filter its item");
            }
            pressFilter(shop, false, "Test second");
            if (!shopOfferLabels(shop).equals(List.of(categorized.getHoverName().getString()))) {
                throw new AssertionError("An item in multiple creative tabs lost membership");
            }
            pressFilter(shop, true, "PovertyCraft integration test");
            if (!hasFilter(shop, false, tools) || hasFilter(shop, false, food)) {
                throw new AssertionError("Origin did not restrict creative tabs");
            }
            pressFilter(shop, false, tools);
            if (!shopOfferLabels(shop).equals(List.of(categorized.getHoverName().getString()))) {
                throw new AssertionError("A mod item in a vanilla creative tab was lost");
            }
            pressFilter(shop, false, "Other");
            if (!shopOfferLabels(shop).equals(List.of(uncategorized.getHoverName().getString()))) {
                throw new AssertionError("Uncategorized item was not available under Other");
            }
            pressFilter(shop, true, "Minecraft");
            if (hasFilter(shop, false, "Test first") || !shopOfferLabels(shop).equals(List.of(apple.getHoverName().getString()))) {
                throw new AssertionError("A category from another origin was exposed");
            }
        } finally {
            client.gui.setScreen(original);
        }
    }

    private static boolean hasFilter(ShopScreen shop, boolean origin, String label) {
        return findFilter(shop, origin, label) != null;
    }

    private static void pressFilter(ShopScreen shop, boolean origin, String label) {
        var button = findFilter(shop, origin, label);
        if (button == null) throw new AssertionError("Missing filter " + label);
        button.onPress(null);
    }

    private static Button findFilter(ShopScreen shop, boolean origin, String label) {
        for (int attempt = 0; attempt < 40; attempt++) {
            var buttons = Screens.getWidgets(shop).stream().filter(w -> w.getClass().getSimpleName().equals("FilterButton"))
                    .map(Button.class::cast).filter(b -> b.isVisible() && (b.getX() < shop.width / 2) == origin).toList();
            for (var button : buttons) if (button.getMessage().getString().equals(label)) return button;
            if (buttons.isEmpty()) return null;
            var first = buttons.getFirst();
            shop.mouseScrolled(first.getX() + 2, shop.height / 2.0, 0, attempt < 20 ? -1 : 1);
        }
        return null;
    }

    private static void verifyPriceBalance() {
        var carving = PriceCatalog.calculate(Map.of("pumpkin", 359L, "seeds", 4L, "shears", 200L), List.of(
                new PriceCatalog.Recipe("carve", "carved", 1, List.of(new PriceCatalog.Ingredient(List.of("pumpkin"), 1)),
                        5, true, Map.of(), Map.of(), Map.of("seeds", java.math.BigDecimal.valueOf(4)),
                        Map.of("shears", java.math.BigDecimal.ONE.divide(java.math.BigDecimal.valueOf(238), java.math.MathContext.DECIMAL128)))));
        assertPrice(carving, "carved", 361, 452);
        if (carving.quote("carved").sell() + 4 * carving.quote("seeds").sell() > carving.quote("pumpkin").buy()) {
            throw new AssertionError("Carving purchased pumpkins generates a profit");
        }
        var fuelled = PriceCatalog.calculate(Map.of("raw", 100L, "lava", 1000L, "bucket", 400L), List.of(
                new PriceCatalog.Recipe("cook", "cooked", 1, List.of(new PriceCatalog.Ingredient(List.of("raw"), 1)),
                        0, true, Map.of("lava", new java.math.BigDecimal("0.1")), Map.of("lava", "bucket"))));
        assertPrice(fuelled, "cooked", 160, 200);
        var charcoal = PriceCatalog.calculate(Map.of("log", 800L, "coal", 10000L), List.of(
                new PriceCatalog.Recipe("charcoal", "charcoal", 1, List.of(new PriceCatalog.Ingredient(List.of("log"), 1)),
                        0, true, Map.of("coal", new java.math.BigDecimal("0.125"), "charcoal", new java.math.BigDecimal("0.125")), Map.of())));
        assertPrice(charcoal, "charcoal", 914, 1143);
        var boosted = PriceCatalog.calculate(Map.of("raw", 100L), List.of(
                recipe("raw", 1, "tool", 1, 15, false),
                recipe("tool", 1, "upgrade", 1, 15, true)
        ), Map.of("tool", 1000L));
        assertPrice(boosted, "tool", 800, 1000);
        assertPrice(boosted, "upgrade", 920, 1150);
        var catalog = PriceCatalog.calculate(Map.of("trunk", 800L, "ingot", 800L, "raw", 800L, "unit", 1L), List.of(
                recipe("trunk", 1, "plank", 4, 5, false),
                recipe("plank", 4, "workbench", 1, 15, false),
                recipe("ingot", 9, "block", 1, 5, false),
                recipe("block", 1, "ingot", 9, 5, false),
                recipe("raw", 1, "first", 1, 15, true),
                recipe("first", 1, "second", 1, 15, true),
                recipe("second", 1, "third", 1, 15, true),
                recipe("unit", 1, "fragments", 4, 5, true)
        ));
        assertPrice(catalog, "plank", 210, 263);
        assertPrice(catalog, "workbench", 966, 1208);
        assertPrice(catalog, "ingot", 800, 1000);
        assertPrice(catalog, "block", 7200, 9000);
        assertPrice(catalog, "first", 920, 1150);
        assertPrice(catalog, "second", 1000, 1323);
        assertPrice(catalog, "third", 1000, 1521);
        if (!catalog.quote("third").limitedByPurchaseCost() || catalog.quote("fragments").sell() != 0) {
            throw new AssertionError("Bought inputs can generate profit across recipes or fractional outputs");
        }
        var loop = PriceCatalog.calculate(Map.of("a", 100L), List.of(
                recipe("a", 1, "b", 2, 5, true),
                recipe("b", 1, "a", 1, 5, true)
        ));
        if (loop.quote("a").sell() != 0 || loop.quote("b").sell() != 0) {
            throw new AssertionError("A repeatable conversion can generate free money");
        }
    }

    private static PriceCatalog.Recipe recipe(String input, int amount, String output, int count, int percent, boolean playable) {
        return new PriceCatalog.Recipe(input + "_to_" + output, output, count,
                List.of(new PriceCatalog.Ingredient(List.of(input), amount)), percent, playable);
    }

    private static void assertPrice(PriceCatalog catalog, String item, long sell, long buy) {
        var quote = catalog.quote(item);
        if (quote.sell() != sell || quote.buy() != buy) {
            throw new AssertionError(item + " expected " + sell + "/" + buy + ", got " + quote);
        }
    }

    private static void verifySalePanel(ClientGameTestContext context) {
        context.runOnClient(client -> {
            var screen = (AbstractContainerScreen<?>) client.gui.screen();
            var menu = (AbstractCraftingMenu) screen.getMenu();
            if (menu.getResultSlot().isActive()) {
                throw new AssertionError("The unused crafting result is still active");
            }
            var panel = SalePanel.forScreen(screen);
            boolean hasSellControlInPanel = Screens.getWidgets(screen).stream().anyMatch(widget ->
                    widget instanceof Button button && button.getX() == panel.buttonX(screen)
                            && button.getY() == panel.buttonY(screen) && button.getWidth() == panel.buttonWidth());
            if (!hasSellControlInPanel) {
                throw new AssertionError("The Sell button is missing from the sales panel");
            }
        });
    }

    private static void waitForSalePreview(ClientGameTestContext context, String value) {
        context.waitFor(client -> client.gui.screen() instanceof AbstractContainerScreen<?> screen
                && PovertyCraftClient.salePreviewText(screen).getString().equals(value));
    }
}
