package com.example.f4hud.client;

import com.example.f4hud.F4HudMod;

import java.lang.reflect.Method;

/**
 * 光影（Iris / Oculus）适配探测：软依赖，全部走反射，没装就完全无感。
 *
 * 为什么要专门处理（1.1.4 崩溃的直接原因）：Iris 的 MixinLevelRenderer 在 LevelRenderer.renderLevel
 * 的 HEAD 里准备 pipeline，在 RETURN 里 finalize 合成完再把私有字段 pipeline 置 null。如果我们在
 * renderLevel 内部（RenderLevelStageEvent）再嵌套调用一次 renderLevel，嵌套调用结束时就会把
 * 外层的 pipeline 置 null，外层接着跑 weather / translucents 处理器时解引用 this.pipeline 直接
 * NPE 崩溃（crash-reports 里表现为 handler$xxx$iris$beginWeather 抛 NullPointerException）。
 * 这跟光影开没开无关——只要装了 Iris，就连 VanillaRenderingPipeline 也会走这些处理器。
 * 所以：装了 Iris 就绝不嵌套 renderLevel，改走 RenderGuiEvent.Pre（Iris 合成完成、GUI 还没开始画）。
 */
public final class IrisCompat {
    private static boolean checked;
    private static Method isShaderPackInUseMethod;
    private static Object apiInstance;
    private static long nextRetryMillis;

    private static long lastCheckMillis;
    private static boolean cachedActive;

    private static boolean loggedDetected;

    /** 兜底判据缓存：Iris 的 MixinLevelRenderer 把 WorldRenderingPipeline 字段合进了 LevelRenderer，
     *  只要该字段存在就说明 Iris 一定在管 renderLevel（即使 IrisApi 反射探测失败也不会漏判）。 */
    private static Boolean pipelineFieldKnown;

    private IrisCompat() {
    }

    /** 是否装了 Iris/Oculus（装了但没开光影也算“装了”）。 */
    public static boolean isIrisLoaded() {
        return ensureApi() || hasIrisPipelineField();
    }

    /** 兜底：直接看 LevelRenderer 上有没有 Iris 合进来的 pipeline 字段。 */
    public static boolean hasIrisPipelineField() {
        if (pipelineFieldKnown != null) {
            return pipelineFieldKnown;
        }
        boolean found = false;
        try {
            for (java.lang.reflect.Field f : net.minecraft.client.renderer.LevelRenderer.class.getDeclaredFields()) {
                if ("WorldRenderingPipeline".equals(f.getType().getSimpleName())) {
                    found = true;
                    break;
                }
            }
        } catch (Throwable ignored) {
            // 类还没加载：下次再试
            return false;
        }
        pipelineFieldKnown = found;
        if (found && !loggedDetected) {
            loggedDetected = true;
            F4HudMod.LOGGER.info("[F4Hud] Iris detected via LevelRenderer.pipeline; shader-aware picture-in-picture is enabled");
        }
        return found;
    }

    /** 现在是否真的在跑光影（Iris 装了并且启用了光影包）。结果缓存 500ms，可以每帧调用。 */
    public static boolean shadersActive() {
        if (!ensureApi()) {
            return false;
        }
        long now = System.currentTimeMillis();
        if (now - lastCheckMillis < 500L) {
            return cachedActive;
        }
        lastCheckMillis = now;
        boolean active;
        try {
            active = Boolean.TRUE.equals(isShaderPackInUseMethod.invoke(apiInstance));
        } catch (Throwable t) {
            // Iris 还没初始化完，或者 API 变了：过几秒再试，这一帧先当没开光影
            isShaderPackInUseMethod = null;
            apiInstance = null;
            checked = false;
            nextRetryMillis = now + 5000L;
            return cachedActive;
        }
        cachedActive = active;
        return active;
    }

    private static boolean ensureApi() {
        if (checked) {
            return isShaderPackInUseMethod != null;
        }
        if (System.currentTimeMillis() < nextRetryMillis) {
            return false;
        }
        try {
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Method getInstance = api.getMethod("getInstance");
            Object instance = getInstance.invoke(null);
            Method inUse = api.getMethod("isShaderPackInUse");
            if (instance != null) {
                apiInstance = instance;
                isShaderPackInUseMethod = inUse;
                checked = true;
                if (!loggedDetected) {
                    loggedDetected = true;
                    F4HudMod.LOGGER.info("[F4Hud] Iris detected; shader-aware picture-in-picture is enabled");
                }
            }
        } catch (ClassNotFoundException e) {
            // 没装 Iris：以后也不用再试
            checked = true;
        } catch (Throwable t) {
            nextRetryMillis = System.currentTimeMillis() + 5000L;
        }
        return isShaderPackInUseMethod != null;
    }
}
