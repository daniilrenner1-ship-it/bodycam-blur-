package dev.bodycamfx;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.lwjgl.glfw.GLFW;

final class ClientSetup {
    private static final String CATEGORY = "Bodycam FX";
    private static final KeyMapping MENU = key("Меню настроек", GLFW.GLFW_KEY_O);
    private static final KeyMapping TOGGLE_BLUR = key("Вкл/выкл блюр", GLFW.GLFW_KEY_J);
    private static final KeyMapping TOGGLE_BOX = key("Вкл/выкл обводку", GLFW.GLFW_KEY_H);

    private static KeyMapping key(String name, int code) {
        return new KeyMapping(name, InputConstants.Type.KEYSYM, code, CATEGORY);
    }

    static void init() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, Config.SPEC, "bodycamfx-v4-client.toml");
        ModLoadingContext.get().registerExtensionPoint(ConfigScreenHandler.ConfigScreenFactory.class,
                () -> new ConfigScreenHandler.ConfigScreenFactory((mc, parent) -> new ConfigScreen(parent, false)));
        FMLJavaModLoadingContext.get().getModEventBus().addListener((RegisterKeyMappingsEvent e) -> {
            e.register(MENU);
            e.register(TOGGLE_BLUR);
            e.register(TOGGLE_BOX);
        });
        MinecraftForge.EVENT_BUS.addListener(Overlay::onRenderStage);
        MinecraftForge.EVENT_BUS.addListener((RenderLivingEvent.Pre<?, ?> e) -> HeadCapture.attach(e));
        MinecraftForge.EVENT_BUS.addListener(ClientSetup::tick);
    }

    private static void tick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        while (MENU.consumeClick()) mc.setScreen(new ConfigScreen(null, false));
        while (TOGGLE_BLUR.consumeClick()) toggle(mc, Config.BLUR, "Блюр");
        while (TOGGLE_BOX.consumeClick()) toggle(mc, Config.BOX, "Обводка");
    }

    private static void toggle(Minecraft mc, ForgeConfigSpec.BooleanValue value, String name) {
        value.set(!value.get());
        Config.SPEC.save();
        if (mc.player != null) {
            mc.player.displayClientMessage(Component.literal(name + (value.get() ? ": вкл" : ": выкл")), true);
        }
    }
}
