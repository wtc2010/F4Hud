package com.example.f4hud.client;

import com.example.f4hud.F4HudMod;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * 反射读 {@code ClientChunkCache} 里那几个包私有/私有的东西。
 *
 * <p>1.21.1 的 {@code ClientChunkCache.Storage} 是包私有内部类，我们没法在自己的包里写出它的类型，
 * 所以只能反射：{@code level} 字段、{@code storage} 字段、{@code storage.inRange(int,int)}。
 * MC 的类都在未命名模块里，setAccessible 是允许的。
 *
 * <p>反射失败时一律按「在范围内」处理 —— 让原版路径自己决定，最坏只是远处区块流送不生效，
 * 绝不会把本来正常的区块重复塞进旁路表。
 */
public final class ChunkCacheAccess {

    private static Field levelField;
    private static Field storageField;
    private static Method inRange;
    private static boolean failed;

    private ChunkCacheAccess() {
    }

    public static ClientLevel level(ClientChunkCache cache) {
        if (failed) {
            return null;
        }
        try {
            if (levelField == null) {
                levelField = ClientChunkCache.class.getDeclaredField("level");
                levelField.setAccessible(true);
            }
            return (ClientLevel) levelField.get(cache);
        } catch (Throwable t) {
            fail(t);
            return null;
        }
    }

    /** true = 这个坐标在客户端存储的槽位范围内（原版路径能处理）；false = 视野外，需要我们旁路。 */
    public static boolean inRange(ClientChunkCache cache, int x, int z) {
        if (failed) {
            return true;
        }
        try {
            if (storageField == null) {
                storageField = ClientChunkCache.class.getDeclaredField("storage");
                storageField.setAccessible(true);
            }
            Object storage = storageField.get(cache);
            if (storage == null) {
                return true;
            }
            if (inRange == null) {
                inRange = storage.getClass().getDeclaredMethod("inRange", int.class, int.class);
                inRange.setAccessible(true);
            }
            return (Boolean) inRange.invoke(storage, x, z);
        } catch (Throwable t) {
            fail(t);
            return true;
        }
    }

    private static void fail(Throwable t) {
        if (!failed) {
            failed = true;
            F4HudMod.LOGGER.warn("[F4Hud] cannot read ClientChunkCache internals; far chunks will not be streamed", t);
        }
    }
}
