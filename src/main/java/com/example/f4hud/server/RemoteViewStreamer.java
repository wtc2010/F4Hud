package com.example.f4hud.server;

import com.example.f4hud.F4HudMod;
import com.example.f4hud.shared.RemoteViewState;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

/**
 * 单人存档里的「小窗独立镜头」服务端半边（1.1.11）。
 *
 * <p>玩家把 4 天前按 F4 冻结的那个机位写进 {@link RemoteViewState}。只要那个机位在玩家自己的
 * 区块视野之外，这里就把它当成「另一名玩家站在那儿」：
 * <ul>
 *   <li>给机位周围的区块加 {@link TicketType#PLAYER} 票据（半径 0 ⇒ 区块等级 33，只加载不 tick），
 *       让它们生成/保持在内存里；</li>
 *   <li>再把机位周围 5×5 加一张半径 2 的票据（等级 31 ⇒ 实体 tick），让那里的机器、生物像有人在旁边一样运转；</li>
 *   <li>把已加载的区块用 {@link ClientboundLevelChunkWithLightPacket} 直接推给客户端，每 tick 限量，
 *       免得一次几百个区块把网络和客户端卡死；</li>
 *   <li>机位变了、玩家走回附近、关窗或退出世界时，撤票并发 {@link ClientboundForgetLevelChunkPacket}。</li>
 * </ul>
 *
 * <p>客户端由 {@code ClientChunkCacheMixin} 把这些「视野外区块」收进旁路表，Sodium 的区块跟踪器
 * 也会被显式记账，所以第二次渲染（小窗自己的相机）真的能画出远处的方块与机器的活动件。
 * 联机时这里没有数据（{@link RemoteViewState} 永远是 inactive），完全无副作用。
 */
@EventBusSubscriber(modid = F4HudMod.MOD_ID, bus = EventBusSubscriber.Bus.GAME)
public final class RemoteViewStreamer {

    /** 每 tick 最多推几个区块（320×180 的小窗，慢一点也看不出来）。 */
    private static final int CHUNKS_PER_TICK = 3;
    /** 每 tick 最多加几张票据，避免一次几百个 addRegionTicket 卡主线程。 */
    private static final int TICKETS_PER_TICK = 48;
    /** 机位中心这块区域的票据半径：2 ⇒ 中心区块等级 31（实体 tick），外圈 32（方块 tick）。 */
    private static final int TICKING_RADIUS = 2;
    /** 半径下限/上限（区块），防止客户端传进来离谱的值。 */
    private static final int MIN_RADIUS = 4;
    private static final int MAX_RADIUS = 24;
    private static final long LOG_INTERVAL_MS = 3000L;

    private static boolean streaming;
    private static String dimension = "";
    private static int anchorX;
    private static int anchorZ;
    private static int radius;
    private static int lastPlayerChunkX;
    private static int lastPlayerChunkZ;
    private static boolean tickingTicket;

    private static final Set<Long> desired = new HashSet<>();
    private static final Set<Long> sent = new HashSet<>();
    private static final Set<Long> ticketed = new HashSet<>();
    private static final ArrayDeque<Long> pending = new ArrayDeque<>();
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
        int playerChunkX = player.chunkPosition().x;
        int playerChunkZ = player.chunkPosition().z;

        boolean poseChanged = !streaming || !dimension.equals(view.dimension())
                || anchorX != cx || anchorZ != cz || radius != wantedRadius;
        if (poseChanged) {
            stop(server);
            start(level, player, view, cx, cz, wantedRadius);
            playerChunkX = player.chunkPosition().x;
            playerChunkZ = player.chunkPosition().z;
        } else if (playerChunkX != lastPlayerChunkX || playerChunkZ != lastPlayerChunkZ) {
            // 玩家走动了：他视野覆盖到的区块不再需要我们流送，反过来露出来的区块要补上
            rebuild(level, player, cx, cz, radius);
        }
        lastPlayerChunkX = playerChunkX;
        lastPlayerChunkZ = playerChunkZ;

        if (desired.isEmpty() && sent.isEmpty()) {
            // 机位就在玩家自己视野里：不需要额外流送
            stop(server);
            return;
        }

        addTickets(level);
        sendChunks(level, player);

        long now = System.currentTimeMillis();
        if (now - lastLogMillis >= LOG_INTERVAL_MS) {
            lastLogMillis = now;
            F4HudMod.LOGGER.info("[F4Hud] remote view: {}/{} chunks streamed around chunk ({}, {})",
                    sent.size(), desired.size(), cx, cz);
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
        sent.clear();
        ticketed.clear();
        pending.clear();
        rebuild(level, player, cx, cz, radius);
        if (TICKING_RADIUS > 0) {
            ChunkPos anchor = new ChunkPos(cx, cz);
            level.getChunkSource().addRegionTicket(TicketType.PLAYER, anchor, TICKING_RADIUS, anchor);
            tickingTicket = true;
        }
        F4HudMod.LOGGER.info("[F4Hud] remote view: streaming the fixed camera area around chunk ({}, {})"
                + " with radius {} chunks (singleplayer independent camera)", cx, cz, radius);
    }

    /** 重新计算机位周围需要流送的区块：机位圆形范围内、玩家自己视野覆盖不到的。 */
    private static void rebuild(ServerLevel level, ServerPlayer player, int cx, int cz, int r) {
        Set<Long> next = new HashSet<>();
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (dx * dx + dz * dz > r * r) {
                    continue;
                }
                int x = cx + dx;
                int z = cz + dz;
                if (player.getChunkTrackingView().contains(new ChunkPos(x, z))) {
                    continue;
                }
                next.add(ChunkPos.asLong(x, z));
            }
        }
        for (Iterator<Long> it = sent.iterator(); it.hasNext(); ) {
            long key = it.next();
            if (next.contains(key)) {
                continue;
            }
            ChunkPos pos = new ChunkPos(key);
            if (ticketed.remove(key)) {
                try {
                    level.getChunkSource().removeRegionTicket(TicketType.PLAYER, pos, 0, pos);
                } catch (Throwable ignored) {
                    // 票据已经被别处清掉了
                }
            }
            if (!player.getChunkTrackingView().contains(pos)) {
                player.connection.send(new ClientboundForgetLevelChunkPacket(pos));
            }
            it.remove();
        }
        desired.clear();
        desired.addAll(next);
        pending.clear();
        for (long key : desired) {
            if (!sent.contains(key)) {
                pending.addLast(key);
            }
        }
    }

    private static void addTickets(ServerLevel level) {
        int added = 0;
        for (long key : desired) {
            if (added >= TICKETS_PER_TICK) {
                break;
            }
            if (!ticketed.add(key)) {
                continue;
            }
            ChunkPos pos = new ChunkPos(key);
            level.getChunkSource().addRegionTicket(TicketType.PLAYER, pos, 0, pos);
            added++;
        }
    }

    private static void sendChunks(ServerLevel level, ServerPlayer player) {
        int sends = 0;
        int attempts = 0;
        int maxAttempts = CHUNKS_PER_TICK * 8;
        while (sends < CHUNKS_PER_TICK && !pending.isEmpty() && attempts < maxAttempts) {
            long key = pending.pollFirst();
            attempts++;
            ChunkPos pos = new ChunkPos(key);
            LevelChunk chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
            if (chunk == null) {
                // 还在生成/加载：排队尾，下一 tick 再看
                pending.addLast(key);
                continue;
            }
            if (!sent.add(key)) {
                continue;
            }
            player.connection.send(new ClientboundLevelChunkWithLightPacket(chunk, level.getLightEngine(), null, null));
            sends++;
        }
    }

    /** 关窗 / 玩家走回来 / 换维度 / 退出世界：撤票 + 让客户端丢掉这些区块。 */
    private static void stop(MinecraftServer server) {
        if (!streaming && sent.isEmpty() && ticketed.isEmpty()) {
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
            ServerPlayer player = level.players().isEmpty() ? null : level.players().get(0);
            if (player != null) {
                for (long key : sent) {
                    ChunkPos pos = new ChunkPos(key);
                    if (!player.getChunkTrackingView().contains(pos)) {
                        player.connection.send(new ClientboundForgetLevelChunkPacket(pos));
                    }
                }
            }
            if (!sent.isEmpty()) {
                F4HudMod.LOGGER.info("[F4Hud] remote view: stopped streaming {} chunks", sent.size());
            }
        }
        streaming = false;
        dimension = "";
        anchorX = 0;
        anchorZ = 0;
        radius = 0;
        tickingTicket = false;
        desired.clear();
        sent.clear();
        ticketed.clear();
        pending.clear();
    }

    private static ResourceKey<net.minecraft.world.level.Level> levelKey(String dimensionId) {
        return ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(dimensionId));
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        stop(event.getServer());
    }
}
