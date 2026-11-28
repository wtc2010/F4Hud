package com.example.f4hud;

import com.example.f4hud.client.F4HudConfigScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModLoadingContext;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mod("f4hud")
public class F4HudMod {
   public static final String MOD_ID = "f4hud";
   public static final Logger LOGGER = LoggerFactory.getLogger("F4Hud");

   public F4HudMod(IEventBus var1) {
      if (FMLEnvironment.dist == Dist.CLIENT) {
         ModLoadingContext.get().registerExtensionPoint(IConfigScreenFactory.class, () -> (var0, var1x) -> new F4HudConfigScreen(var1x));
      }
   }
}
