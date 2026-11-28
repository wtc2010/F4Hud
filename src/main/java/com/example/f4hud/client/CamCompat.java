package com.example.f4hud.client;

import com.example.f4hud.F4HudMod;
import java.lang.reflect.Method;
import net.minecraft.world.phys.Vec3;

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
      if (!checked) {
         checked = true;

         try {
            Class var0 = Class.forName("dev.thekryzzz.camutilities.state.CameraStateManager");
            Method var1 = var0.getMethod("getInstance");
            Object var2 = var1.invoke(null);
            if (var2 == null) {
               return;
            }

            Method var3 = var0.getMethod("isDetached");
            Method var4 = var0.getMethod("getDetachedX");
            Method var5 = var0.getMethod("getDetachedY");
            Method var6 = var0.getMethod("getDetachedZ");
            Method var7 = var0.getMethod("getDetachedYaw");
            Method var8 = var0.getMethod("getDetachedPitch");
            manager = var2;
            mIsDetached = var3;
            mX = var4;
            mY = var5;
            mZ = var6;
            mYaw = var7;
            mPitch = var8;
            F4HudMod.LOGGER.info("[F4Hud] CamUtilities detected, detached-camera integration enabled");
         } catch (Throwable var9) {
            manager = null;
         }
      }
   }

   public static boolean captureDetachedPose() {
      check();
      if (manager == null) {
         return false;
      } else {
         try {
            if (!Boolean.TRUE.equals(mIsDetached.invoke(manager))) {
               return false;
            } else {
               double var0 = ((Number)mX.invoke(manager)).doubleValue();
               double var2 = ((Number)mY.invoke(manager)).doubleValue();
               double var4 = ((Number)mZ.invoke(manager)).doubleValue();
               float var6 = ((Number)mYaw.invoke(manager)).floatValue();
               float var7 = ((Number)mPitch.invoke(manager)).floatValue();
               PipState.capture(new Vec3(var0, var2, var4), var6, var7);
               return true;
            }
         } catch (Throwable var8) {
            manager = null;
            return false;
         }
      }
   }
}
