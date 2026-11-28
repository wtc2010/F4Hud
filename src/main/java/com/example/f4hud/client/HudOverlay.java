package com.example.f4hud.client;

import com.example.f4hud.F4HudMod;
import java.util.Locale;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent.Post;

@EventBusSubscriber(
   modid = "f4hud",
   value = {Dist.CLIENT}
)
public class HudOverlay {
   @SubscribeEvent
   public static void onClientTick(Post var0) {
      Minecraft var1 = Minecraft.getInstance();

      while (KeyBindings.TOGGLE_HUD.consumeClick()) {
         togglePip(var1);
      }

      while (KeyBindings.REFRESH.consumeClick()) {
         refreshView(var1);
      }

      while (KeyBindings.OPEN_SETTINGS.consumeClick()) {
         if (var1.screen == null) {
            var1.setScreen(new F4HudConfigScreen(null));
         }
      }
   }

   private static void refreshView(Minecraft var0) {
      if (PipState.active && var0.player != null && var0.level != null) {
         if (!CamCompat.captureDetachedPose()) {
            Camera var1 = var0.gameRenderer.getMainCamera();
            PipState.capture(var1.getPosition(), var1.getYRot(), var1.getXRot());
         }

         PipRenderer.requestFrame();
         PipRenderer.requestCopyCapture();
         F4HudMod.LOGGER.info("[F4Hud] PiP view refreshed from the current camera");
      }
   }

   private static void togglePip(Minecraft var0) {
      if (var0.player != null && var0.level != null) {
         boolean var1 = !PipState.active;
         PipState.active = var1;
         if (var1) {
            F4HudConfig var2 = F4HudConfig.get();
            if (!CamCompat.captureDetachedPose()) {
               Camera var3 = var0.gameRenderer.getMainCamera();
               PipState.capture(var3.getPosition(), var3.getYRot(), var3.getXRot());
            }

            PipRenderer.onToggled();
            String var4 = IrisCompat.isIrisLoaded() ? "iris/" + var2.shaderMode.toLowerCase(Locale.ROOT) : (var2.live ? "realtime-snapshot" : "frozen");
            F4HudMod.LOGGER.info("[F4Hud] PiP opened (mode={})", var4);
         } else {
            PipState.deactivate();
            F4HudMod.LOGGER.info("[F4Hud] PiP closed");
         }
      } else {
         PipState.deactivate();
      }
   }

   @SubscribeEvent
   public static void onRenderGui(net.neoforged.neoforge.client.event.RenderGuiEvent.Post var0) {
      if (PipState.active) {
         try {
            PipRenderer.draw(var0.getGuiGraphics());
         } catch (Throwable var2) {
            F4HudMod.LOGGER.error("[F4Hud] overlay draw failed", var2);
         }
      }
   }
}
