package povertycraft.economy;

import com.mojang.serialization.Codec;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import povertycraft.PovertyCraft;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class Wallets extends SavedData {
    private static final Codec<Wallets> CODEC = Codec.unboundedMap(Codec.STRING, Codec.LONG)
            .xmap(Wallets::new, wallets -> Map.copyOf(wallets.balances));
    private static final SavedDataType<Wallets> TYPE =
            new SavedDataType<>(PovertyCraft.id("wallets"), () -> new Wallets(Map.of()), CODEC, null);
    private final Map<String, Long> balances;

    private Wallets(Map<String, Long> balances) {
        this.balances = new HashMap<>(balances);
        // A damaged or edited file must not leave a negative balance that later operations reject.
        this.balances.replaceAll((player, cents) -> {
            if (cents < 0) {
                PovertyCraft.LOGGER.warn("Negative balance for {} reset to zero", player);
                return 0L;
            }
            return cents;
        });
    }

    /** For tests: builds wallets from raw data, as when loaded from disk. */
    static Wallets fromData(Map<String, Long> balances) {
        return new Wallets(balances);
    }

    public static Wallets get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    public long balance(UUID player) {
        return balances.getOrDefault(player.toString(), 0L);
    }

    public void setBalance(UUID player, long cents) {
        if (cents < 0) {
            throw new IllegalArgumentException("Negative balance");
        }
        balances.put(player.toString(), cents);
        setDirty();
    }
}
