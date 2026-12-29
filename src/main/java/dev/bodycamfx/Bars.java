package dev.bodycamfx;

import net.minecraft.world.entity.EntityType;
import net.minecraftforge.common.ForgeConfigSpec;

import java.util.LinkedHashMap;
import java.util.Map;

/** Настройки полосы на глазах для каждого моба. eye: центр глаз в пикселях от низа головы. */
final class Bars {
    static final class Mob {
        final String title;
        final double defaultEye;
        final boolean defaultOn;
        ForgeConfigSpec.BooleanValue on;
        ForgeConfigSpec.DoubleValue width, height, eye;

        private Mob(String title, double eye, boolean on) {
            this.title = title;
            this.defaultEye = eye;
            this.defaultOn = on;
        }
    }

    static final Map<String, Mob> MOBS = new LinkedHashMap<>();

    private static void add(String id, String title, double eye) {
        MOBS.put(id, new Mob(title, eye, true));
    }

    static {
        // 4-й пиксель снизу = центр 3.5; 5-6-й пиксели = центр 5
        add("zombie", "Зомби", 3.5);
        add("husk", "Кадавр", 3.5);
        add("drowned", "Утопленник", 3.5);
        add("zombie_villager", "Зомби-житель", 3.5);
        add("skeleton", "Скелет", 3.5);
        add("stray", "Зимогор", 3.5);
        add("wither_skeleton", "Визер-скелет", 3.5);
        add("villager", "Житель", 3.5);
        add("wandering_trader", "Торговец", 3.5);
        add("witch", "Ведьма", 3.5);
        add("pillager", "Разбойник", 3.5);
        add("vindicator", "Поборник", 3.5);
        add("evoker", "Заклинатель", 3.5);
        add("illusioner", "Иллюзионист", 3.5);
        add("piglin", "Пиглин", 5);
        add("piglin_brute", "Брутальный пиглин", 5);
        add("zombified_piglin", "Зомби-пиглин", 5);
        add("creeper", "Крипер", 5);
        MOBS.put("player", new Mob("Игрок", 3.5, false));
    }

    static void define(ForgeConfigSpec.Builder b) {
        b.push("bars");
        MOBS.forEach((id, m) -> {
            b.push(id);
            m.on = b.define("enabled", m.defaultOn);
            m.width = b.defineInRange("width", 1.0, 0.5, 2.0);
            m.height = b.defineInRange("heightPixels", 2.0, 0.5, 5.0);
            m.eye = b.defineInRange("eyePixel", m.defaultEye, 0.5, 9.5);
            b.pop();
        });
        b.pop();
    }

    /** Настройки для моба или null, если полоса ему не положена. */
    static Mob of(EntityType<?> type) {
        var key = EntityType.getKey(type);
        return key.getNamespace().equals("minecraft") ? MOBS.get(key.getPath()) : null;
    }
}
