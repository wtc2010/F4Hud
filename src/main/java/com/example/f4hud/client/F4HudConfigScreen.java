package com.example.f4hud.client;

import java.util.Locale;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class F4HudConfigScreen extends Screen {
   private static final int ROW = 24;
   private static final int WIDGET_W = 150;
   private static final int GAP = 8;
   private final Screen parent;
   private final F4HudConfig config = F4HudConfig.get();

   public F4HudConfigScreen(Screen var1) {
      super(Component.translatable("f4hud.screen.title"));
      this.parent = var1;
   }

   protected void init() {
      short var1 = 308;
      int var2 = this.width / 2 - var1 / 2;
      int var3 = var2 + 150 + 8;
      int var4 = 36;
      int var5 = 36;
      this.addRenderableWidget(Button.builder(this.anchorLabel(), var1x -> {
         this.config.nextAnchor();
         var1x.setMessage(this.anchorLabel());
         PipRenderer.requestFrame();
      }).bounds(var2, var4, 150, 20).build());
      var4 += 24;
      this.addRenderableWidget(
         new F4HudConfigScreen.ValueSlider(
            var2,
            var4,
            150,
            20,
            "f4hud.option.width",
            10.0,
            90.0,
            1.0,
            0,
            () -> (double)this.config.widthPercent,
            var1x -> this.config.widthPercent = (int)Math.round(var1x)
         ) {
            @Override
            protected String suffix() {
               return "%";
            }
         }
      );
      var4 += 24;
      this.addRenderableWidget(
         new F4HudConfigScreen.ValueSlider(
            var2, var4, 150, 20, "f4hud.option.fov", 30.0, 110.0, 1.0, 0, () -> (double)this.config.fov, var1x -> this.config.fov = (float)var1x
         ) {
            @Override
            protected String suffix() {
               return "°";
            }
         }
      );
      var4 += 24;
      this.addRenderableWidget(
         new F4HudConfigScreen.ValueSlider(
            var2,
            var4,
            150,
            20,
            "f4hud.option.opacity",
            15.0,
            100.0,
            1.0,
            0,
            () -> (double)(this.config.opacity * 100.0F),
            var1x -> this.config.opacity = (float)(var1x / 100.0)
         ) {
            @Override
            protected String suffix() {
               return "%";
            }
         }
      );
      var4 += 24;
      this.addRenderableWidget(Button.builder(toggleLabel("f4hud.option.border", this.config.border), var1x -> {
         this.config.border = !this.config.border;
         var1x.setMessage(toggleLabel("f4hud.option.border", this.config.border));
         PipRenderer.requestFrame();
      }).bounds(var2, var4, 150, 20).build());
      var4 += 24;
      this.addRenderableWidget(Button.builder(toggleLabel("f4hud.option.show_player", this.config.showPlayer), var1x -> {
         this.config.showPlayer = !this.config.showPlayer;
         var1x.setMessage(toggleLabel("f4hud.option.show_player", this.config.showPlayer));
         PipRenderer.requestFrame();
      }).bounds(var2, var4, 150, 20).build());
      var4 += 24;
      this.addRenderableWidget(Button.builder(this.modeLabel(), var1x -> {
         this.config.live = !this.config.live;
         var1x.setMessage(this.modeLabel());
         PipRenderer.requestFrame();
      }).bounds(var3, var5, 150, 20).build());
      var5 += 24;
      if (IrisCompat.isIrisLoaded()) {
         this.addRenderableWidget(Button.builder(this.shaderModeLabel(), var1x -> {
            this.config.nextShaderMode();
            var1x.setMessage(this.shaderModeLabel());
            PipRenderer.requestFrame();
         }).bounds(var3, var5, 150, 20).build());
         var5 += 24;
      }

      this.addRenderableWidget(
         new F4HudConfigScreen.ValueSlider(
            var3,
            var5,
            150,
            20,
            "f4hud.option.interval",
            33.0,
            500.0,
            1.0,
            0,
            () -> (double)this.config.updateIntervalMs,
            var1x -> this.config.updateIntervalMs = (int)Math.round(var1x)
         ) {
            @Override
            protected String suffix() {
               return " ms";
            }
         }
      );
      var5 += 24;
      this.addRenderableWidget(Button.builder(toggleLabel("f4hud.option.hide_gui", this.config.hideWithGui), var1x -> {
         this.config.hideWithGui = !this.config.hideWithGui;
         var1x.setMessage(toggleLabel("f4hud.option.hide_gui", this.config.hideWithGui));
      }).bounds(var3, var5, 150, 20).build());
      var5 += 24;
      this.addRenderableWidget(
         new F4HudConfigScreen.ValueSlider(
            var3,
            var5,
            150,
            20,
            "f4hud.option.offset_x",
            0.0,
            200.0,
            1.0,
            0,
            () -> (double)this.config.offsetX,
            var1x -> this.config.offsetX = (int)Math.round(var1x)
         ) {
            @Override
            protected String suffix() {
               return " px";
            }
         }
      );
      var5 += 24;
      this.addRenderableWidget(
         new F4HudConfigScreen.ValueSlider(
            var3,
            var5,
            150,
            20,
            "f4hud.option.offset_y",
            0.0,
            200.0,
            1.0,
            0,
            () -> (double)this.config.offsetY,
            var1x -> this.config.offsetY = (int)Math.round(var1x)
         ) {
            @Override
            protected String suffix() {
               return " px";
            }
         }
      );
      int var6 = Math.min(var4 + 24 + 6, this.height - 28);
      this.addRenderableWidget(Button.builder(Component.translatable("f4hud.done"), var1x -> this.onClose()).bounds(this.width / 2 - 60, var6, 120, 20).build());
   }

   private Component anchorLabel() {
      String var2 = this.config.anchor;

      return Component.translatable("f4hud.option.anchor", new Object[]{Component.translatable(switch (var2) {
         case "TOP_LEFT" -> "f4hud.anchor.top_left";
         case "BOTTOM_RIGHT" -> "f4hud.anchor.bottom_right";
         case "BOTTOM_LEFT" -> "f4hud.anchor.bottom_left";
         default -> "f4hud.anchor.top_right";
      })});
   }

   private Component modeLabel() {
      return Component.translatable("f4hud.option.mode", new Object[]{Component.translatable(this.config.live ? "f4hud.mode.live" : "f4hud.mode.frozen")});
   }

   private Component shaderModeLabel() {
      String var2 = this.config.shaderMode;

      return Component.translatable("f4hud.option.shader_mode", new Object[]{Component.translatable(switch (var2) {
         case "FOLLOW" -> "f4hud.shader.follow";
         case "LIVE" -> "f4hud.shader.live";
         default -> "f4hud.shader.photo";
      })});
   }

   private static Component toggleLabel(String var0, boolean var1) {
      return Component.translatable(var0, new Object[]{Component.translatable(var1 ? "f4hud.value.on" : "f4hud.value.off")});
   }

   public void render(GuiGraphics var1, int var2, int var3, float var4) {
      this.renderBackground(var1, var2, var3, var4);
      super.render(var1, var2, var3, var4);
      var1.drawCenteredString(this.font, this.title, this.width / 2, 14, 16777215);
   }

   public void removed() {
      this.config.sanitize();
      F4HudConfig.save();
      PipRenderer.requestFrame();
      super.removed();
   }

   public void onClose() {
      if (this.minecraft != null) {
         this.minecraft.setScreen(this.parent);
      }
   }

   private static class ValueSlider extends AbstractSliderButton {
      private final String key;
      private final double min;
      private final double max;
      private final double step;
      private final double decimals;
      private final DoubleSupplier getter;
      private final DoubleConsumer setter;

      ValueSlider(
         int var1, int var2, int var3, int var4, String var5, double var6, double var8, double var10, int var12, DoubleSupplier var13, DoubleConsumer var14
      ) {
         super(var1, var2, var3, var4, Component.empty(), (Math.max(var6, Math.min(var8, var13.getAsDouble())) - var6) / (var8 - var6));
         this.key = var5;
         this.min = var6;
         this.max = var8;
         this.step = var10;
         this.decimals = (double)var12;
         this.getter = var13;
         this.setter = var14;
         this.updateMessage();
      }

      protected String suffix() {
         return "";
      }

      private double current() {
         double var1 = this.min + this.value * (this.max - this.min);
         if (this.step > 0.0) {
            var1 = (double)Math.round(var1 / this.step) * this.step;
         }

         return Math.max(this.min, Math.min(this.max, var1));
      }

      protected void updateMessage() {
         if (this.key != null) {
            double var1 = this.current();
            String var3 = this.decimals > 0.0 ? String.format(Locale.ROOT, "%." + (int)this.decimals + "f", var1) : Long.toString(Math.round(var1));
            this.setMessage(Component.translatable(this.key, new Object[]{var3 + this.suffix()}));
         }
      }

      protected void applyValue() {
         if (this.getter != null) {
            this.setter.accept(this.current());
            this.updateMessage();
            PipRenderer.requestFrame();
         }
      }
   }
}
