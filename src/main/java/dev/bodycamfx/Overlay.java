package dev.bodycamfx;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.math.Axis;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.animal.Panda;
import net.minecraft.world.entity.animal.goat.Goat;
import net.minecraft.world.entity.animal.horse.Llama;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Spider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

final class Overlay {
    private enum Kind { HOSTILE, NEUTRAL, FRIENDLY, PLAYER }

    /** corners: 8 углов головы; eyes: левый конец, правый конец, низ и верх полосы (или null). */
    private record Target(LivingEntity entity, Kind kind, boolean dead, AABB box, boolean corpse,
                          Vec3 head, Vec3[] corners, Vec3[] eyes, double dist) {}

    private static final Matrix4f MATRIX = new Matrix4f();
    private static float partial;
    private static final Matrix4f VIEW_INVERSE = new Matrix4f();
    /** Кого мы видели живым: только у них можно запомнить, где у головы лицо. */
    private static final Map<LivingEntity, Boolean> SEEN_ALIVE = new WeakHashMap<>();
    /** Для трупов: где у куска головы лицо и макушка, запоминается в момент смерти. */
    private static final Map<LivingEntity, Vector3d[]> CORPSE_FACES = new WeakHashMap<>();

    static void onRenderStage(RenderLevelStageEvent e) {
        if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            HeadCapture.HEADS.clear(); // до отрисовки мобов
        } else if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            VIEW_INVERSE.set(e.getPoseStack().last().pose()).invert();
            MATRIX.set(e.getProjectionMatrix()).mul(e.getPoseStack().last().pose());
            partial = e.getPartialTick();
        } else if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            // Рисуем до руки и пост-эффектов камеры: искажения ложатся на рамки так же, как на мобов
            draw();
        }
    }

    private static void draw() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null
                || (!Config.BLUR.get() && !Config.BOX.get() && !Config.EYES.get())) return;
        List<Target> targets = collect(mc);
        targets.sort((x, y) -> Double.compare(y.dist, x.dist)); // дальние первыми
        if (targets.isEmpty()) return;

        int width = mc.getMainRenderTarget().width, height = mc.getMainRenderTarget().height;
        RenderSystem.backupProjectionMatrix();
        RenderSystem.setProjectionMatrix(new Matrix4f().setOrtho(0, width, height, 0, 1000, 21000),
                VertexSorting.ORTHOGRAPHIC_Z);
        PoseStack view = RenderSystem.getModelViewStack();
        view.pushPose();
        view.setIdentity();
        view.translate(0, 0, -11000);
        RenderSystem.applyModelViewMatrix();
        RenderSystem.clear(256, Minecraft.ON_OSX); // только глубина

        GuiGraphics g = new GuiGraphics(mc, mc.renderBuffers().bufferSource());
        if (Config.BLUR.get()) for (Target t : targets) blur(mc, g, t);
        if (Config.EYES.get()) for (Target t : targets) eyes(mc, g, t);
        if (Config.BOX.get()) for (Target t : targets) box(mc, g, t);
        g.flush();

        view.popPose();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.restoreProjectionMatrix();
    }

    private static List<Target> collect(Minecraft mc) {
        List<Target> out = new ArrayList<>();
        Camera cam = mc.gameRenderer.getMainCamera();
        Map<LivingEntity, VisceralCompat.Body> ragdolls = VisceralCompat.bodies();
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity living) || entity instanceof ArmorStand) continue;
            if (ragdolls.containsKey(living) || living.isInvisible() || living.isSpectator()) continue;
            if (living == cam.getEntity() && !cam.isDetached()) continue;
            Vec3 pos = living.getPosition(partial);
            AABB box = living.getBoundingBox().move(pos.subtract(living.position()));
            SEEN_ALIVE.put(living, true);
            Vec3 center;
            Vec3[] corners, eyes;
            Vector3f[] drawn = HeadCapture.HEADS.get(living);
            if (drawn != null) {
                corners = toWorld(cam, drawn);
                center = average(corners, 0, 0);
                eyes = modelEyes(cam, corners, Faces.eyeFraction(living.getType()));
            } else {
                // модель без доступной головы: считаем по таблице и хитбоксу
                Faces.Face f = Faces.of(living, partial);
                center = f.center();
                corners = corners(center, f.right().scale(f.w() / 2), f.up().scale(f.h() / 2),
                        f.forward().scale(f.d() / 2));
                eyes = eyeLine(center, f.right(), f.up(), f.forward(), f);
            }
            out.add(new Target(living, kind(living), living.isDeadOrDying(), box, false, center, corners, eyes,
                    pos.distanceTo(cam.getPosition())));
        }
        for (VisceralCompat.Body body : ragdolls.values()) {
            LivingEntity living = body.entity();
            if (living == cam.getEntity() && !cam.isDetached()) continue;
            VisceralCompat.Head head = body.head();
            Vec3 center = null;
            Vec3[] corners = null, eyes = null;
            if (head != null) {
                center = head.center();
                Quaterniond q = head.rot();
                corners = corners(center, rotate(q, head.half().x, 0, 0), rotate(q, 0, head.half().y, 0),
                        rotate(q, 0, 0, head.half().z));
                Vector3d[] local = CORPSE_FACES.get(living);
                if (local == null && body.seconds() < 0.5 && SEEN_ALIVE.containsKey(living)) {
                    Vec3[] a = Faces.axes(living, partial);
                    Quaterniond inv = new Quaterniond(q).invert();
                    local = new Vector3d[]{vector(a[0]).rotate(inv), vector(a[1]).rotate(inv),
                            vector(a[2]).rotate(inv)};
                    CORPSE_FACES.put(living, local);
                }
                if (local != null) {
                    eyes = eyeLine(center, rotate(q, local[0].x, local[0].y, local[0].z),
                            rotate(q, local[1].x, local[1].y, local[1].z),
                            rotate(q, local[2].x, local[2].y, local[2].z), Faces.of(living, partial));
                }
            }
            out.add(new Target(living, kind(living), !body.alive(), body.box(), true, center, corners, eyes,
                    body.box().getCenter().distanceTo(cam.getPosition())));
        }
        return out;
    }

    private static Vec3[] toWorld(Camera cam, Vector3f[] view) {
        Vec3[] out = new Vec3[8];
        for (int i = 0; i < 8; i++) {
            Vector3f v = VIEW_INVERSE.transformPosition(new Vector3f(view[i]));
            out[i] = cam.getPosition().add(v.x, v.y, v.z);
        }
        return out;
    }

    /** Среднее углов, у которых биты из mask равны value. */
    private static Vec3 average(Vec3[] c, int mask, int value) {
        Vec3 sum = Vec3.ZERO;
        int n = 0;
        for (int i = 0; i < 8; i++) {
            if ((i & mask) == value) {
                sum = sum.add(c[i]);
                n++;
            }
        }
        return sum.scale(1.0 / n);
    }

    /** Полоса на глазах по нарисованной голове: поворачивается и наклоняется вместе с ней. */
    private static Vec3[] modelEyes(Camera cam, Vec3[] c, double[] eye) {
        if (eye == null) return null;
        Vec3 face = average(c, 4, 0);
        Vec3 forward = face.subtract(average(c, 4, 4)).normalize();
        Vec3 up = average(c, 2, 0).subtract(average(c, 2, 2));
        Vec3 side = average(c, 1, 1).subtract(average(c, 1, 0)).scale(0.5 * Config.EYES_W.get());
        // eye[0] считается от низа головы, face лежит на середине высоты
        Vec3 mid = face.add(up.scale(eye[0] - 0.5 + Config.EYES_Y.get() * 0.5)).add(forward.scale(0.01));
        if (cam.getPosition().subtract(mid).normalize().dot(forward) < 0.15) return null;
        Vec3 half = up.scale(eye[1] * Config.EYES_H.get() / 2);
        return new Vec3[]{mid.subtract(side), mid.add(side), mid.subtract(half), mid.add(half)};
    }

    private static Vector3d vector(Vec3 v) {
        return new Vector3d(v.x, v.y, v.z);
    }

    private static Vec3 rotate(Quaterniond q, double x, double y, double z) {
        Vector3d v = new Vector3d(x, y, z).rotate(q);
        return new Vec3(v.x, v.y, v.z);
    }

    private static Vec3[] corners(Vec3 c, Vec3 r, Vec3 u, Vec3 f) {
        Vec3[] out = new Vec3[8];
        for (int i = 0; i < 8; i++) {
            out[i] = c.add(r.scale((i & 1) == 0 ? -1 : 1)).add(u.scale((i & 2) == 0 ? -1 : 1))
                    .add(f.scale((i & 4) == 0 ? -1 : 1));
        }
        return out;
    }

    /** null, если глаза неизвестны или лицо отвёрнуто от камеры. */
    private static Vec3[] eyeLine(Vec3 center, Vec3 r, Vec3 u, Vec3 f, Faces.Face face) {
        if (Double.isNaN(face.eyeY())) return null;
        double h = face.eyeH() * Config.EYES_H.get();
        Vec3 mid = center.add(f.scale(face.d() / 2 + 0.01))
                .add(u.scale(face.eyeY() + Config.EYES_Y.get() * face.h() / 2));
        Vec3 cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        if (cam.subtract(mid).normalize().dot(f) < 0.15) return null;
        Vec3 side = r.scale(face.w() / 2 * Config.EYES_W.get());
        return new Vec3[]{mid.subtract(side), mid.add(side), mid.subtract(u.scale(h / 2)), mid.add(u.scale(h / 2))};
    }

    private static Kind kind(LivingEntity e) {
        if (e instanceof Player) return Kind.PLAYER;
        if (e instanceof NeutralMob || e instanceof Spider || e instanceof Llama
                || e instanceof Goat || e instanceof Panda) return Kind.NEUTRAL;
        if (e instanceof Enemy || e.getType().getCategory() == net.minecraft.world.entity.MobCategory.MONSTER) {
            return Kind.HOSTILE;
        }
        return Kind.FRIENDLY;
    }

    private static boolean visible(Minecraft mc, Vec3 point) {
        Vec3 from = mc.gameRenderer.getMainCamera().getPosition();
        return mc.level.clip(new ClipContext(from, point, ClipContext.Block.VISUAL,
                ClipContext.Fluid.NONE, mc.player)).getType() == HitResult.Type.MISS;
    }

    /** Мир -> пиксели кадра; null, если точка позади камеры. */
    private static float[] project(Minecraft mc, Vec3 p) {
        Vec3 c = mc.gameRenderer.getMainCamera().getPosition();
        Vector4f v = new Vector4f((float) (p.x - c.x), (float) (p.y - c.y), (float) (p.z - c.z), 1f);
        MATRIX.transform(v);
        if (v.w <= 0.05f) return null;
        return new float[]{(v.x / v.w * 0.5f + 0.5f) * mc.getMainRenderTarget().width,
                (0.5f - v.y / v.w * 0.5f) * mc.getMainRenderTarget().height};
    }

    private static boolean faceAllowed(Minecraft mc, Target t) {
        if (t.head == null || t.dist > Config.BLUR_DIST.get()) return false;
        boolean allowed = switch (t.kind) {
            case HOSTILE -> Config.BLUR_HOSTILE.get();
            case NEUTRAL -> Config.BLUR_NEUTRAL.get();
            case FRIENDLY -> Config.BLUR_FRIENDLY.get();
            case PLAYER -> Config.BLUR_PLAYERS.get();
        };
        boolean mode = switch (Config.BLUR_MODE.get()) {
            case ALWAYS -> true;
            case AFTER_DEATH -> t.dead;
            case WHILE_ALIVE -> !t.dead;
        };
        // у лежащего трупа центр головы может касаться пола, поэтому проверяем и точку выше
        return allowed && mode && (visible(mc, t.head) || visible(mc, t.head.add(0, 0.25, 0)));
    }

    private static void blur(Minecraft mc, GuiGraphics g, Target t) {
        if (!faceAllowed(mc, t)) return;
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (Vec3 corner : t.corners) {
            float[] p = project(mc, corner);
            if (p == null) return;
            minX = Math.min(minX, p[0]);
            maxX = Math.max(maxX, p[0]);
            minY = Math.min(minY, p[1]);
            maxY = Math.max(maxY, p[1]);
        }
        double w = maxX - minX, h = maxY - minY;
        double rx = w / 2 * 1.1 * Config.BLUR_W.get(), ry = h / 2 * 1.1 * Config.BLUR_H.get();
        double cx = (minX + maxX) / 2 + Config.BLUR_X.get() * w, cy = (minY + maxY) / 2 - Config.BLUR_Y.get() * h;
        int x0 = (int) Math.floor(cx - rx), x1 = (int) Math.ceil(cx + rx);
        int y0 = (int) Math.floor(cy - ry), y1 = (int) Math.ceil(cy + ry);

        if (Config.BLUR_STYLE.get() != Config.BlurStyle.BLACK) {
            g.flush();
            Blur.apply(x0, y0, x1, y1);
        } else if (Config.BLUR_SHAPE.get() == Config.BlurShape.RECT) {
            g.fill(x0, y0, x1, y1, 0xFF000000);
        } else {
            int strips = Config.QUALITY.get().ovalStrips;
            for (int i = 0; i < strips; i++) {
                double dy = (i + 0.5) / strips * 2 - 1;
                double half = rx * Math.sqrt(1 - dy * dy);
                g.fill((int) (cx - half), y0 + i * (y1 - y0) / strips,
                        (int) (cx + half), y0 + (i + 1) * (y1 - y0) / strips, 0xFF000000);
            }
        }
    }

    private static void eyes(Minecraft mc, GuiGraphics g, Target t) {
        if (t.eyes == null || !faceAllowed(mc, t)) return;
        float[] left = project(mc, t.eyes[0]), right = project(mc, t.eyes[1]);
        float[] low = project(mc, t.eyes[2]), high = project(mc, t.eyes[3]);
        if (left == null || right == null || low == null || high == null) return;
        int length = Math.round((float) Math.hypot(right[0] - left[0], right[1] - left[1]));
        int thick = Math.max(1, Math.round((float) Math.hypot(high[0] - low[0], high[1] - low[1])));
        g.pose().pushPose();
        g.pose().translate((left[0] + right[0]) / 2, (left[1] + right[1]) / 2, 0);
        float angle = (float) Math.atan2(right[1] - left[1], right[0] - left[0]);
        // угол держим в пределах ±90°, чтобы квад не вывернулся изнанкой
        if (angle > Math.PI / 2) angle -= (float) Math.PI;
        if (angle < -Math.PI / 2) angle += (float) Math.PI;
        g.pose().mulPose(Axis.ZP.rotation(angle));
        g.fill(-length / 2, -thick / 2, length - length / 2, thick - thick / 2, 0xFF000000);
        g.pose().popPose();
    }

    private static void box(Minecraft mc, GuiGraphics g, Target t) {
        if (t.dist > Config.BOX_DIST.get() || (t.dead && !Config.BOX_CORPSES.get())) return;
        boolean allowed = switch (t.kind) {
            case HOSTILE -> Config.BOX_HOSTILE.get();
            case NEUTRAL -> Config.BOX_NEUTRAL.get();
            case FRIENDLY -> Config.BOX_FRIENDLY.get();
            case PLAYER -> Config.BOX_PLAYERS.get();
        };
        if (!allowed) return;
        AABB b = t.box;
        if (!Config.THROUGH_WALLS.get() && !visible(mc, b.getCenter())
                && !visible(mc, new Vec3(b.getCenter().x, b.maxY - 0.1, b.getCenter().z))) return;

        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        List<Vec3> points = new ArrayList<>();
        if (t.corpse) {
            for (int i = 0; i < 8; i++) {
                points.add(new Vec3((i & 1) == 0 ? b.minX : b.maxX,
                        (i & 2) == 0 ? b.minY : b.maxY, (i & 4) == 0 ? b.minZ : b.maxZ));
            }
        } else {
            // ширина хитбокса поперёк взгляда: рамка не раздувается из-за глубины
            Vector3f look = mc.gameRenderer.getMainCamera().getLookVector();
            Vec3 side = new Vec3(-look.z(), 0, look.x()).normalize().scale(b.getXsize() / 2);
            Vec3 c = b.getCenter();
            for (double y : new double[]{b.minY, b.maxY}) {
                points.add(new Vec3(c.x, y, c.z).add(side));
                points.add(new Vec3(c.x, y, c.z).subtract(side));
            }
        }
        if (!t.corpse && t.corners != null) java.util.Collections.addAll(points, t.corners);
        for (Vec3 point : points) {
            float[] p = project(mc, point);
            if (p == null) return;
            minX = Math.min(minX, p[0]);
            maxX = Math.max(maxX, p[0]);
            minY = Math.min(minY, p[1]);
            maxY = Math.max(maxY, p[1]);
        }
        int screenW = mc.getMainRenderTarget().width, screenH = mc.getMainRenderTarget().height;
        float gui = (float) mc.getWindow().getGuiScale();
        if (maxX < 0 || maxY < 0 || minX > screenW || minY > screenH) return;

        double w = (maxX - minX) * Config.BOX_W.get(), h = (maxY - minY) * Config.BOX_H.get();
        double cx = (minX + maxX) / 2 + Config.BOX_X.get() * (maxX - minX);
        double cy = (minY + maxY) / 2 - Config.BOX_Y.get() * (maxY - minY);
        int x0 = (int) (cx - w / 2), x1 = (int) (cx + w / 2), y0 = (int) (cy - h / 2), y1 = (int) (cy + h / 2);

        int rgb = mc.player.isCreative() ? 0x33FF55 : switch (t.kind) {
            case HOSTILE -> 0xFF3333;
            case NEUTRAL, PLAYER -> 0xFFDD33;
            case FRIENDLY -> 0x33FF55;
        };
        int color = ((int) (Config.OPACITY.get() * 255) << 24) | rgb;
        int th = (int) Math.round(Config.THICKNESS.get() * gui);
        g.fill(x0, y0, x1, y0 + th, color);
        g.fill(x0, y1 - th, x1, y1, color);
        g.fill(x0, y0 + th, x0 + th, y1 - th, color);
        g.fill(x1 - th, y0 + th, x1, y1 - th, color);

        if (!Config.NAMES.get()) return;
        String name = t.entity.getDisplayName().getString();
        int textW = mc.font.width(name);
        if (textW == 0) return;
        // Длинное имя сжимается до ширины рамки (но не уже 50 единиц, чтобы читалось)
        float scale = (float) Math.min(Config.NAME_SCALE.get() * gui, Math.max(x1 - x0, 50 * gui) / (double) textW);
        g.pose().pushPose();
        g.pose().translate((x0 + x1) / 2f, y0 - 10 * scale, 0);
        g.pose().scale(scale, scale, 1f);
        g.fill(-textW / 2 - 2, -1, textW / 2 + 2, 9, 0x80000000);
        g.drawString(mc.font, name, -textW / 2, 0, color, true);
        g.pose().popPose();
    }
}
