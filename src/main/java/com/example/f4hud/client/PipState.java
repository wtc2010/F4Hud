package com.example.f4hud.client;

import net.minecraft.world.phys.Vec3;

/**
 * 画中画状态：记录 F4 按下那一刻的相机位置与朝向。
 * 冻结模式下小窗始终从这个固定位姿渲染（只渲染一帧），玩家怎么移动都不影响小窗。
 */
public final class PipState {
    public static boolean active = false;

    /** F4 按下时捕获的相机世界坐标。 */
    public static double camX;
    public static double camY;
    public static double camZ;
    /** F4 按下时捕获的相机朝向（角度） */
    public static float camYaw;
    public static float camPitch;
    /** 是否已经捕获过位姿。 */
    public static boolean poseCaptured = false;
    /** 捕获位姿时所在的维度（ResourceLocation 字符串），单人真·独立镜头用它决定去哪加载区块。 */
    public static String camDimension = "";

    private PipState() {
    }

    public static void capture(Vec3 pos, float yaw, float pitch) {
        camX = pos.x;
        camY = pos.y;
        camZ = pos.z;
        camYaw = yaw;
        camPitch = pitch;
        poseCaptured = true;
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        camDimension = mc.level == null ? "" : mc.level.dimension().location().toString();
    }

    public static void deactivate() {
        active = false;
        poseCaptured = false;
        camDimension = "";
    }
}
