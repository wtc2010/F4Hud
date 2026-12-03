package com.example.f4hud.mixin;

import com.example.f4hud.server.CameraTracking;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 1.1.12：玩家每跨一个区块，原版会把自己的区块跟踪视图重置成「只有玩家自己」，
 * 于是机位那一带的区块被当成离开视野丢掉——小窗飞得越远越空就是这么来的。
 * 这里在 HEAD 交给 {@link CameraTracking}；它接管了就取消原版逻辑。
 */
@Mixin(ChunkMap.class)
public abstract class ChunkMapMixin {

    @Inject(method = "updateChunkTracking", at = @At("HEAD"), cancellable = true)
    private void f4hud$updateTrackingWithCamera(ServerPlayer player, CallbackInfo ci) {
        if (CameraTracking.apply(player)) {
            ci.cancel();
        }
    }
}
