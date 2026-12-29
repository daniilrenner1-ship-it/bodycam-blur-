package dev.bodycamfx;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.common.ForgeConfigSpec;

/** Список мобов (mob == null) или настройки полосы одного моба. */
final class BarScreen extends Screen {
    private final Screen parent;
    private final Bars.Mob mob;

    BarScreen(Screen parent, Bars.Mob mob) {
        super(Component.literal(mob == null ? "Полосы на глазах" : "Полоса: " + mob.title));
        this.parent = parent;
        this.mob = mob;
    }

    @Override
    protected void init() {
        if (mob == null) list();
        else editor();
    }

    private void list() {
        int i = 0;
        for (Bars.Mob m : Bars.MOBS.values()) {
            int x = i % 2 == 0 ? width / 2 - 182 : width / 2 + 2;
            int y = 18 + i / 2 * 20;
            i++;
            addRenderableWidget(CycleButton.onOffBuilder(m.on.get())
                    .create(x, y, 136, 18, Component.literal(m.title), (btn, v) -> m.on.set(v)));
            addRenderableWidget(Button.builder(Component.literal("Настр."),
                    b -> minecraft.setScreen(new BarScreen(parent, m))).bounds(x + 138, y, 42, 18).build());
        }
        int y = height - 22;
        addRenderableWidget(CycleButton.onOffBuilder(Config.EYES.get())
                .create(width / 2 - 182, y, 80, 20, Component.literal("Полосы"), (btn, v) -> Config.EYES.set(v)));
        addRenderableWidget(CycleButton.onOffBuilder(Config.FA_BARS.get())
                .create(width / 2 - 100, y, 80, 20, Component.literal("Fresh A."), (btn, v) -> Config.FA_BARS.set(v)));
        button("Все вкл", width / 2 - 18, y, 66, () -> all(true));
        button("Все выкл", width / 2 + 50, y, 66, () -> all(false));
        button("Назад", width / 2 + 118, y, 64, () -> minecraft.setScreen(new ConfigScreen(parent, false)));
    }

    private void all(boolean on) {
        Bars.MOBS.values().forEach(m -> m.on.set(on));
        rebuildWidgets();
    }

    private void editor() {
        int x = width / 2 - 100;
        addRenderableWidget(CycleButton.onOffBuilder(mob.on.get())
                .create(x, 20, 200, 20, Component.literal("Полоса"), (btn, v) -> mob.on.set(v)));
        slider("Ширина (от головы)", mob.width, 0.5, 3, x, 42);
        slider("Высота, пикселей", mob.height, 0.5, 5, x, 64);
        slider("Положение от низа головы", mob.eye, 0.5, 9.5, x, 86);
        slider("Отступ от лица, пикселей", mob.offset, 0.02, 1, x, 108);
        addRenderableWidget(CycleButton.onOffBuilder(mob.wrap.get())
                .create(x, 130, 200, 20, Component.literal("Заход на бока"), (btn, v) -> mob.wrap.set(v)));
        button("По умолчанию", x, 152, 200, () -> {
            mob.width.set(1.2);
            mob.height.set(2.0);
            mob.eye.set(mob.defaultEye);
            mob.offset.set(mob.defaultOffset);
            mob.wrap.set(true);
            rebuildWidgets();
        });
        button("Ширину и высоту — всем", x, 174, 200, () -> Bars.MOBS.values().forEach(m -> {
            m.width.set(mob.width.get());
            m.height.set(mob.height.get());
        }));
        button("Назад", x, 196, 200, () -> minecraft.setScreen(new BarScreen(parent, null)));
    }

    private void button(String name, int x, int y, int w, Runnable action) {
        addRenderableWidget(Button.builder(Component.literal(name), b -> action.run()).bounds(x, y, w, 20).build());
    }

    private void slider(String name, ForgeConfigSpec.DoubleValue setting, double min, double max, int x, int y) {
        addRenderableWidget(new AbstractSliderButton(x, y, 200, 20, Component.empty(),
                (setting.get() - min) / (max - min)) {
            {
                updateMessage();
            }

            @Override
            protected void updateMessage() {
                setMessage(Component.literal(String.format("%s: %.2f", name, min + this.value * (max - min))));
            }

            @Override
            protected void applyValue() {
                setting.set(Math.round((min + this.value * (max - min)) * 20) / 20.0);
            }
        });
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.drawCenteredString(font, title, width / 2, 6, 0xFFFFFF);
        super.render(g, mouseX, mouseY, partialTick);
    }

    @Override
    public void removed() {
        Config.SPEC.save();
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
