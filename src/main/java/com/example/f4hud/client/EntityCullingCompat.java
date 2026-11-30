package com.example.f4hud.client;

import com.example.f4hud.F4HudMod;

import java.lang.reflect.Field;

/**
 * 软性兼容 EntityCulling（tr7zw）。
 *
 * EntityCulling 会按“主视角”给每个生物/方块实体算可见性并缓存（异步、隔几帧才更新一次），
 * 而 F4Hud 会在一帧里用固定位姿的第二台相机再渲染一遍世界：
 * 于是只有小窗里才看得见的箱子、木桶、生物（以及走开的自己）会被它剔掉，
 * 表现就是“晃视角时小窗里的方块/生物忽隐忽现”。
 *
 * 做法：在第二次渲染期间把它配置里的两个 skip 开关临时打开（等于本帧不剔除），渲染完立刻还原。
 * 没装 EntityCulling（或版本对不上）时全部是空操作。
 */
final class EntityCullingCompat {
    private static boolean fieldsReady;
    private static boolean unavailable;
    private static boolean suppressionLogged;
    private static Field instanceField;
    private static Field configField;
    private static Field skipEntityCullingField;
    private static Field skipBlockEntityCullingField;

    private EntityCullingCompat() {
    }

    /** 临时关闭剔除；返回需要还原的旧状态，null 表示没装 / 还没初始化好 / 兼容失败。 */
    static Object suppress() {
        if (unavailable) {
            return null;
        }
        try {
            if (!fieldsReady) {
                Class<?> base = Class.forName("dev.tr7zw.entityculling.EntityCullingModBase");
                instanceField = base.getField("instance");
                configField = base.getField("config");
                Class<?> configClass = Class.forName("dev.tr7zw.entityculling.versionless.Config");
                skipEntityCullingField = configClass.getField("skipEntityCulling");
                skipBlockEntityCullingField = configClass.getField("skipBlockEntityCulling");
                fieldsReady = true;
            }
            // instance 是静态字段，模组初始化前是 null：不缓存失败，下次再试。
            Object instance = instanceField.get(null);
            if (instance == null) {
                return null;
            }
            Object config = configField.get(instance);
            if (config == null) {
                return null;
            }
            boolean previousEntities = skipEntityCullingField.getBoolean(config);
            boolean previousBlockEntities = skipBlockEntityCullingField.getBoolean(config);
            skipEntityCullingField.setBoolean(config, true);
            skipBlockEntityCullingField.setBoolean(config, true);
            if (!suppressionLogged) {
                suppressionLogged = true;
                F4HudMod.LOGGER.info("[F4Hud] EntityCulling detected: culling is paused during the snapshot render pass");
            }
            return new boolean[] {previousEntities, previousBlockEntities};
        } catch (Throwable t) {
            unavailable = true;
            F4HudMod.LOGGER.warn("[F4Hud] EntityCulling soft-compat unavailable; entities in the window may flicker", t);
            return null;
        }
    }

    static void restore(Object state) {
        if (!(state instanceof boolean[] previous)) {
            return;
        }
        try {
            Object instance = instanceField.get(null);
            if (instance == null) {
                return;
            }
            Object config = configField.get(instance);
            if (config == null) {
                return;
            }
            skipEntityCullingField.setBoolean(config, previous[0]);
            skipBlockEntityCullingField.setBoolean(config, previous[1]);
        } catch (Throwable ignored) {
        }
    }
}
