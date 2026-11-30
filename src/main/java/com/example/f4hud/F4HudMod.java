package com.example.f4hud;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModLoadingContext;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * F4Hud —— 按 F4 在屏幕角落弹出画中画小窗，冻结/实时预览一个固定视角，方便建筑对照。
 *
 * 1.1.0：参考 Vantage / CamUtilities 的做法，加入游戏内设置界面（位置、大小、视野、不透明度、
 * 边框、冻结/实时模式、刷新间隔）、按键绑定，以及 CamUtilities 分离相机联动。
 */
@Mod(F4HudMod.MOD_ID)
public class F4HudMod {
    public static final String MOD_ID = "f4hud";
    public static final Logger LOGGER = LoggerFactory.getLogger("F4Hud");

    public F4HudMod(IEventBus modEventBus) {
        // “模组列表 -> 配置”按钮打开本模组的设置界面（仅客户端）。
        if (FMLEnvironment.dist == Dist.CLIENT) {
            ModLoadingContext.get().registerExtensionPoint(IConfigScreenFactory.class,
                    () -> (container, parent) -> new com.example.f4hud.client.F4HudConfigScreen(parent));
        }
    }
}
