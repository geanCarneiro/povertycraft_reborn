package povertycraft.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import povertycraft.PovertyCraft;
import povertycraft.economy.CrafterOwner;

import java.util.UUID;

@Mixin(CrafterBlockEntity.class)
public abstract class CrafterEntityMixin implements CrafterOwner {
    @Unique private static final long POVERTYCRAFT_SALE_INTERVAL = 100;
    @Unique private UUID povertycraft$owner;

    @Override
    public void povertycraft$claim(UUID player) {
        if (povertycraft$owner == null) {
            povertycraft$owner = player;
            ((CrafterBlockEntity) (Object) this).setChanged();
        }
    }

    @Inject(method = "saveAdditional", at = @At("TAIL"))
    private void saveOwner(ValueOutput output, CallbackInfo callback) {
        if (povertycraft$owner != null) {
            output.store("povertycraft_owner", UUIDUtil.CODEC, povertycraft$owner);
        }
    }

    @Inject(method = "loadAdditional", at = @At("TAIL"))
    private void loadOwner(ValueInput input, CallbackInfo callback) {
        povertycraft$owner = input.read("povertycraft_owner", UUIDUtil.CODEC).orElse(null);
    }

    @Inject(method = "serverTick", at = @At("HEAD"))
    private static void sellAtInterval(Level level, BlockPos pos, BlockState state, CrafterBlockEntity entity,
                                       CallbackInfo callback) {
        if (level instanceof ServerLevel serverLevel
                && serverLevel.getGameTime() % POVERTYCRAFT_SALE_INTERVAL == Math.floorMod(pos.asLong(), POVERTYCRAFT_SALE_INTERVAL)) {
            UUID owner = ((CrafterEntityMixin) (Object) entity).povertycraft$owner;
            if (owner != null) {
                PovertyCraft.sellOne(serverLevel.getServer(), entity, owner);
            }
        }
    }
}
