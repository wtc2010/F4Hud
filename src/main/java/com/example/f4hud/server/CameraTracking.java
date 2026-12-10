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
 *
 * <p>1.1.17：关窗时不再一次性叫客户端忘掉几百个机位区块。一次性 Forget 会让 Sodium
 * 在同一帧里重建整套区块网格，主画面会闪一下；改成每 tick 只丢 {@link #DROPS_PER_TICK} 个，
 * 分几帧消化完，最后再把视图交还原版。
 */
public final class CameraTracking {

    private static final int MIN_RADIUS = 2;
    private static final int MAX_RADIUS = 32;
    /** 关窗后每 tick 最多通知客户端忘掉多少个机位区块。 */
    private static final int DROPS_PER_TICK = 24;
    private static long lastLogMillis;

    /** 关窗收尾进行中：视图还是并集视图，但要分批把多出来的区块丢掉。 */
    private static boolean shrinking;
    private static ServerPlayer shrinkOwner;
    private static String shrinkDimension;

    private CameraTracking() {
    }

    /**
     * 把玩家的区块跟踪视图换成并集视图。
     *
     * @return true 表示已经接管（调用方应取消原版逻辑）
     */
    public static boolean apply(ServerPlayer player) {
        RemoteViewState.View view = RemoteViewState.current();
        boolean sameDimension = false;
        ServerLevel level = player.level() instanceof ServerLevel serverLevel ? serverLevel : null;
        if (level != null && view.active() && !view.dimension().isEmpty()) {
            sameDimension = level.dimension().location().toString().equals(view.dimension());
        }
        if (!view.active() || level == null || !sameDimension) {
            // 关窗后的收尾：分批把机位区块丢给客户端，丢完再把视图还给原版
            return drainPendingDrops(player);
        }
        try {
            clearShrink();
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

    /** 关窗后把视图收回到原版状态；机位区块分批让客户端忘掉。 */
    public static void restore(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel level)) {
            return;
        }
        try {
            ChunkTrackingView current = player.getChunkTrackingView();
            if (current instanceof ChunkTrackingView.Positioned) {
                clearShrink();
                return;
            }
            shrinkOwner = player;
            shrinkDimension = level.dimension().location().toString();
            shrinking = true;
            drainPendingDrops(player);
        } catch (Throwable t) {
            clearShrink();
            F4HudMod.LOGGER.warn("[F4Hud] failed to restore the vanilla chunk view", t);
        }
    }

    /**
     * 每 tick 消化一部分待丢弃的机位区块，全部丢完后装上原版视图。
     *
     * @return true 表示这一 tick 仍由我们接管（调用方取消原版逻辑）
     */
    private static boolean drainPendingDrops(ServerPlayer player) {
        if (!shrinking) {
            return false;
        }
        if (shrinkOwner != player || !(player.level() instanceof ServerLevel level)
                || !level.dimension().location().toString().equals(shrinkDimension)) {
            // 换玩家 / 换维度 / 下线：别再拖着了，交给原版
            clearShrink();
            return false;
        }
        try {
            ChunkTrackingView current = player.getChunkTrackingView();
            if (!(current instanceof CameraTrackingView)) {
                clearShrink();
                return false;
            }
            int serverViewDistance = level.getServer().getPlayerList().getViewDistance();
            int radius = Mth.clamp(player.requestedViewDistance(), MIN_RADIUS, Math.max(MIN_RADIUS, serverViewDistance));
            ChunkTrackingView target = ChunkTrackingView.of(player.chunkPosition(), radius);
            int[] dropped = {0};
            current.forEach(pos -> {
                if (dropped[0] >= DROPS_PER_TICK) {
                    return;
                }
                if (!target.contains(pos.x, pos.z)) {
                    player.connection.chunkSender.dropChunk(player, pos);
                    dropped[0]++;
                }
            });
            if (dropped[0] > 0) {
                return true;
            }
            clearShrink();
            install(player, level, target);
            F4HudMod.LOGGER.info("[F4Hud] camera chunk view released back to vanilla ({} radius {})",
                    target, radius);
            return true;
        } catch (Throwable t) {
            clearShrink();
            F4HudMod.LOGGER.warn("[F4Hud] failed while shrinking the camera chunk view; handing back to vanilla", t);
            return false;
        }
    }

    private static void clearShrink() {
        shrinking = false;
        shrinkOwner = null;
        shrinkDimension = null;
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
