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
        ForgeConfigSpec.DoubleValue width, height, eye, offset;
        double defaultOffset = 0.01;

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
        // eye: середина полосы в пикселях от низа головы
        add("zombie", "Зомби", 4);
        add("husk", "Кадавр", 4);
        add("drowned", "Утопленник", 4);
        add("zombie_villager", "Зомби-житель", 4);
        add("skeleton", "Скелет", 4);
        add("stray", "Зимогор", 4);
        add("wither_skeleton", "Визер-скелет", 4);
        add("villager", "Житель", 4);
        add("wandering_trader", "Торговец", 4);
        add("witch", "Ведьма", 4);
        add("pillager", "Разбойник", 4);
        add("vindicator", "Поборник", 4);
        add("evoker", "Заклинатель", 4);
        add("illusioner", "Иллюзионист", 4);
        add("piglin", "Пиглин", 5);
        add("piglin_brute", "Брутальный пиглин", 5);
        add("zombified_piglin", "Зомби-пиглин", 5);
        add("creeper", "Крипер", 5);
        Mob player = new Mob("Игрок", 3, true);
        player.defaultOffset = 0.55; // второй слой скина
        MOBS.put("player", player);
    }

    static {
        // у этих мобов поверх лица есть второй непрозрачный слой
        MOBS.get("drowned").defaultOffset = 0.26;
        MOBS.get("stray").defaultOffset = 0.26;
    }

    static void define(ForgeConfigSpec.Builder b) {
        b.push("bars");
        MOBS.forEach((id, m) -> {
            b.push(id);
            m.on = b.define("enabled", m.defaultOn);
            m.width = b.defineInRange("width", 1.0, 0.5, 3.0);
            m.height = b.defineInRange("heightPixels", 2.0, 0.5, 5.0);
            m.eye = b.defineInRange("eyePixel", m.defaultEye, 0.5, 9.5);
            m.offset = b.defineInRange("offset", m.defaultOffset, 0.0, 1.0);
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
