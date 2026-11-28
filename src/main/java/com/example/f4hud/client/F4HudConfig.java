package com.example.f4hud.client;

import com.example.f4hud.F4HudMod;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;

public final class F4HudConfig {
   private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
   public static final String ANCHOR_TOP_RIGHT = "TOP_RIGHT";
   public static final String ANCHOR_TOP_LEFT = "TOP_LEFT";
   public static final String ANCHOR_BOTTOM_RIGHT = "BOTTOM_RIGHT";
   public static final String ANCHOR_BOTTOM_LEFT = "BOTTOM_LEFT";
   private static final String[] ANCHORS = new String[]{"TOP_RIGHT", "TOP_LEFT", "BOTTOM_RIGHT", "BOTTOM_LEFT"};
   public static final String SHADER_PHOTO = "PHOTO";
   public static final String SHADER_FOLLOW = "FOLLOW";
   public static final String SHADER_LIVE = "LIVE";
   private static final String[] SHADER_MODES = new String[]{"PHOTO", "FOLLOW", "LIVE"};
   private static F4HudConfig instance;
   public String anchor = "TOP_RIGHT";
   public int widthPercent = 30;
   public int offsetX = 12;
   public int offsetY = 12;
   public boolean border = true;
   public float opacity = 1.0F;
   public float fov = 70.0F;
   public boolean live = false;
   public int updateIntervalMs = 100;
   public boolean hideWithGui = true;
   public boolean showPlayer = false;
   public String shaderMode = "PHOTO";

   private F4HudConfig() {
   }

   public static F4HudConfig get() {
      if (instance == null) {
         instance = load();
      }

      return instance;
   }

   public static String[] anchors() {
      return (String[])ANCHORS.clone();
   }

   public String nextShaderMode() {
      for (int var1 = 0; var1 < SHADER_MODES.length; var1++) {
         if (SHADER_MODES[var1].equals(this.shaderMode)) {
            this.shaderMode = SHADER_MODES[(var1 + 1) % SHADER_MODES.length];
            return this.shaderMode;
         }
      }

      this.shaderMode = "PHOTO";
      return this.shaderMode;
   }

   public String nextAnchor() {
      for (int var1 = 0; var1 < ANCHORS.length; var1++) {
         if (ANCHORS[var1].equals(this.anchor)) {
            this.anchor = ANCHORS[(var1 + 1) % ANCHORS.length];
            return this.anchor;
         }
      }

      this.anchor = "TOP_RIGHT";
      return this.anchor;
   }

   public void sanitize() {
      boolean var1 = false;

      for (String var5 : ANCHORS) {
         if (var5.equals(this.anchor)) {
            var1 = true;
            break;
         }
      }

      if (!var1) {
         this.anchor = "TOP_RIGHT";
      }

      this.widthPercent = clampInt(this.widthPercent, 10, 90);
      this.offsetX = clampInt(this.offsetX, 0, 400);
      this.offsetY = clampInt(this.offsetY, 0, 400);
      if (Float.isNaN(this.opacity)) {
         this.opacity = 1.0F;
      }

      this.opacity = Math.max(0.15F, Math.min(1.0F, this.opacity));
      if (Float.isNaN(this.fov)) {
         this.fov = 70.0F;
      }

      this.fov = Math.max(30.0F, Math.min(110.0F, this.fov));
      this.updateIntervalMs = clampInt(this.updateIntervalMs, 33, 2000);
      boolean var7 = false;

      for (String var6 : SHADER_MODES) {
         if (var6.equals(this.shaderMode)) {
            var7 = true;
            break;
         }
      }

      if (!var7) {
         this.shaderMode = "PHOTO";
      }
   }

   private static int clampInt(int var0, int var1, int var2) {
      return Math.max(var1, Math.min(var2, var0));
   }

   private static Path configPath() {
      Minecraft var0 = Minecraft.getInstance();
      Path var1 = var0.gameDirectory.toPath().resolve("config");
      return var1.resolve("f4hud-client.json");
   }

   private static F4HudConfig load() {
      F4HudConfig var0 = new F4HudConfig();

      try {
         Path var1 = configPath();
         if (Files.exists(var1)) {
            try (BufferedReader var2 = Files.newBufferedReader(var1, StandardCharsets.UTF_8)) {
               F4HudConfig var3 = (F4HudConfig)GSON.fromJson(var2, F4HudConfig.class);
               if (var3 != null) {
                  var0 = var3;
               }
            }
         }
      } catch (Throwable var7) {
         F4HudMod.LOGGER.warn("[F4Hud] failed to read config, using defaults", var7);
      }

      var0.sanitize();
      instance = var0;
      return var0;
   }

   public static void save() {
      try {
         Path var0 = configPath();
         Files.createDirectories(var0.getParent());

         try (BufferedWriter var1 = Files.newBufferedWriter(var0, StandardCharsets.UTF_8)) {
            GSON.toJson(get(), var1);
         }
      } catch (Throwable var6) {
         F4HudMod.LOGGER.warn("[F4Hud] failed to write config", var6);
      }
   }
}
