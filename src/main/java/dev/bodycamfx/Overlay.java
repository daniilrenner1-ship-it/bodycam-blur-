package dev.bodycamfx;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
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
            Vec3[] corners;
            Vector3f[] drawn = HeadCapture.HEADS.get(living);
            Vec3[] model = drawn == null ? null : toWorld(cam, drawn);
            if (model != null && Config.FA_BOX.get()) {
                for (Vec3 p : model) box = box.minmax(new AABB(p, p));
            }
            if (model != null && Config.FA_BLUR.get()) {
                corners = model;
                center = average(corners, 0, 0);
            } else {
                Faces.Face f = Faces.onHitbox(living, partial, living.getBoundingBox().move(pos.subtract(living.position())));
                center = f.center();
                corners = corners(center, f.right().scale(f.w() / 2), f.up().scale(f.h() / 2),
                        f.forward().scale(f.d() / 2));
            }
            out.add(new Target(living, kind(living), living.isDeadOrDying(), box, false, center, corners, null,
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
                            rotate(q, local[2].x, local[2].y, local[2].z), living, head);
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

    /** Четыре угла полосы на лице трупа; null, если полосы нет или лицо отвёрнуто. */
    private static Vec3[] eyeLine(Vec3 center, Vec3 r, Vec3 u, Vec3 f, LivingEntity e,
                                  VisceralCompat.Head head) {
        Bars.Mob bar = Bars.of(e.getType());
        if (bar == null || !bar.on.get()) return null;
        double[] dims = Faces.dims(e.getType());
        double pixel = 2 * Math.max(head.half().x, Math.max(head.half().y, head.half().z)) / Math.max(dims[0], dims[1]);
        Vec3 mid = center.add(f.scale((dims[2] / 2 + bar.offset.get()) * pixel))
                .add(u.scale((bar.eye.get() - dims[1] / 2) * pixel));
        Vec3 cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        if (cam.subtract(mid).normalize().dot(f) < 0.15) return null;
        Vec3 side = r.scale(dims[0] / 2 * pixel * bar.width.get());
        Vec3 up = u.scale(bar.height.get() * pixel / 2);
        return new Vec3[]{mid.subtract(side).add(up), mid.subtract(side).subtract(up),
                mid.add(side).subtract(up), mid.add(side).add(up)};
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

    /** Кого в этом тике уже проверили и не увидели: чтобы не пускать сотню лучей каждый кадр. */
    private static final Map<LivingEntity, Long> HIDDEN = new WeakHashMap<>();

    private static boolean anyPartVisible(Minecraft mc, Target t) {
        long now = mc.level.getGameTime();
        if (Long.valueOf(now).equals(HIDDEN.get(t.entity))) return false;
        AABB b = t.box;
        if (visible(mc, b.getCenter())) return true;
        if (t.corners != null) {
            for (Vec3 corner : t.corners) {
                if (visible(mc, corner)) return true;
            }
        }
        // сетка 4 x 7 x 4 по хитбоксу, чуть внутрь от краёв
        for (int x = 0; x < 4; x++) {
            for (int y = 0; y < 7; y++) {
                for (int z = 0; z < 4; z++) {
                    Vec3 point = new Vec3(b.minX + b.getXsize() * (0.02 + 0.32 * x),
                            b.minY + b.getYsize() * (0.02 + 0.16 * y),
                            b.minZ + b.getZsize() * (0.02 + 0.32 * z));
                    if (visible(mc, point)) return true;
                }
            }
        }
        HIDDEN.put(t.entity, now);
        return false;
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
        return allowed && mode;
    }

    private static void blur(Minecraft mc, GuiGraphics g, Target t) {
        if (!faceAllowed(mc, t)) return;
        Bars.Mob bar = Bars.of(t.entity.getType());
        if (!Config.BLUR_WITH_BAR.get() && Config.EYES.get() && bar != null && bar.on.get()) return;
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

        // Выглядывает из-за стены: лучи по 27 точкам головы, закрываем ту часть, что видна
        float visMinX = Float.MAX_VALUE, visMinY = Float.MAX_VALUE, visMaxX = -Float.MAX_VALUE, visMaxY = -Float.MAX_VALUE;
        int seen = 0;
        Vec3 o = t.corners[0];
        Vec3 ax = t.corners[1].subtract(o), ay = t.corners[2].subtract(o), az = t.corners[4].subtract(o);
        for (int i = 0; i < 27; i++) {
            Vec3 point = o.add(ax.scale(i % 3 / 2.0)).add(ay.scale(i / 3 % 3 / 2.0)).add(az.scale(i / 9 / 2.0));
            if (!visible(mc, point)) continue;
            float[] p = project(mc, point);
            if (p == null) continue;
            seen++;
            visMinX = Math.min(visMinX, p[0]);
            visMaxX = Math.max(visMaxX, p[0]);
            visMinY = Math.min(visMinY, p[1]);
            visMaxY = Math.max(visMaxY, p[1]);
        }
        if (seen == 0) return;
        int fullWidth = x1 - x0;
        if (seen < 27) {
            int padX = (x1 - x0) / 4, padY = (y1 - y0) / 4;
            x0 = Math.max(x0, (int) visMinX - padX);
            x1 = Math.min(x1, (int) visMaxX + padX);
            y0 = Math.max(y0, (int) visMinY - padY);
            y1 = Math.min(y1, (int) visMaxY + padY);
            if (x1 <= x0 || y1 <= y0) return;
        }

        if (Config.BLUR_STYLE.get() != Config.BlurStyle.BLACK) {
            g.flush();
            Blur.apply(x0, y0, x1, y1, fullWidth);
        } else if (Config.BLUR_SHAPE.get() == Config.BlurShape.RECT) {
            g.fill(x0, y0, x1, y1, 0xFF000000);
        } else {
            int strips = Config.QUALITY.get().ovalStrips;
            for (int i = 0; i < strips; i++) {
                double dy = (i + 0.5) / strips * 2 - 1;
                double half = (x1 - x0) / 2.0 * Math.sqrt(1 - dy * dy);
                double mx = (x0 + x1) / 2.0;
                g.fill((int) (mx - half), y0 + i * (y1 - y0) / strips,
                        (int) (mx + half), y0 + (i + 1) * (y1 - y0) / strips, 0xFF000000);
            }
        }
    }

    /** Только трупы: у живых полоса нарисована на самой модели. */
    private static void eyes(Minecraft mc, GuiGraphics g, Target t) {
        if (t.eyes == null || t.dist > Config.BLUR_DIST.get() || !visible(mc, t.head.add(0, 0.25, 0))) return;
        float[][] p = new float[4][];
        for (int i = 0; i < 4; i++) {
            p[i] = project(mc, t.eyes[i]);
            if (p[i] == null) return;
        }
        VertexConsumer out = g.bufferSource().getBuffer(RenderType.gui());
        Matrix4f m = g.pose().last().pose();
        // в обе стороны: неизвестно, как лежит голова
        for (int i = 0; i < 4; i++) out.vertex(m, p[i][0], p[i][1], 0).color(0, 0, 0, 255).endVertex();
        for (int i = 3; i >= 0; i--) out.vertex(m, p[i][0], p[i][1], 0).color(0, 0, 0, 255).endVertex();
        g.flush();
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
        if (!Config.THROUGH_WALLS.get() && !anyPartVisible(mc, t)) return;

        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        List<Vec3> points = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            points.add(new Vec3((i & 1) == 0 ? b.minX : b.maxX,
                    (i & 2) == 0 ? b.minY : b.maxY, (i & 4) == 0 ? b.minZ : b.maxZ));
        }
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
