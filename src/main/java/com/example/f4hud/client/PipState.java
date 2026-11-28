package com.example.f4hud.client;

import net.minecraft.world.phys.Vec3;

public final class PipState {
   public static boolean active = false;
   public static double camX;
   public static double camY;
   public static double camZ;
   public static float camYaw;
   public static float camPitch;
   public static boolean poseCaptured = false;

   private PipState() {
   }

   public static void capture(Vec3 var0, float var1, float var2) {
      camX = var0.x;
      camY = var0.y;
      camZ = var0.z;
      camYaw = var1;
      camPitch = var2;
      poseCaptured = true;
   }

   public static void deactivate() {
      active = false;
      poseCaptured = false;
   }
}
