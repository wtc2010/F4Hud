package com.example.f4hud.client;

import com.example.f4hud.F4HudMod;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import net.minecraft.client.renderer.LevelRenderer;

public final class IrisCompat {
   private static boolean checked;
   private static Method isShaderPackInUseMethod;
   private static Object apiInstance;
   private static long nextRetryMillis;
   private static long lastCheckMillis;
   private static boolean cachedActive;
   private static boolean loggedDetected;
   private static Boolean pipelineFieldKnown;

   private IrisCompat() {
   }

   public static boolean isIrisLoaded() {
      return ensureApi() || hasIrisPipelineField();
   }

   public static boolean hasIrisPipelineField() {
      if (pipelineFieldKnown != null) {
         return pipelineFieldKnown;
      } else {
         boolean var0 = false;

         try {
            for (Field var4 : LevelRenderer.class.getDeclaredFields()) {
               if ("WorldRenderingPipeline".equals(var4.getType().getSimpleName())) {
                  var0 = true;
                  break;
               }
            }
         } catch (Throwable var5) {
            return false;
         }

         pipelineFieldKnown = var0;
         if (var0 && !loggedDetected) {
            loggedDetected = true;
            F4HudMod.LOGGER.info("[F4Hud] Iris detected via LevelRenderer.pipeline; shader-aware picture-in-picture is enabled");
         }

         return var0;
      }
   }

   public static boolean shadersActive() {
      if (!ensureApi()) {
         return false;
      } else {
         long var0 = System.currentTimeMillis();
         if (var0 - lastCheckMillis < 500L) {
            return cachedActive;
         } else {
            lastCheckMillis = var0;

            boolean var2;
            try {
               var2 = Boolean.TRUE.equals(isShaderPackInUseMethod.invoke(apiInstance));
            } catch (Throwable var4) {
               isShaderPackInUseMethod = null;
               apiInstance = null;
               checked = false;
               nextRetryMillis = var0 + 5000L;
               return cachedActive;
            }

            cachedActive = var2;
            return var2;
         }
      }
   }

   private static boolean ensureApi() {
      if (checked) {
         return isShaderPackInUseMethod != null;
      } else if (System.currentTimeMillis() < nextRetryMillis) {
         return false;
      } else {
         try {
            Class var0 = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Method var1 = var0.getMethod("getInstance");
            Object var2 = var1.invoke(null);
            Method var3 = var0.getMethod("isShaderPackInUse");
            if (var2 != null) {
               apiInstance = var2;
               isShaderPackInUseMethod = var3;
               checked = true;
               if (!loggedDetected) {
                  loggedDetected = true;
                  F4HudMod.LOGGER.info("[F4Hud] Iris detected; shader-aware picture-in-picture is enabled");
               }
            }
         } catch (ClassNotFoundException var4) {
            checked = true;
         } catch (Throwable var5) {
            nextRetryMillis = System.currentTimeMillis() + 5000L;
         }

         return isShaderPackInUseMethod != null;
      }
   }
}
