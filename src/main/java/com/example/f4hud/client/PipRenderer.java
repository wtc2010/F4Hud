package com.example.f4hud.client;

import com.example.f4hud.F4HudMod;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.lang.reflect.Method;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent.Pre;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent.Stage;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Quaternionf;
import org.lwjgl.opengl.GL30;

@EventBusSubscriber(
   modid = "f4hud",
   value = {Dist.CLIENT}
)
public final class PipRenderer {
   public static final int PIP_W = 320;
   public static final int PIP_H = 180;
   private static final float NEAR = 0.1F;
   private static final float FAR = 4096.0F;
   private static TextureTarget target;
   private static TextureTarget saveTarget;
   private static DynamicTexture texture;
   private static NativeImage image;
   private static ResourceLocation textureLocation;
   private static boolean rendering;
   private static boolean failed;
   private static boolean hasFrame;
   private static boolean frameRequested = true;
   private static boolean pendingCopyCapture;
   private static long lastFrameMillis;
   private static boolean lastIrisLoaded;
   private static boolean shaderLiveBroken;
   private static long shaderLiveRetryAt;
   private static int shaderLiveAttempts;
   private static final long WARMUP_MS = 800L;
   private static final long WARMUP_MAX_MS = 3000L;
   private static long warmupStartMillis = -1L;
   private static long warmupUntilMillis;
   private static boolean sodiumChecked;
   private static Method sodiumInstanceMethod;
   private static Method sodiumTerrainCompleteMethod;
   private static long lastDebugMillis;
   private static Method methodSetPosition;
   private static Method methodSetRotation;
   private static boolean outOfRange;
   private static double outOfRangeBlocks;

   private PipRenderer() {
   }

   public static void requestFrame() {
      frameRequested = true;
   }

   public static void requestCopyCapture() {
      pendingCopyCapture = true;
      frameRequested = true;
   }

   public static void onToggled() {
      frameRequested = true;
      failed = false;
      hasFrame = false;
      shaderLiveBroken = false;
      shaderLiveAttempts = 0;
      shaderLiveRetryAt = 0L;
      pendingCopyCapture = !F4HudConfig.get().live && !irisMode();
      long var0 = System.currentTimeMillis();
      warmupStartMillis = var0;
      warmupUntilMillis = var0 + 800L;
   }

   @SubscribeEvent
   public static void onRenderLevelStage(RenderLevelStageEvent var0) {
      if (!irisMode()) {
         if (var0.getStage() == Stage.AFTER_LEVEL) {
            if (PipState.active && pendingCopyCapture) {
               Minecraft var7 = Minecraft.getInstance();
               if (var7.level != null && var7.player != null) {
                  try {
                     ensureTargets(var7);
                     copyMainFramebuffer(var7);
                     pendingCopyCapture = false;
                     hasFrame = true;
                     failed = false;
                  } catch (Throwable var6) {
                     pendingCopyCapture = false;
                     failed = true;
                     F4HudMod.LOGGER.error("[F4Hud] frozen frame capture failed", var6);
                  }
               }
            }
         } else if (var0.getStage() == Stage.AFTER_PARTICLES) {
            if (!pendingCopyCapture && F4HudConfig.get().live) {
               if (PipState.active && !rendering && !failed) {
                  Minecraft var1 = Minecraft.getInstance();
                  if (var1.level != null && var1.player != null) {
                     F4HudConfig var2 = F4HudConfig.get();
                     long var3 = System.currentTimeMillis();
                     boolean var5;
                     if (var2.live) {
                        var5 = hasFrame ? var3 - lastFrameMillis >= (long)Math.max(33, var2.updateIntervalMs) : true;
                     } else {
                        var5 = frameRequested || !hasFrame || var3 < warmupUntilMillis;
                        if (var5 && var3 < warmupUntilMillis && sodiumTerrainIncomplete() && var3 - warmupStartMillis < 3000L) {
                           warmupUntilMillis = var3 + 100L;
                        }
                     }

                     if (var5) {
                        renderFrame(var1, var0);
                     }
                  }
               }
            }
         }
      }
   }

   @SubscribeEvent
   public static void onRenderGuiPre(Pre var0) {
      if (PipState.active && !rendering) {
         Minecraft var1 = Minecraft.getInstance();
         if (var1.level != null && var1.player != null) {
            if (irisMode()) {
               if (var1.screen == null) {
                  try {
                     onShaderFrame(var1, var0.getPartialTick());
                  } catch (Throwable var3) {
                     failed = true;
                     hasFrame = false;
                     F4HudMod.LOGGER.error("[F4Hud] shader-mode frame failed", var3);
                  }
               }
            }
         }
      }
   }

   private static void onShaderFrame(Minecraft var0, DeltaTracker var1) {
      F4HudConfig var2 = F4HudConfig.get();
      long var3 = System.currentTimeMillis();
      if ("FOLLOW".equals(var2.shaderMode)) {
         if (!hasFrame || var3 - lastFrameMillis >= (long)Math.max(33, var2.updateIntervalMs)) {
            captureMainScreen(var0);
         }
      } else if (!"LIVE".equals(var2.shaderMode) || shaderLiveBroken && var3 < shaderLiveRetryAt) {
         if (frameRequested || !hasFrame) {
            captureMainScreen(var0);
         }
      } else {
         boolean var5 = !hasFrame || frameRequested || shaderLiveBroken || var3 - lastFrameMillis >= (long)Math.max(33, var2.updateIntervalMs);
         if (var5) {
            shaderLiveBroken = false;

            try {
               renderSecondPass(var0, var0.levelRenderer, var1, false);
               shaderLiveAttempts = 0;
            } catch (Throwable var7) {
               shaderLiveBroken = true;
               shaderLiveAttempts++;
               shaderLiveRetryAt = System.currentTimeMillis() + Math.min(60000L, 5000L << Math.min(shaderLiveAttempts - 1, 4));
               frameRequested = true;
               hasFrame = false;
               failed = false;
               if (shaderLiveAttempts == 1) {
                  F4HudMod.LOGGER
                     .warn("[F4Hud] shader-mode realtime render failed; falling back to photo snapshot (settings -> shader mode, K). Detail:", var7);
               } else {
                  F4HudMod.LOGGER.warn("[F4Hud] shader-mode realtime render still failing ({} attempt(s)): {}", shaderLiveAttempts, String.valueOf(var7));
               }
            }
         }
      }
   }

   private static void captureMainScreen(Minecraft var0) {
      try {
         ensureTargets(var0);
         copyMainFramebuffer(var0);
         hasFrame = true;
         failed = false;
         frameRequested = false;
         lastFrameMillis = System.currentTimeMillis();
      } catch (Throwable var2) {
         failed = true;
         hasFrame = false;
         F4HudMod.LOGGER.error("[F4Hud] photo capture failed", var2);
      }
   }

   private static boolean irisMode() {
      boolean var0 = IrisCompat.isIrisLoaded();
      if (var0 != lastIrisLoaded) {
         lastIrisLoaded = var0;
         frameRequested = true;
         failed = false;
         hasFrame = false;
         shaderLiveBroken = false;
         shaderLiveAttempts = 0;
         shaderLiveRetryAt = 0L;
         F4HudMod.LOGGER
            .info(
               "[F4Hud] Iris {}; PiP uses the {}",
               var0 ? "detected" : "not present",
               var0 ? "GUI-stage path (photo / follow / experimental live)" : "second-pass path"
            );
      }

      return var0;
   }

   private static void renderFrame(Minecraft var0, RenderLevelStageEvent var1) {
      try {
         renderSecondPass(var0, var1.getLevelRenderer(), var1.getPartialTick(), true);
      } catch (Throwable var3) {
         failed = true;
         hasFrame = false;
         F4HudMod.LOGGER.error("[F4Hud] PIP render failed; the overlay will show a hint instead", var3);
      }
   }

   private static void renderSecondPass(Minecraft var0, LevelRenderer var1, DeltaTracker var2, boolean var3) throws Throwable {
      if (var3 && IrisCompat.isIrisLoaded()) {
         throw new IllegalStateException("nested second-pass render skipped: Iris is installed");
      } else {
         float var4 = var2.getGameTimeDeltaPartialTick(false);
         F4HudConfig var5 = F4HudConfig.get();
         double var6;
         double var8;
         double var10;
         float var12;
         float var13;
         if (PipState.poseCaptured) {
            var6 = PipState.camX;
            var8 = PipState.camY;
            var10 = PipState.camZ;
            var12 = PipState.camYaw;
            var13 = PipState.camPitch;
         } else {
            Camera var14 = var0.gameRenderer.getMainCamera();
            Vec3 var15 = var14.getPosition();
            var6 = var15.x;
            var8 = var15.y;
            var10 = var15.z;
            var12 = var14.getYRot();
            var13 = var14.getXRot();
         }

         // 1.1.9: 小窗相机与玩家距离超过渲染距离后，那一带区块已经不在客户端可见集合里，
         // 继续渲染只会得到一片空白；此时保留上一帧并提示按 R 重新取景。
         if (!Boolean.getBoolean("f4hud.debugIgnoreRange")) {
            double varPoseDistSqr = var0.player.getEyePosition(var4).distanceToSqr(var6, var8, var10);
            int varRenderDist = Math.max(4, var0.options.renderDistance().get());
            double varRangeBlocks = Math.max(48.0, (double)varRenderDist * 16.0 - 32.0);
            if (varPoseDistSqr > varRangeBlocks * varRangeBlocks) {
               if (!outOfRange) {
                  F4HudMod.LOGGER
                     .info(
                        "[F4Hud] PiP pose is {} blocks away from the player (render distance {} chunks); keeping the last frame",
                        (double)Math.round(Math.sqrt(varPoseDistSqr) * 10.0) / 10.0,
                        varRenderDist
                     );
               }

               outOfRange = true;
               outOfRangeBlocks = (double)Math.round(Math.sqrt(varPoseDistSqr) * 10.0) / 10.0;
               frameRequested = false;
               lastFrameMillis = System.currentTimeMillis();
               return;
            }
         }

         outOfRange = false;
         RenderTarget var46 = var0.getMainRenderTarget();
         boolean[] var47 = new boolean[]{false};
         rendering = true;

         try {
            ensureTargets(var0);
            Camera var16;
            if (Boolean.getBoolean("f4hud.debugMainCamera")) {
               var16 = var0.gameRenderer.getMainCamera();
            } else {
               var16 = new Camera();
               double var17 = var0.player.getEyePosition(var4).distanceToSqr(var6, var8, var10);
               boolean var19 = var5.showPlayer && var17 > 6.25;
               var16.setup(var0.level, var0.player, var19, false, var4);
               setCameraPose(var16, var6, var8, var10, var12, var13);
               if (Boolean.getBoolean("f4hud.debugLog")) {
                  long var20 = System.currentTimeMillis();
                  if (var20 - lastDebugMillis > 1000L) {
                     lastDebugMillis = var20;
                     F4HudMod.LOGGER
                        .info(
                           "[F4Hud] pip cam: showSelf={} eyeDist={} camEntity={} detached={} camPos={} player={}",
                           new Object[]{
                              var19,
                              (double)Math.round(Math.sqrt(var17) * 100.0) / 100.0,
                              var16.getEntity(),
                              var16.isDetached(),
                              var0.player.getEyePosition(var4),
                              var0.player.position()
                           }
                        );
                  }
               }
            }

            Matrix4f var48 = new Matrix4f().setPerspective((float)Math.toRadians((double)var5.fov), 1.7777778F, NEAR, FAR);
            Matrix4f var18 = new Matrix4f().rotation(var16.rotation().conjugate(new Quaternionf()));
            Vec3 var49 = var16.getPosition();
            RenderTarget var50 = var0.getMainRenderTarget();
            ensureSaveTarget(var50.width, var50.height);
            blitFramebuffer(var50.frameBufferId, saveTarget.frameBufferId, var50.width, var50.height, saveTarget.width, saveTarget.height);
            blitDepthFramebuffer(var50.frameBufferId, saveTarget.frameBufferId, var50.width, var50.height);
            GL30.glBindFramebuffer(36160, var50.frameBufferId);
            RenderSystem.disableScissor();
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.depthMask(true);
            RenderSystem.clear(16640, true);
            Object var21 = null;
            Matrix4f var22 = new Matrix4f(RenderSystem.getProjectionMatrix());
            VertexSorting var23 = RenderSystem.getVertexSorting();
            Matrix4fStack var24 = RenderSystem.getModelViewStack();
            var24.pushMatrix();
            var24.identity();

            try {
               RenderSystem.setProjectionMatrix(var48, VertexSorting.DISTANCE_TO_ORIGIN);
               RenderSystem.applyModelViewMatrix();
               if (!Boolean.getBoolean("f4hud.debugNoCullFrustum")) {
                  var1.prepareCullFrustum(var49, var18, var48);
               }

               var21 = Boolean.getBoolean("f4hud.debugNoEcCompat") ? null : EntityCullingCompat.suppress();
               var1.renderLevel(var2, false, var16, var0.gameRenderer, var0.gameRenderer.lightTexture(), var18, var48);
            } finally {
               EntityCullingCompat.restore(var21);
               var24.popMatrix();
               RenderSystem.setProjectionMatrix(var22, var23);
               RenderSystem.applyModelViewMatrix();
            }

            blitFramebuffer(var50.frameBufferId, target.frameBufferId, var50.width, var50.height, 320, 180);
            blitFramebuffer(saveTarget.frameBufferId, var50.frameBufferId, saveTarget.width, saveTarget.height, var50.width, var50.height);
            blitDepthFramebuffer(saveTarget.frameBufferId, var50.frameBufferId, var50.width, var50.height);
            var47[0] = true;
            captureFrame();
            hasFrame = true;
            frameRequested = false;
            lastFrameMillis = System.currentTimeMillis();
         } finally {
            rendering = false;
            if (!var47[0] && saveTarget != null) {
               try {
                  blitFramebuffer(saveTarget.frameBufferId, var46.frameBufferId, saveTarget.width, saveTarget.height, var46.width, var46.height);
                  blitDepthFramebuffer(saveTarget.frameBufferId, var46.frameBufferId, var46.width, var46.height);
               } catch (Throwable var43) {
               }
            }

            try {
               target.unbindWrite();
            } catch (Throwable var42) {
            }

            try {
               var46.bindWrite(false);
            } catch (Throwable var41) {
            }

            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            RenderSystem.disableDepthTest();
            RenderSystem.depthMask(false);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
         }
      }
   }

   private static void copyMainFramebuffer(Minecraft var0) {
      RenderTarget var1 = var0.getMainRenderTarget();

      try {
         GL30.glBindFramebuffer(36008, var1.frameBufferId);
         GL30.glBindFramebuffer(36009, target.frameBufferId);
         GL30.glBlitFramebuffer(0, 0, var1.width, var1.height, 0, 0, 320, 180, 16384, 9729);
      } finally {
         GL30.glBindFramebuffer(36160, var1.frameBufferId);
      }

      RenderSystem.bindTexture(target.getColorTextureId());
      image.downloadTexture(0, false);
      image.applyToAllPixels(var0x -> var0x | 0xFF000000);
      image.flipY();
      texture.upload();
   }

   private static void captureFrame() {
      RenderSystem.bindTexture(target.getColorTextureId());
      image.downloadTexture(0, false);
      image.applyToAllPixels(var0 -> var0 | 0xFF000000);
      image.flipY();
      texture.upload();
   }

   public static void draw(GuiGraphics var0) {
      if (PipState.active) {
         Minecraft var1 = Minecraft.getInstance();
         F4HudConfig var2 = F4HudConfig.get();
         if (!var2.hideWithGui || !var1.options.hideGui) {
            int var3 = var0.guiWidth();
            int var4 = var0.guiHeight();
            int var5 = Math.max(48, Math.min(Math.round((float)(var3 * var2.widthPercent) / 100.0F), var3 - 8));
            int var6 = Math.max(27, Math.round((float)var5 * 9.0F / 16.0F));
            boolean var7 = var2.anchor.endsWith("LEFT");
            boolean var8 = var2.anchor.startsWith("TOP");
            int var9 = var7 ? var2.offsetX : var3 - var2.offsetX - var5;
            int var10 = var8 ? var2.offsetY : var4 - var2.offsetY - var6;
            if (!failed && texture != null && hasFrame) {
               if (var2.border) {
                  var0.fill(var9 - 2, var10 - 2, var9 + var5 + 2, var10 + var6 + 2, -16777216);
                  var0.fill(var9 - 1, var10 - 1, var9 + var5 + 1, var10 + var6 + 1, -15066598);
               }

               var0.setColor(1.0F, 1.0F, 1.0F, var2.opacity);
               var0.blit(textureLocation, var9, var10, var5, var6, 0.0F, 0.0F, 320, 180, 320, 180);
               var0.setColor(1.0F, 1.0F, 1.0F, 1.0F);
               if (outOfRange) {
                  drawOutOfRangeBadge(var1, var0, var9, var10, var5, var6);
               }
            } else {
               drawHint(var1, var0, var9, var10, var5, var6);
            }
         }
      }
   }

   private static void drawOutOfRangeBadge(Minecraft var0, GuiGraphics var1, int var2, int var3, int var4, int var5) {
      try {
         MutableComponent var6 = Component.translatable("f4hud.hint.out_of_range");
         var1.fill(var2, var3, var2 + var4, var3 + 12, 1728053247);
         var1.drawString(var0.font, var6, var2 + 4, var3 + 2, 16763904, false);
      } catch (Throwable var7) {
         F4HudMod.LOGGER.error("[F4Hud] out-of-range badge draw failed", var7);
      }
   }

   private static void drawHint(Minecraft var0, GuiGraphics var1, int var2, int var3, int var4, int var5) {
      try {
         var1.fill(var2 - 1, var3 - 1, var2 + var4 + 1, var3 + var5 + 1, -16777216);
         var1.fill(var2, var3, var2 + var4, var3 + var5, Integer.MIN_VALUE);
         MutableComponent var6 = Component.translatable(failed ? "f4hud.hint.failed" : (outOfRange ? "f4hud.hint.out_of_range" : "f4hud.hint.waiting"));
         var1.drawString(var0.font, var6, var2 + 6, var3 + 6, 16777215, false);
      } catch (Throwable var7) {
         F4HudMod.LOGGER.error("[F4Hud] hint draw failed", var7);
      }
   }

   private static boolean sodiumTerrainIncomplete() {
      if (!sodiumChecked) {
         sodiumChecked = true;

         try {
            Class var0 = Class.forName("net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer");
            sodiumInstanceMethod = var0.getMethod("instanceNullable");
            sodiumTerrainCompleteMethod = var0.getMethod("isTerrainRenderComplete");
         } catch (Throwable var2) {
            sodiumInstanceMethod = null;
            sodiumTerrainCompleteMethod = null;
         }
      }

      if (sodiumInstanceMethod == null) {
         return false;
      } else {
         try {
            Object var3 = sodiumInstanceMethod.invoke(null);
            return var3 == null ? false : !(Boolean)sodiumTerrainCompleteMethod.invoke(var3);
         } catch (Throwable var1) {
            sodiumInstanceMethod = null;
            return false;
         }
      }
   }

   private static void ensureSaveTarget(int var0, int var1) {
      if (saveTarget == null || saveTarget.width != var0 || saveTarget.height != var1) {
         if (saveTarget != null) {
            saveTarget.destroyBuffers();
         }

         saveTarget = new TextureTarget(var0, var1, true, false);
         saveTarget.createBuffers(var0, var1, false);
      }
   }

   private static void blitDepthFramebuffer(int var0, int var1, int var2, int var3) {
      try {
         GL30.glBindFramebuffer(36008, var0);
         GL30.glBindFramebuffer(36009, var1);
         GL30.glBlitFramebuffer(0, 0, var2, var3, 0, 0, var2, var3, 256, 9728);
      } catch (Throwable var8) {
      } finally {
         GL30.glBindFramebuffer(36160, 0);
      }
   }

   private static void blitFramebuffer(int var0, int var1, int var2, int var3, int var4, int var5) {
      try {
         GL30.glBindFramebuffer(36008, var0);
         GL30.glBindFramebuffer(36009, var1);
         GL30.glBlitFramebuffer(0, 0, var2, var3, 0, 0, var4, var5, 16384, 9729);
      } finally {
         GL30.glBindFramebuffer(36160, 0);
      }
   }

   private static void ensureTargets(Minecraft var0) {
      if (target == null) {
         target = new TextureTarget(320, 180, true, false);
         target.setClearColor(0.0F, 0.0F, 0.0F, 1.0F);
         target.createBuffers(320, 180, false);
      }

      if (image == null) {
         image = new NativeImage(320, 180, false);
      }

      if (texture == null) {
         texture = new DynamicTexture(image);
         texture.setFilter(false, false);
         textureLocation = ResourceLocation.fromNamespaceAndPath("f4hud", "pip");
         var0.getTextureManager().register(textureLocation, texture);
      }
   }

   private static void setCameraPose(Camera var0, double var1, double var3, double var5, float var7, float var8) {
      try {
         if (methodSetPosition == null) {
            methodSetPosition = Camera.class.getDeclaredMethod("setPosition", double.class, double.class, double.class);
            methodSetPosition.setAccessible(true);
         }

         if (methodSetRotation == null) {
            methodSetRotation = Camera.class.getDeclaredMethod("setRotation", float.class, float.class);
            methodSetRotation.setAccessible(true);
         }

         methodSetPosition.invoke(var0, var1, var3, var5);
         methodSetRotation.invoke(var0, var7, var8);
      } catch (Throwable var10) {
         throw new IllegalStateException("cannot set PiP camera pose", var10);
      }
   }
}
