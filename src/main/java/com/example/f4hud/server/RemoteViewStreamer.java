package com.example.f4hud.server;

import com.example.f4hud.F4HudMod;
import com.example.f4hud.shared.RemoteViewState;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

/**
 * 单人存档里的「小窗独立镜头」服务端半边。
 *
 * <p>玩家把按 F4 时冻结的那个机位写进 {@link RemoteViewState}。只要那个机位在玩家自己的区块
 * 视野之外，这里就把它当成「另一名玩家站在那儿」：
 * <ul>
 *   <li>给机位周围的区块加 {@link TicketType#PLAYER} 票据（半径 0 ⇒ 区块等级 33，只加载不 tick），
 *       让地形在内存里生成好；</li>
 *   <li>机位中心再挂一张半径 {@value #TICKING_RADIUS} 的票据（等级 29~31 ⇒ 方块/实体 tick），
 *       让那里的生物与机器像有人在旁边一样运转；</li>
 *   <li>区块的收发交给 {@link CameraTracking}：玩家的区块跟踪视图变成「玩家视野 ∪ 机位视野」，
 *       于是机位那一带的区块由原版 {@code PlayerChunkSender} 正常推送，玩家走开也不会被踹掉。</li>
 * </ul>
 *
 * <p>关窗、机位失效、换维度或退出世界时撤票并把视图收回原版。联机时这里永远没有数据
 * （{@link RemoteViewState} 保持 inactive），完全无副作用。
 */
@EventBusSubscriber(modid = F4HudMod.MOD_ID, bus = EventBusSubscriber.Bus.GAME)
public final class RemoteViewStreamer {

    /** 每 tick 最多加几张票据，避免一次几百个 addRegionTicket 卡主线程。 */
    private static final int TICKETS_PER_TICK = 48;
    /** 每 tick 最多补发几个区块，交给原版 PlayerChunkSender 排队（它自己还会按批次限流）。 */
    private static final int PUSH_PER_TICK = 32;
    /** 机位中心这张票据的半径：4 ⇒ 中心区块等级 29，9×9 区块都在方块/实体 tick。 */
    private static final int TICKING_RADIUS = 4;
    /** 半径下限/上限（区块），防止客户端传进来离谱的值。 */
    private static final int MIN_RADIUS = 4;
    private static final int MAX_RADIUS = 32;
    private static final long LOG_INTERVAL_MS = 5000L;

    private static boolean streaming;
    private static String dimension = "";
    private static int anchorX;
    private static int anchorZ;
    private static int radius;
    private static boolean tickingTicket;

    private static final Set<Long> desired = new HashSet<>();
    private static final Set<Long> ticketed = new HashSet<>();
    /** 本轮客户端清单里已经入队的区块：清单每秒换一个新数组，换代时清空，避免同一份清单反复入队。 */
    private static final Set<Long> queuedThisReport = new HashSet<>();
    private static long[] lastReport;
    private static int lastPushed;
    private static long lastLogMillis;

    private RemoteViewStreamer() {
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        RemoteViewState.View view = RemoteViewState.current();
        if (!view.active() || view.dimension().isEmpty()) {
            stop(server);
            return;
        }
        try {
            tick(server, view);
        } catch (Throwable t) {
            F4HudMod.LOGGER.error("[F4Hud] remote view tick failed; stopping the stream", t);
            stop(server);
        }
    }

    private static void tick(MinecraftServer server, RemoteViewState.View view) {
        ServerLevel level = server.getLevel(levelKey(view.dimension()));
        if (level == null || level.players().isEmpty()) {
            stop(server);
            return;
        }
        ServerPlayer player = level.players().get(0);
        int cx = SectionPos.blockToSectionCoord(view.x());
        int cz = SectionPos.blockToSectionCoord(view.z());
        int wantedRadius = Mth.clamp(view.radius(), MIN_RADIUS, MAX_RADIUS);

        boolean poseChanged = !streaming || !dimension.equals(view.dimension())
                || anchorX != cx || anchorZ != cz || radius != wantedRadius;
        if (poseChanged) {
            stop(server);
            start(level, player, view, cx, cz, wantedRadius);
        }

        addTickets(level);
        pushChunks(level, player);

        long now = System.currentTimeMillis();
        if (now - lastLogMillis >= LOG_INTERVAL_MS) {
            lastLogMillis = now;
            F4HudMod.LOGGER.info("[F4Hud] remote view: {} chunks ticketed, {} missing on the client,"
                            + " {} queued last tick around chunk ({}, {}) radius {}",
                    ticketed.size(), RemoteViewState.missing().length, lastPushed, cx, cz, radius);
        }
    }

    private static void start(ServerLevel level, ServerPlayer player, RemoteViewState.View view,
                              int cx, int cz, int wantedRadius) {
        streaming = true;
        dimension = view.dimension();
        anchorX = cx;
        anchorZ = cz;
        radius = wantedRadius;
        desired.clear();
        ticketed.clear();
        queuedThisReport.clear();
        lastReport = null;
        lastPushed = 0;
        for (int dx = -wantedRadius; dx <= wantedRadius; dx++) {
            for (int dz = -wantedRadius; dz <= wantedRadius; dz++) {
                if (dx * dx + dz * dz > wantedRadius * wantedRadius) {
                    continue;
                }
                desired.add(ChunkPos.asLong(cx + dx, cz + dz));
            }
        }
        if (TICKING_RADIUS > 0) {
            ChunkPos anchor = new ChunkPos(cx, cz);
            level.getChunkSource().addRegionTicket(TicketType.PLAYER, anchor, TICKING_RADIUS, anchor);
            tickingTicket = true;
        }
        // 不用等玩家跨区块：立刻把并集视图装上，机位那一带的地形马上开始推
        CameraTracking.apply(player);
        F4HudMod.LOGGER.info("[F4Hud] remote view: streaming the fixed camera area around chunk ({}, {})"
                + " with radius {} chunks (singleplayer independent camera)", cx, cz, radius);
    }

    private static void addTickets(ServerLevel level) {
        int added = 0;
        for (long key : desired) {
            if (added >= TICKETS_PER_TICK) {
                return;
            }
            if (!ticketed.add(key)) {
                continue;
            }
            ChunkPos pos = new ChunkPos(key);
            level.getChunkSource().addRegionTicket(TicketType.PLAYER, pos, 0, pos);
            added++;
        }
    }

    /**
     * 1.1.15 的核心：照着客户端报上来的缺失清单，把机位那一片区块塞进 {@code PlayerChunkSender} 的待发队列。
     *
     * <p>1.1.14 的教训是「谁记住发过什么」都会错：服务端记着发过，客户端却可能因为渲染距离变化重建
     * {@code ClientChunkCache} 而把远处的区块扔掉。所以现在只认客户端的实际库存——它每秒报一次缺哪些，
     * 这里就补哪些；补过的下一 tick 若客户端已经拿到，清单里自然就没有了，不会重复发包。
     */
    private static void pushChunks(ServerLevel level, ServerPlayer player) {
        long[] missing = RemoteViewState.missing();
        if (missing != lastReport) {
            lastReport = missing;
            queuedThisReport.clear();
        }
        int pushed = 0;
        for (long key : missing) {
            if (pushed >= PUSH_PER_TICK) {
                break;
            }
            if (queuedThisReport.contains(key)) {
                continue;
            }
            if (player.connection.chunkSender.isPending(key)) {
                queuedThisReport.add(key);
                continue;
            }
            ChunkPos pos = new ChunkPos(key);
            var chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
            if (chunk == null) {
                // 还没从磁盘/生成队列里读出来，等客户端下一次报缺
                continue;
            }
            player.connection.chunkSender.markChunkPendingToSend(chunk);
            queuedThisReport.add(key);
            pushed++;
        }
        lastPushed = pushed;
    }

    /** 关窗 / 换维度 / 退出世界：撤票并把区块视图收回原版。 */
    private static void stop(MinecraftServer server) {
        if (!streaming && ticketed.isEmpty()) {
            return;
        }
        ServerLevel level = null;
        if (server != null && !dimension.isEmpty()) {
            try {
                level = server.getLevel(levelKey(dimension));
            } catch (Throwable ignored) {
                level = null;
            }
        }
        if (level != null) {
            if (tickingTicket) {
                ChunkPos anchor = new ChunkPos(anchorX, anchorZ);
                try {
                    level.getChunkSource().removeRegionTicket(TicketType.PLAYER, anchor, TICKING_RADIUS, anchor);
                } catch (Throwable ignored) {
                    // 已经被别处清掉了
                }
            }
            for (long key : ticketed) {
                ChunkPos pos = new ChunkPos(key);
                try {
                    level.getChunkSource().removeRegionTicket(TicketType.PLAYER, pos, 0, pos);
                } catch (Throwable ignored) {
                    // 已经被别处清掉了
                }
            }
            if (!level.players().isEmpty()) {
                CameraTracking.restore(level.players().get(0));
            }
            if (!ticketed.isEmpty()) {
                F4HudMod.LOGGER.info("[F4Hud] remote view: stopped streaming {} chunks", ticketed.size());
            }
        }
        streaming = false;
        dimension = "";
        anchorX = 0;
        anchorZ = 0;
        radius = 0;
        tickingTicket = false;
        desired.clear();
        ticketed.clear();
        queuedThisReport.clear();
        lastReport = null;
        lastPushed = 0;
    }

    private static ResourceKey<net.minecraft.world.level.Level> levelKey(String dimensionId) {
        return ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(dimensionId));
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        stop(event.getServer());
    }
}
