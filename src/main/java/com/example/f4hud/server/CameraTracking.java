package com.example.f4hud.server;

import com.example.f4hud.F4HudMod;
import com.example.f4hud.shared.CameraTrackingView;
import com.example.f4hud.shared.RemoteViewState;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ClientboundSetChunkCacheCenterPacket;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * 1.1.12：给玩家装上「玩家视野 ∪ 远处机位视野」的区块跟踪视图，并负责收回。
 *
 * <p>所有动作都走公开 API：{@code ChunkMap.getChunkToSend}、
 * {@code ServerGamePacketListenerImpl.chunkSender}、{@code ServerPlayer.setChunkTrackingView}。
 * {@code ChunkMapMixin} 在 {@code updateChunkTracking} 的 HEAD 调 {@link #apply}，
 * 流送器在开窗/关窗时各调一次，保证不用等玩家跨区块就立即生效。
 */
public final class CameraTracking {

    private static final int MIN_RADIUS = 2;
    private static final int MAX_RADIUS = 32;
    private static long lastLogMillis;

    private CameraTracking() {
    }

    /**
     * 把玩家的区块跟踪视图换成并集视图。
     *
     * @return true 表示已经接管（调用方应取消原版逻辑）
     */
    public static boolean apply(ServerPlayer player) {
        RemoteViewState.View view = RemoteViewState.current();
        if (!view.active() || view.dimension().isEmpty()) {
            return false;
        }
        if (!(player.level() instanceof ServerLevel level)) {
            return false;
        }
        if (!level.dimension().location().toString().equals(view.dimension())) {
            return false;
        }
        try {
            ChunkPos playerCenter = player.chunkPosition();
            int serverViewDistance = level.getServer().getPlayerList().getViewDistance();
            int playerRadius = Mth.clamp(player.requestedViewDistance(), MIN_RADIUS, Math.max(MIN_RADIUS, serverViewDistance));
            ChunkPos cameraCenter = new ChunkPos(
                    SectionPos.blockToSectionCoord(view.x()),
                    SectionPos.blockToSectionCoord(view.z()));
            int cameraRadius = Mth.clamp(view.radius(), MIN_RADIUS, MAX_RADIUS);
            install(player, level, new CameraTrackingView(playerCenter, playerRadius, cameraCenter, cameraRadius));
            return true;
        } catch (Throwable t) {
            F4HudMod.LOGGER.warn("[F4Hud] failed to install the camera chunk view; falling back to vanilla tracking", t);
            return false;
        }
    }

    /** 关窗后把视图收回到原版状态，客户端会丢掉机位那些区块。 */
    public static void restore(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        try {
            ChunkTrackingView current = player.getChunkTrackingView();
            if (current instanceof ChunkTrackingView.Positioned) {
                return;
            }
            int serverViewDistance = level.getServer().getPlayerList().getViewDistance();
            int radius = Mth.clamp(player.requestedViewDistance(), MIN_RADIUS, Math.max(MIN_RADIUS, serverViewDistance));
            install(player, level, ChunkTrackingView.of(player.chunkPosition(), radius));
        } catch (Throwable t) {
            F4HudMod.LOGGER.warn("[F4Hud] failed to restore the vanilla chunk view", t);
        }
    }

    private static void install(ServerPlayer player, ServerLevel level, ChunkTrackingView wanted) {
        ChunkTrackingView current = player.getChunkTrackingView();
        if (wanted.equals(current)) {
            return;
        }
        ChunkMap chunkMap = level.getChunkSource().chunkMap;
        ChunkPos wantedCenter = centerOf(wanted);
        if (wantedCenter != null && !wantedCenter.equals(centerOf(current))) {
            player.connection.send(new ClientboundSetChunkCacheCenterPacket(wantedCenter.x, wantedCenter.z));
        }
        int[] pushed = {0};
        int[] dropped = {0};
        // 新出现的区块：交给原版 PlayerChunkSender，按批次发（内存连接会走快速路径）
        wanted.forEach(pos -> {
            if (!current.contains(pos.x, pos.z)) {
                LevelChunk chunk = chunkMap.getChunkToSend(pos.toLong());
                if (chunk != null) {
                    player.connection.chunkSender.markChunkPendingToSend(chunk);
                    pushed[0]++;
                }
            }
        });
        // 不再需要的区块：让客户端忘掉它们（否则机位走过的地形会一直堆在客户端里）
        current.forEach(pos -> {
            if (!wanted.contains(pos.x, pos.z)) {
                player.connection.chunkSender.dropChunk(player, pos);
                dropped[0]++;
            }
        });
        player.setChunkTrackingView(wanted);
        long nowMs = System.currentTimeMillis();
        if (nowMs - lastLogMillis > 5000L) {
            lastLogMillis = nowMs;
            F4HudMod.LOGGER.info("[F4Hud] chunk view installed: {}, player at chunk ({}, {}), pushed={}, dropped={}",
                    wanted, player.chunkPosition().x, player.chunkPosition().z, pushed[0], dropped[0]);
        }
    }

    /**
     * 这个区块是不是本来就在玩家自己的视野里（原版会负责收发）。
     *
     * <p>流送器用它跳过玩家身边那些区块，避免重复推送。
     */
    public static boolean playerCovers(ServerPlayer player, int x, int z) {
        ChunkTrackingView view = player.getChunkTrackingView();
        if (view instanceof CameraTrackingView camera) {
            return ChunkTrackingView.isWithinDistance(
                    camera.playerCenter().x, camera.playerCenter().z, camera.playerRadius(), x, z, false);
        }
        return view.contains(x, z);
    }

    private static ChunkPos centerOf(ChunkTrackingView view) {
        if (view instanceof ChunkTrackingView.Positioned positioned) {
            return positioned.center();
        }
        if (view instanceof CameraTrackingView camera) {
            return camera.playerCenter();
        }
        return null;
    }
}
