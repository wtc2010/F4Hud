package com.example.f4hud.client;

import com.example.f4hud.F4HudMod;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;

/**
 * 与 CamUtilities（dev.thekryzzz.camutilities）的软兼容。
 *
 * 该模组提供“分离相机 / 自定义视角”功能，它会改写所有 Camera.setup() 的位姿。
 * 本模组在 setup 之后强制覆盖位姿，因此不会被它改花；另外当玩家开着“分离相机”时，
 * 按 F4 捕获的应该是分离相机的视角，这里通过反射读取它的 CameraStateManager。
 */
public final class CamCompat {
    private static boolean checked;
    private static Object manager;
    private static Method mIsDetached;
    private static Method mX;
    private static Method mY;
    private static Method mZ;
    private static Method mYaw;
    private static Method mPitch;

    private CamCompat() {
    }

    private static void check() {
        if (checked) {
            return;
        }
        checked = true;
        try {
            Class<?> cls = Class.forName("dev.thekryzzz.camutilities.state.CameraStateManager");
            Method getInstance = cls.getMethod("getInstance");
            Object instance = getInstance.invoke(null);
            if (instance == null) {
                return;
            }
            Method isDetached = cls.getMethod("isDetached");
            Method x = cls.getMethod("getDetachedX");
            Method y = cls.getMethod("getDetachedY");
            Method z = cls.getMethod("getDetachedZ");
            Method yaw = cls.getMethod("getDetachedYaw");
            Method pitch = cls.getMethod("getDetachedPitch");
            manager = instance;
            mIsDetached = isDetached;
            mX = x;
            mY = y;
            mZ = z;
            mYaw = yaw;
            mPitch = pitch;
            F4HudMod.LOGGER.info("[F4Hud] CamUtilities detected, detached-camera integration enabled");
        } catch (Throwable ignored) {
            manager = null;
        }
    }

    /** 当 CamUtilities 处于“分离相机”状态时，把它的相机位姿捕获到 PipState 并返回 true。 */
    public static boolean captureDetachedPose() {
        check();
        if (manager == null) {
            return false;
        }
        try {
            if (!Boolean.TRUE.equals(mIsDetached.invoke(manager))) {
                return false;
            }
            double x = ((Number) mX.invoke(manager)).doubleValue();
            double y = ((Number) mY.invoke(manager)).doubleValue();
            double z = ((Number) mZ.invoke(manager)).doubleValue();
            float yaw = ((Number) mYaw.invoke(manager)).floatValue();
            float pitch = ((Number) mPitch.invoke(manager)).floatValue();
            PipState.capture(new Vec3(x, y, z), yaw, pitch);
            return true;
        } catch (Throwable t) {
            manager = null;
            return false;
        }
    }
}
