package com.example.f4hud.mixin;

import com.example.f4hud.shared.RemoteViewState;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * 1.1.12：让远处机位附近的生物也进「已看见」集合。
 *
 * <p>原版 {@code ChunkMap$TrackedEntity.updatePlayer} 只按玩家本人位置判断距离，
 * 所以小窗飞到远处时那片地形是空的——生物一直在，但服务端从没告诉这个客户端。
 * 这里在 {@code visible} 被写入局部变量时插一手：只要实体落在机位半径内、
 * 机位区块视图也包含它的区块，就当玩家「看得见」它，配对后原版会正常发生成包。
 */
@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public abstract class TrackedEntityMixin {

    private static final double F4HUD_MAX_CAMERA_RADIUS_CHUNKS = 32.0;

    @Shadow
    @Final
    private Entity entity;

    @ModifyVariable(method = "updatePlayer", at = @At(value = "STORE"), index = 10)
    private boolean f4hud$visibleFromCamera(boolean visible, ServerPlayer player) {
        if (visible) {
            return true;
        }
        try {
            if (!(player.level() instanceof ServerLevel level)) {
                return false;
            }
            RemoteViewState.View view = RemoteViewState.current();
            if (!view.active() || view.dimension().isEmpty()) {
                return false;
            }
            if (!level.dimension().location().toString().equals(view.dimension())) {
                return false;
            }
            if (!entity.broadcastToPlayer(player)) {
                return false;
            }
            double radiusChunks = Mth.clamp((double) view.radius(), 2.0, F4HUD_MAX_CAMERA_RADIUS_CHUNKS);
            double maxDistance = (radiusChunks + 1.0) * 16.0;
            double dx = entity.getX() - view.x();
            double dz = entity.getZ() - view.z();
            if (dx * dx + dz * dz > maxDistance * maxDistance) {
                return false;
            }
            return player.getChunkTrackingView().contains(entity.chunkPosition());
        } catch (Throwable t) {
            return false;
        }
    }
}
