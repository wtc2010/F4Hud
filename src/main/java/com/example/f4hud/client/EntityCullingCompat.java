package com.example.f4hud.client;

import com.example.f4hud.F4HudMod;
import java.lang.reflect.Field;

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

   static Object suppress() {
      if (unavailable) {
         return null;
      } else {
         try {
            if (!fieldsReady) {
               Class var0 = Class.forName("dev.tr7zw.entityculling.EntityCullingModBase");
               instanceField = var0.getField("instance");
               configField = var0.getField("config");
               Class var1 = Class.forName("dev.tr7zw.entityculling.versionless.Config");
               skipEntityCullingField = var1.getField("skipEntityCulling");
               skipBlockEntityCullingField = var1.getField("skipBlockEntityCulling");
               fieldsReady = true;
            }

            Object var5 = instanceField.get(null);
            if (var5 == null) {
               return null;
            } else {
               Object var6 = configField.get(var5);
               if (var6 == null) {
                  return null;
               } else {
                  boolean var2 = skipEntityCullingField.getBoolean(var6);
                  boolean var3 = skipBlockEntityCullingField.getBoolean(var6);
                  skipEntityCullingField.setBoolean(var6, true);
                  skipBlockEntityCullingField.setBoolean(var6, true);
                  if (!suppressionLogged) {
                     suppressionLogged = true;
                     F4HudMod.LOGGER.info("[F4Hud] EntityCulling detected: culling is paused during the snapshot render pass");
                  }

                  return new boolean[]{var2, var3};
               }
            }
         } catch (Throwable var4) {
            unavailable = true;
            F4HudMod.LOGGER.warn("[F4Hud] EntityCulling soft-compat unavailable; entities in the window may flicker", var4);
            return null;
         }
      }
   }

   static void restore(Object var0) {
      if (var0 instanceof boolean[] var1) {
         try {
            Object var2 = instanceField.get(null);
            if (var2 == null) {
               return;
            }

            Object var3 = configField.get(var2);
            if (var3 == null) {
               return;
            }

            skipEntityCullingField.setBoolean(var3, var1[0]);
            skipBlockEntityCullingField.setBoolean(var3, var1[1]);
         } catch (Throwable var4) {
         }
      }
   }
}
