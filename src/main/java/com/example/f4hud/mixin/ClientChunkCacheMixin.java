package com.example.f4hud.mixin;

import com.example.f4hud.client.RemoteChunks;
import com.example.f4hud.client.SodiumChunks;
import com.example.f4hud.client.ChunkCacheAccess;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Consumer;

/**
 * 小窗「独立镜头」的客户端接收半边（1.1.11 起）。
 *
 * <p>服务端会把小窗机位那一带的区块推过来（见 {@code RemoteViewStreamer}）。这些区块在
 * {@code ClientChunkCache} 的固定槽位之外，原版会打一行 "Ignoring chunk since it's not in the view range"
 * 然后直接丢掉。这里在方法头把它们拦下来，自己解析成 {@link LevelChunk} 存进 {@link RemoteChunks}
 * 的旁路表，并同步告诉 Sodium 的区块跟踪器。
 *
 * <p>普通区块（在槽位范围内）完全不碰，走原版逻辑。
 */
@Mixin(ClientChunkCache.class)
public class ClientChunkCacheMixin {

    private static final String REPLACE_WITH_PACKET_DATA =
            "replaceWithPacketData(IILnet/minecraft/network/FriendlyByteBuf;Lnet/minecraft/nbt/CompoundTag;"
                    + "Ljava/util/function/Consumer;)Lnet/minecraft/world/level/chunk/LevelChunk;";
    private static final String GET_CHUNK =
            "getChunk(IILnet/minecraft/world/level/chunk/status/ChunkStatus;Z)Lnet/minecraft/world/level/chunk/LevelChunk;";

    @Inject(method = REPLACE_WITH_PACKET_DATA, at = @At("HEAD"), cancellable = true)
    private void f4hud$acceptRemoteChunk(int x, int z, FriendlyByteBuf buffer, CompoundTag tag,
                                         Consumer<ClientboundLevelChunkPacketData.BlockEntityTagOutput> output,
                                         CallbackInfoReturnable<LevelChunk> cir) {
        ClientChunkCache self = (ClientChunkCache) (Object) this;
        ClientLevel level = ChunkCacheAccess.level(self);
        if (level == null || ChunkCacheAccess.inRange(self, x, z)) {
            return;
        }
        ChunkPos pos = new ChunkPos(x, z);
        try {
            LevelChunk chunk = new LevelChunk(level, pos);
            chunk.replaceWithPacketData(buffer, tag, output);
            RemoteChunks.put(level, chunk);
            level.onChunkLoaded(pos);
            // Sodium 自己的 ClientChunkCacheMixin 也会在 HEAD 记账；这里再补一次是幂等的，
            // 免得不同 Sodium 版本的注入顺序变化时漏掉。
            SodiumChunks.markLoaded(level, x, z);
            cir.setReturnValue(chunk);
        } catch (Throwable ignored) {
            // 解析失败就交回原版：原版会丢弃这个区块，但不会把连接弄坏
        }
    }

    @Inject(method = GET_CHUNK, at = @At("HEAD"), cancellable = true)
    private void f4hud$getRemoteChunk(int x, int z, ChunkStatus status, boolean load,
                                      CallbackInfoReturnable<LevelChunk> cir) {
        if (status != ChunkStatus.FULL) {
            return;
        }
        ClientChunkCache self = (ClientChunkCache) (Object) this;
        ClientLevel level = ChunkCacheAccess.level(self);
        if (level == null) {
            return;
        }
        LevelChunk chunk = RemoteChunks.get(level, x, z);
        if (chunk != null) {
            cir.setReturnValue(chunk);
        }
    }

    @Inject(method = "drop(Lnet/minecraft/world/level/ChunkPos;)V", at = @At("HEAD"))
    private void f4hud$dropRemoteChunk(ChunkPos pos, CallbackInfo ci) {
        ClientChunkCache self = (ClientChunkCache) (Object) this;
        ClientLevel level = ChunkCacheAccess.level(self);
        if (level != null && RemoteChunks.remove(level, pos.x, pos.z)) {
            SodiumChunks.markUnloaded(level, pos.x, pos.z);
        }
    }
}
