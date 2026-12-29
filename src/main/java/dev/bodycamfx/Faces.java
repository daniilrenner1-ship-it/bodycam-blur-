package dev.bodycamfx;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

/** Размеры голов и глаз ванильных мобов в пикселях модели (16 пикселей = 1 блок). */
final class Faces {
    /**
     * pivotY/pivotF: точка поворота головы (высота и вынос вперёд). bottom: низ головы над ней.
     * w, h, d: размер головы. front: от точки поворота до лица. eyeY: глаза над низом головы.
     */
    private record Shape(float scale, double pivotY, double pivotF, double bottom, double w, double h, double d,
                         double front, double eyeY, double eyeH) {}

    /** Голова в мире. forward/up: куда смотрит лицо. eyeY/eyeH = NaN, если глаза неизвестны. */
    record Face(Vec3 center, Vec3 right, Vec3 up, Vec3 forward, double w, double h, double d,
                double eyeY, double eyeH) {}

    private static final Map<EntityType<?>, Shape> SHAPES = new HashMap<>();

    private static void add(Shape s, EntityType<?>... types) {
        for (EntityType<?> t : types) SHAPES.put(t, s);
    }

    private static Shape biped(float scale, double neck, double w, double h, double eyeY) {
        return new Shape(scale, neck, 0, 0, w, h, 8, 4, eyeY, 2);
    }

    static {
        add(biped(0.9375f, 24, 8, 10, 3.0), EntityType.VILLAGER, EntityType.WANDERING_TRADER, EntityType.WITCH);
        add(biped(0.9375f, 24, 8, 10, 4.0), EntityType.PILLAGER,
                EntityType.VINDICATOR, EntityType.EVOKER, EntityType.ILLUSIONER);
        add(biped(1f, 24, 8, 10, 3.0), EntityType.ZOMBIE_VILLAGER);
        add(biped(0.9375f, 24, 8, 8, 3.5), EntityType.PLAYER);
        add(biped(1f, 24, 8, 8, 3.5), EntityType.ZOMBIE, EntityType.DROWNED, EntityType.SKELETON, EntityType.STRAY);
        add(biped(1.0625f, 24, 8, 8, 3.5), EntityType.HUSK);
        add(biped(1.2f, 24, 8, 8, 3.5), EntityType.WITHER_SKELETON);
        add(biped(1f, 24, 10, 8, 3.5), EntityType.PIGLIN, EntityType.PIGLIN_BRUTE, EntityType.ZOMBIFIED_PIGLIN);
        add(biped(1f, 38, 8, 8, 3.5), EntityType.ENDERMAN);
        add(biped(1f, 18, 8, 8, 4.5), EntityType.CREEPER);
        add(new Shape(1f, 31, 2, 2, 8, 10, 8, 5.5, 5, 2), EntityType.IRON_GOLEM);
        add(new Shape(1f, 20, 8, -4, 8, 8, 6, 6, 5, 2), EntityType.COW, EntityType.MOOSHROOM);
        add(new Shape(1f, 12, 6, -4, 8, 8, 8, 8, 4.5, 2), EntityType.PIG);
        add(new Shape(1f, 18, 8, -2, 6, 6, 8, 6, 3.5, 2), EntityType.SHEEP);
        add(new Shape(1f, 9, 4, 0, 4, 6, 3, 2, 4.5, 1.5), EntityType.CHICKEN);
        add(new Shape(1f, 9, 3, -4, 8, 8, 8, 8, 4, 3), EntityType.SPIDER);
        add(new Shape(0.7f, 9, 3, -4, 8, 8, 8, 8, 4, 3), EntityType.CAVE_SPIDER);
    }

    /** Ширина, высота и глубина головы в пикселях модели. */
    static double[] dims(EntityType<?> type) {
        Shape s = SHAPES.get(type);
        return s == null ? new double[]{8, 8, 8} : new double[]{s.w, s.h, s.d};
    }

    /** Голова у верхушки хитбокса для гуманоидов; для остальных обычный расчёт. */
    static Face onHitbox(LivingEntity e, float partial, AABB box) {
        Face f = of(e, partial);
        Shape s = SHAPES.get(e.getType());
        if (s == null || s.pivotF != 0 || e.getPose() == Pose.SLEEPING) return f;
        Vec3 c = box.getCenter();
        return new Face(new Vec3(c.x, box.maxY - f.h() / 2, c.z), f.right(), f.up(), f.forward(),
                f.w(), f.h(), f.d(), f.eyeY(), f.eyeH());
    }

    /** Вектор взгляда и «верха» головы: [right, up, forward]. */
    static Vec3[] axes(LivingEntity e, float partial) {
        double yaw = Math.toRadians(Mth.rotLerp(partial, e.yHeadRotO, e.yHeadRot));
        double pitch = Math.toRadians(Mth.lerp(partial, e.xRotO, e.getXRot()));
        Vec3 r = new Vec3(-Math.cos(yaw), 0, -Math.sin(yaw));
        Vec3 u = new Vec3(-Math.sin(yaw) * Math.sin(pitch), Math.cos(pitch), Math.cos(yaw) * Math.sin(pitch));
        Vec3 f = new Vec3(-Math.sin(yaw) * Math.cos(pitch), -Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch));
        return new Vec3[]{r, u, f};
    }

    static Face of(LivingEntity e, float partial) {
        Vec3[] a = axes(e, partial);
        Shape s = SHAPES.get(e.getType());
        boolean biped = s != null && s.pivotF == 0;
        if (s == null || e.getPose() == Pose.SLEEPING || (e.isBaby() && !biped)) {
            // Неизвестный моб: куб по размеру хитбокса на уровне глаз, без полосы
            double size = Mth.clamp(e.getBbWidth() * 0.9, 0.3, 2.0);
            Vec3 c = e.getEyePosition(partial);
            if (e.getBbHeight() <= e.getBbWidth() * 1.8) {
                double yaw = Math.toRadians(Mth.rotLerp(partial, e.yBodyRotO, e.yBodyRot));
                c = c.add(-Math.sin(yaw) * e.getBbWidth() * 0.6, 0, Math.cos(yaw) * e.getBbWidth() * 0.6);
            }
            return new Face(c, a[0], a[1], a[2], size, size, size, Double.NaN, Double.NaN);
        }
        double body = 1, head = 1;
        if (e.isBaby()) {
            String id = EntityType.getKey(e.getType()).getPath();
            boolean villager = id.equals("villager");
            body = villager ? 0.5 : 0.53;
            head = villager ? 0.5 : 0.75;
        }
        double px = s.scale / 16.0;
        double yaw = Math.toRadians(Mth.rotLerp(partial, e.yBodyRotO, e.yBodyRot));
        Vec3 pivot = e.getPosition(partial).add(-Math.sin(yaw) * s.pivotF * px,
                s.pivotY * px * body - (e.isCrouching() ? 0.25 : 0), Math.cos(yaw) * s.pivotF * px);
        double hp = px * head;
        Vec3 center = pivot.add(a[1].scale((s.bottom + s.h / 2) * hp)).add(a[2].scale((s.front - s.d / 2) * hp));
        return new Face(center, a[0], a[1], a[2], s.w * hp, s.h * hp, s.d * hp,
                (s.eyeY - s.h / 2) * hp, s.eyeH * hp);
    }
}
