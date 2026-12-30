package dev.bodycamfx;

import net.minecraftforge.common.ForgeConfigSpec;

/** Все настройки. Файл: config/bodycamfx-client.toml */
public final class Config {
    public enum BlurMode {
        ALWAYS("Всегда"), AFTER_DEATH("Только после смерти"), WHILE_ALIVE("Только у живых");
        public final String title;
        BlurMode(String t) { title = t; }
    }
    public enum BlurStyle {
        SMOOTH("Размытие"), PIXEL("Пиксели"), BLACK("Чёрная плашка");
        public final String title;
        BlurStyle(String t) { title = t; }
    }
    public enum BlurShape {
        OVAL("Овал"), RECT("Прямоугольник");
        public final String title;
        BlurShape(String t) { title = t; }
    }
    public enum Quality {
        LOW("Низкое", 8), MEDIUM("Среднее", 16), HIGH("Высокое", 40);
        public final String title;
        public final int ovalStrips;
        Quality(String t, int s) { title = t; ovalStrips = s; }
    }

    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue BLUR, BLUR_HOSTILE, BLUR_NEUTRAL, BLUR_FRIENDLY, BLUR_PLAYERS;
    public static final ForgeConfigSpec.EnumValue<BlurMode> BLUR_MODE;
    public static final ForgeConfigSpec.EnumValue<BlurStyle> BLUR_STYLE;
    public static final ForgeConfigSpec.EnumValue<BlurShape> BLUR_SHAPE;
    public static final ForgeConfigSpec.EnumValue<Quality> QUALITY;
    public static final ForgeConfigSpec.DoubleValue BLUR_STRENGTH, MOSAIC, BLUR_W, BLUR_H, BLUR_X, BLUR_Y, BLUR_DIST;
    public static final ForgeConfigSpec.BooleanValue EYES;
    public static final ForgeConfigSpec.BooleanValue BLUR_WITH_BAR;
    public static final ForgeConfigSpec.BooleanValue FA_BLUR, FA_BOX, FA_BARS, VISCERAL;

    public static final ForgeConfigSpec.BooleanValue BOX, NAMES, BOX_CORPSES, THROUGH_WALLS,
            BOX_HOSTILE, BOX_NEUTRAL, BOX_FRIENDLY, BOX_PLAYERS;
    public static final ForgeConfigSpec.DoubleValue THICKNESS, BOX_W, BOX_H, BOX_X, BOX_Y, NAME_SCALE, OPACITY, BOX_DIST;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        b.push("blur");
        BLUR = b.define("enabled", true);
        BLUR_MODE = b.defineEnum("mode", BlurMode.ALWAYS);
        BLUR_STYLE = b.defineEnum("style", BlurStyle.PIXEL);
        BLUR_SHAPE = b.defineEnum("shape", BlurShape.RECT);
        QUALITY = b.defineEnum("quality", Quality.MEDIUM);
        BLUR_STRENGTH = b.defineInRange("strength", 10.0, 2.0, 32.0);
        MOSAIC = b.defineInRange("mosaicCells", 6.0, 3.0, 32.0);
        BLUR_W = b.defineInRange("width", 1.1, 0.3, 3.0);
        BLUR_H = b.defineInRange("height", 1.1, 0.3, 3.0);
        BLUR_X = b.defineInRange("offsetX", 0.0, -2.0, 2.0);
        BLUR_Y = b.defineInRange("offsetY", 0.0, -2.0, 2.0);
        BLUR_DIST = b.defineInRange("distance", 48.0, 8.0, 128.0);
        BLUR_HOSTILE = b.define("hostile", true);
        BLUR_NEUTRAL = b.define("neutral", true);
        BLUR_FRIENDLY = b.define("friendly", true);
        BLUR_PLAYERS = b.define("players", true);
        EYES = b.define("eyes", false);
        BLUR_WITH_BAR = b.define("blurMobsWithBar", true);
        FA_BLUR = b.define("freshAnimationsBlur", true);
        FA_BARS = b.define("freshAnimationsBars", true);
        b.pop().push("outline");
        BOX = b.define("enabled", false);
        FA_BOX = b.define("freshAnimations", true);
        NAMES = b.define("names", true);
        BOX_CORPSES = b.define("corpses", false);
        THROUGH_WALLS = b.define("throughWalls", false);
        THICKNESS = b.defineInRange("thickness", 1.0, 1.0, 5.0);
        BOX_W = b.defineInRange("width", 1.0, 0.5, 2.0);
        BOX_H = b.defineInRange("height", 1.0, 0.5, 2.0);
        BOX_X = b.defineInRange("offsetX", 0.0, -1.0, 1.0);
        BOX_Y = b.defineInRange("offsetY", 0.0, -1.0, 1.0);
        NAME_SCALE = b.defineInRange("nameScale", 0.75, 0.3, 2.0);
        OPACITY = b.defineInRange("opacity", 1.0, 0.1, 1.0);
        BOX_DIST = b.defineInRange("distance", 32.0, 8.0, 128.0);
        BOX_HOSTILE = b.define("hostile", true);
        BOX_NEUTRAL = b.define("neutral", true);
        BOX_FRIENDLY = b.define("friendly", true);
        BOX_PLAYERS = b.define("players", true);
        b.pop();
        VISCERAL = b.define("visceralCompat", true);
        Bars.define(b);
        SPEC = b.build();
    }
}
