package com.example.f4hud.shared;

import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.world.level.ChunkPos;

import java.util.function.Consumer;

/**
 * 1.1.12：把「玩家自己的圆形区块视野」和「远处冻结机位的圆形区块视野」合成一个视图。
 *
 * <p>原版 {@code ChunkMap.updateChunkTracking} 只会给玩家装 {@code ChunkTrackingView.of(玩家区块, 视野)}，
 * 玩家视野外的区块一律 {@code dropChunk}，所以小窗飞得越远，客户端手里的地形越少，最后只剩天空。
 * 这里把机位也当成一名玩家：并集视图里的区块原版会正常推送/保留，
 * {@code ChunkMap.onChunkReadyToSend} 也会在区块生成好之后自动补发。
 */
public final class CameraTrackingView implements ChunkTrackingView {

    private final ChunkPos playerCenter;
    private final int playerRadius;
    private final ChunkPos cameraCenter;
    private final int cameraRadius;

    public CameraTrackingView(ChunkPos playerCenter, int playerRadius, ChunkPos cameraCenter, int cameraRadius) {
        this.playerCenter = playerCenter;
        this.playerRadius = playerRadius;
        this.cameraCenter = cameraCenter;
        this.cameraRadius = cameraRadius;
    }

    public ChunkPos playerCenter() {
        return playerCenter;
    }

    public int playerRadius() {
        return playerRadius;
    }

    public ChunkPos cameraCenter() {
        return cameraCenter;
    }

    public int cameraRadius() {
        return cameraRadius;
    }

    @Override
    public boolean contains(int x, int z, boolean boundaryOnly) {
        return ChunkTrackingView.isWithinDistance(playerCenter.x, playerCenter.z, playerRadius, x, z, boundaryOnly)
                || ChunkTrackingView.isWithinDistance(cameraCenter.x, cameraCenter.z, cameraRadius, x, z, boundaryOnly);
    }

    @Override
    public void forEach(Consumer<ChunkPos> consumer) {
        int minX = Math.min(playerCenter.x - playerRadius - 1, cameraCenter.x - cameraRadius - 1);
        int minZ = Math.min(playerCenter.z - playerRadius - 1, cameraCenter.z - cameraRadius - 1);
        int maxX = Math.max(playerCenter.x + playerRadius + 1, cameraCenter.x + cameraRadius + 1);
        int maxZ = Math.max(playerCenter.z + playerRadius + 1, cameraCenter.z + cameraRadius + 1);
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (contains(x, z, false)) {
                    consumer.accept(new ChunkPos(x, z));
                }
            }
        }
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof CameraTrackingView view)) {
            return false;
        }
        return playerRadius == view.playerRadius
                && cameraRadius == view.cameraRadius
                && playerCenter.equals(view.playerCenter)
                && cameraCenter.equals(view.cameraCenter);
    }

    @Override
    public int hashCode() {
        return (((playerCenter.hashCode() * 31 + playerRadius) * 31 + cameraCenter.hashCode()) * 31 + cameraRadius);
    }

    @Override
    public String toString() {
        return "CameraTrackingView[player=" + playerCenter + "/" + playerRadius
                + ", camera=" + cameraCenter + "/" + cameraRadius + "]";
    }
}
