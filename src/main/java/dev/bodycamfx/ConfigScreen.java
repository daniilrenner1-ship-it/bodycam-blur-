package dev.bodycamfx;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.common.ForgeConfigSpec;

import java.util.function.Function;

/** Две вкладки. Фон не затемняется, поэтому изменения видны в мире сразу. */
final class ConfigScreen extends Screen {
    private static final int W = 154, ROW = 21;
    private final Screen parent;
    private final boolean outline;
    private int index;

    ConfigScreen(Screen parent, boolean outline) {
        super(Component.literal("Bodycam FX"));
        this.parent = parent;
        this.outline = outline;
    }

    @Override
    protected void init() {
        index = 0;
        addRenderableWidget(Button.builder(Component.literal(outline ? "Блюр" : "[ Блюр ]"),
                x -> minecraft.setScreen(new ConfigScreen(parent, false))).bounds(width / 2 - 155, 4, 100, 20).build());
        addRenderableWidget(Button.builder(Component.literal(outline ? "[ Обводка ]" : "Обводка"),
                x -> minecraft.setScreen(new ConfigScreen(parent, true))).bounds(width / 2 - 50, 4, 100, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Полосы"),
                x -> minecraft.setScreen(new BarScreen(parent, null))).bounds(width / 2 + 55, 4, 100, 20).build());
        if (outline) {
            toggle("Обводка", Config.BOX);
            toggle("Fresh Animations", Config.FA_BOX);
            toggle("Имена", Config.NAMES);
            toggle("На трупах", Config.BOX_CORPSES);
            toggle("Сквозь стены", Config.THROUGH_WALLS);
            slider("Толщина", Config.THICKNESS, 1, 5);
            slider("Прозрачность", Config.OPACITY, 0.1, 1);
            slider("Ширина", Config.BOX_W, 0.5, 2);
            slider("Высота", Config.BOX_H, 0.5, 2);
            slider("Сдвиг X", Config.BOX_X, -1, 1);
            slider("Сдвиг Y", Config.BOX_Y, -1, 1);
            slider("Размер имени", Config.NAME_SCALE, 0.3, 2);
            slider("Дальность", Config.BOX_DIST, 8, 128);
            toggle("Враждебные", Config.BOX_HOSTILE);
            toggle("Нейтральные", Config.BOX_NEUTRAL);
            toggle("Мирные", Config.BOX_FRIENDLY);
            toggle("Игроки", Config.BOX_PLAYERS);
        } else {
            toggle("Блюр", Config.BLUR);
            choice("Режим", Config.BLUR_MODE, Config.BlurMode.values(), m -> m.title);
            choice("Вид", Config.BLUR_STYLE, Config.BlurStyle.values(), m -> m.title);
            choice("Форма", Config.BLUR_SHAPE, Config.BlurShape.values(), m -> m.title);
            choice("Качество", Config.QUALITY, Config.Quality.values(), m -> m.title);
            slider("Сила размытия", Config.BLUR_STRENGTH, 2, 32);
            slider("Клеток мозаики", Config.MOSAIC, 3, 32);
            slider("Ширина", Config.BLUR_W, 0.3, 3);
            slider("Высота", Config.BLUR_H, 0.3, 3);
            slider("Сдвиг X", Config.BLUR_X, -2, 2);
            slider("Сдвиг Y", Config.BLUR_Y, -2, 2);
            slider("Дальность", Config.BLUR_DIST, 8, 128);
            toggle("Враждебные", Config.BLUR_HOSTILE);
            toggle("Нейтральные", Config.BLUR_NEUTRAL);
            toggle("Мирные", Config.BLUR_FRIENDLY);
            toggle("Игроки", Config.BLUR_PLAYERS);
            toggle("Fresh Animations", Config.FA_BLUR);
            toggle("Visceral (трупы)", Config.VISCERAL);
            toggle("Блюр с полосой", Config.BLUR_WITH_BAR);
        }
        addRenderableWidget(Button.builder(Component.literal("Готово"), x -> onClose())
                .bounds(width / 2 - W / 2, height - 24, W, 20).build());
    }

    private void place(Function<int[], AbstractWidget> factory) {
        int x = index % 2 == 0 ? width / 2 - W - 2 : width / 2 + 2;
        int y = 28 + index / 2 * ROW;
        index++;
        addRenderableWidget(factory.apply(new int[]{x, y}));
    }

    private void toggle(String name, ForgeConfigSpec.BooleanValue value) {
        place(p -> CycleButton.onOffBuilder(value.get())
                .create(p[0], p[1], W, 20, Component.literal(name), (btn, v) -> value.set(v)));
    }

    private <E extends Enum<E>> void choice(String name, ForgeConfigSpec.EnumValue<E> value, E[] all,
                                            Function<E, String> title) {
        place(p -> CycleButton.<E>builder(v -> Component.literal(title.apply(v)))
                .withValues(all).withInitialValue(value.get())
                .create(p[0], p[1], W, 20, Component.literal(name), (btn, v) -> value.set(v)));
    }

    private void slider(String name, ForgeConfigSpec.DoubleValue setting, double min, double max) {
        place(p -> new AbstractSliderButton(p[0], p[1], W, 20, Component.empty(), (setting.get() - min) / (max - min)) {
            {
                updateMessage();
            }

            @Override
            protected void updateMessage() {
                setMessage(Component.literal(String.format("%s: %.2f", name, min + this.value * (max - min))));
            }

            @Override
            protected void applyValue() {
                setting.set(Math.round((min + this.value * (max - min)) * 100) / 100.0);
            }
        });
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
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
