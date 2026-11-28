package com.example.f4hud.client;

import com.mojang.blaze3d.platform.InputConstants.Type;
import net.minecraft.client.KeyMapping;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;

public class KeyBindings {
   public static final String CATEGORY = "category.f4hud";
   public static final KeyMapping TOGGLE_HUD = new KeyMapping("key.f4hud.toggle", Type.KEYSYM, 293, "category.f4hud");
   public static final KeyMapping REFRESH = new KeyMapping("key.f4hud.refresh", Type.KEYSYM, 296, "category.f4hud");
   public static final KeyMapping OPEN_SETTINGS = new KeyMapping("key.f4hud.settings", Type.KEYSYM, 75, "category.f4hud");

   private KeyBindings() {
   }

   public static void register(RegisterKeyMappingsEvent var0) {
      var0.register(TOGGLE_HUD);
      var0.register(REFRESH);
      var0.register(OPEN_SETTINGS);
   }
}
