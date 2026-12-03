package com.example.f4hud.client;

import com.example.f4hud.F4HudMod;
import net.minecraft.client.multiplayer.ClientLevel;

import java.lang.reflect.Method;

/**
 * Sodium 区块跟踪器的软兼容（1.1.11 起）。
 *
 * <p>Sodium 不直接读 {@code ClientChunkCache}，它自己维护一份「哪些区块列可以渲染」的
 * {@code ChunkTracker}：区块数据/光照到了就标记，卸载了就清掉，表格齐了才建渲染 section。
 * 我们绕过原版存储塞进去的远处区块，必须手动告诉它，否则 Sodium 永远不画。
 *
 * <p>没装 Sodium 时所有方法都安全地变成 no-op。
 */
public final class SodiumChunks {

    private static boolean resolved;
    private static Method holderGet;
    private static Method addStatus;
    private static Method removeStatus;
    private static boolean rendererResolved;
    private static Method rendererInstance;
    private static Method isSectionReady;

    private SodiumChunks() {
    }

    /** Sodium 是否可用（即：第二次渲染能不能按小窗自己的相机建地形）。 */
    public static boolean available() {
        resolve();
        return addStatus != null;
    }

    public static void markLoaded(ClientLevel level, int x, int z) {
        resolve();
        if (addStatus == null) {
            return;
        }
        try {
            addStatus.invoke(holderGet.invoke(null, level), x, z, 1);
        } catch (Throwable t) {
            disable(t);
        }
    }

    public static void markUnloaded(ClientLevel level, int x, int z) {
        resolve();
        if (removeStatus == null) {
            return;
        }
        try {
            removeStatus.invoke(holderGet.invoke(null, level), x, z, 3);
        } catch (Throwable t) {
            disable(t);
        }
    }

    /** 诊断用：问 Sodium 某个 section 是不是已经有可画的网格。 */
    public static boolean sectionReady(int sectionX, int sectionY, int sectionZ) {
        resolveRenderer();
        if (rendererInstance == null) {
            return false;
        }
        try {
            Object renderer = rendererInstance.invoke(null);
            if (renderer == null) {
                return false;
            }
            return (Boolean) isSectionReady.invoke(renderer, sectionX, sectionY, sectionZ);
        } catch (Throwable t) {
            return false;
        }
    }

    private static void resolveRenderer() {
        if (rendererResolved) {
            return;
        }
        rendererResolved = true;
        try {
            Class<?> worldRenderer = Class.forName("net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer");
            rendererInstance = worldRenderer.getMethod("instanceNullable");
            isSectionReady = worldRenderer.getMethod("isSectionReady", int.class, int.class, int.class);
        } catch (Throwable ignored) {
            rendererInstance = null;
            isSectionReady = null;
        }
    }

    private static void resolve() {        if (resolved) {
            return;
        }
        resolved = true;
        try {
            Class<?> holder = Class.forName("net.caffeinemc.mods.sodium.client.render.chunk.map.ChunkTrackerHolder");
            Class<?> tracker = Class.forName("net.caffeinemc.mods.sodium.client.render.chunk.map.ChunkTracker");
            holderGet = holder.getMethod("get", ClientLevel.class);
            addStatus = tracker.getMethod("onChunkStatusAdded", int.class, int.class, int.class);
            removeStatus = tracker.getMethod("onChunkStatusRemoved", int.class, int.class, int.class);
            F4HudMod.LOGGER.info("[F4Hud] Sodium chunk tracker detected; far chunks will be marked for rendering");
        } catch (Throwable ignored) {
            holderGet = null;
            addStatus = null;
            removeStatus = null;
        }
    }

    private static void disable(Throwable t) {
        addStatus = null;
        removeStatus = null;
        F4HudMod.LOGGER.warn("[F4Hud] Sodium chunk tracker call failed; far chunks will not render", t);
    }
}
