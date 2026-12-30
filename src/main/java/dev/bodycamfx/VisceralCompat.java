package dev.bodycamfx;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.ModList;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Связь с Visceral через рефлексию: мод не нужен для сборки, его код сюда не копируется.
 * Проверено по структуре Visceral 1.1.2.
 */
final class VisceralCompat {
    /** head == null, если голову определить не удалось. */
    record Body(LivingEntity entity, boolean alive, double seconds, AABB box, Head head) {}
    record Head(Vec3 center, Vector3d half, Quaterniond rot) {}

    private static boolean broken;

    static Map<LivingEntity, Body> bodies() {
        Map<LivingEntity, Body> out = new HashMap<>();
        if (broken || !Config.VISCERAL.get() || !ModList.get().isLoaded("visceral")) return out;
        try {
            Class<?> api = Class.forName("dev.tomer.visceral.api.VisceralBodies");
            List<?> list = (List<?>) api.getMethod("bodies").invoke(null);
            if (list.isEmpty()) return out;

            Class<?> managerClass = Class.forName("dev.tomer.visceral.client.RagdollManager");
            Object manager = managerClass.getMethod("get").invoke(null);
            Map<Object, Object> corpses = new HashMap<>();
            for (Object corpse : (List<?>) managerClass.getMethod("corpses").invoke(manager)) {
                corpses.put(field(corpse, "entity"), corpse);
            }

            for (Object raw : list) {
                Object[] row = (Object[]) raw;
                LivingEntity entity = (LivingEntity) row[0];
                double[] p = (double[]) row[3]; // по 10 чисел на часть: центр, полуразмеры, поворот
                int parts = p.length / 10;
                if (parts == 0) continue;
                AABB box = null;
                for (int i = 0; i < parts; i++) {
                    int o = i * 10;
                    double r = Math.max(p[o + 3], Math.max(p[o + 4], p[o + 5]));
                    AABB part = new AABB(p[o] - r, p[o + 1] - r, p[o + 2] - r, p[o] + r, p[o + 1] + r, p[o + 2] + r);
                    box = box == null ? part : box.minmax(part);
                }
                Head head = null;
                int h = headIndex(corpses.get(entity));
                if (h >= 0 && h < parts) {
                    int o = h * 10;
                    head = new Head(new Vec3(p[o], p[o + 1], p[o + 2]),
                            new Vector3d(p[o + 3], p[o + 4], p[o + 5]),
                            new Quaterniond(p[o + 6], p[o + 7], p[o + 8], p[o + 9]));
                }
                Object corpse = corpses.get(entity);
                // после перезахода Visceral восстанавливает трупы с «живой» сущностью, поэтому флагу API мало
                boolean alive = (Boolean) row[1] && corpse != null && (Boolean) field(corpse, "knockdown")
                        && entity.level().getEntity(entity.getId()) == entity;
                out.put(entity, new Body(entity, alive, (Double) row[2], box, head));
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            broken = true; // другая версия Visceral: остальной мод продолжает работать
            com.mojang.logging.LogUtils.getLogger().warn("Bodycam FX: Visceral compat disabled", e);
        }
        return out;
    }

    private static int headIndex(Object corpse) throws ReflectiveOperationException {
        if (corpse == null) return -1;
        Object ragdoll = field(corpse, "ragdoll");
        Object rig = field(corpse, "rig");
        if (rig == null) return -1;
        for (Object bone : (List<?>) field(rig, "bones")) {
            Object role = field(bone, "role");
            if (role != null && ((Enum<?>) role).name().equals("HEAD")) {
                return ((List<?>) field(ragdoll, "bodies")).indexOf(field(bone, "body"));
            }
        }
        return -1;
    }

    private static Object field(Object o, String name) throws ReflectiveOperationException {
        return o.getClass().getField(name).get(o);
    }
}
