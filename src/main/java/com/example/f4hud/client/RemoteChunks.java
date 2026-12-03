package com.example.f4hud.client;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * 小窗「远处区块」的旁路存储（1.1.11 起）。
 *
 * <p>原版 {@code ClientChunkCache} 的存储是一个固定大小的数组，中心永远跟着玩家走，
 * 视野外的区块既存不下也没有槽位。单人存档里服务端会把小窗机位那一带的区块推过来，
 * 这些区块没法进原版存储，就放这张按 ChunkPos 索引的表里；{@code ClientChunkCacheMixin}
 * 负责把收到的区块放进来、在 {@code getChunk} 时优先返回它们、收到 Forget 包时删掉。
 */
public final class RemoteChunks {

    private static ClientLevel owner;
    private static final Long2ObjectMap<LevelChunk> CHUNKS = new Long2ObjectOpenHashMap<>();
    private static int putCount;
    private static int dropCount;

    private RemoteChunks() {
    }

    private static void ensureOwner(ClientLevel level) {
        if (owner != level) {
            owner = level;
            CHUNKS.clear();
        }
    }

    public static LevelChunk get(ClientLevel level, int x, int z) {
        ensureOwner(level);
        return CHUNKS.get(chunkKey(x, z));
    }

    public static void put(ClientLevel level, LevelChunk chunk) {
        ensureOwner(level);
        if (CHUNKS.put(chunk.getPos().toLong(), chunk) == null) {
            putCount++;
        }
    }

    /** 返回 true 表示这个区块确实在旁路表里、并且已经删掉。 */
    public static boolean remove(ClientLevel level, int x, int z) {
        ensureOwner(level);
        if (CHUNKS.remove(chunkKey(x, z)) != null) {
            dropCount++;
            return true;
        }
        return false;
    }

    public static int size() {
        return CHUNKS.size();
    }

    /** 诊断用：累计接收 / 丢弃的远处区块数。 */
    public static int putCount() {
        return putCount;
    }

    public static int dropCount() {
        return dropCount;
    }

    public static void clear() {
        owner = null;
        CHUNKS.clear();
        putCount = 0;
        dropCount = 0;
    }

    private static long chunkKey(int x, int z) {
        return (long) x & 0xFFFFFFFFL | ((long) z & 0xFFFFFFFFL) << 32;
    }
}
