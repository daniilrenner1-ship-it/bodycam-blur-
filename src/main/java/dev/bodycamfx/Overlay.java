package dev.bodycamfx;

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
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class Overlay {
    private enum Kind { HOSTILE, NEUTRAL, FRIENDLY, PLAYER }

    private record Target(LivingEntity entity, Kind kind, boolean dead, AABB box, Vec3 head, double headSize, double dist) {}

    private static final Matrix4f MATRIX = new Matrix4f();
    private static float partial;

    static void captureMatrices(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        MATRIX.set(e.getProjectionMatrix()).mul(e.getPoseStack().last().pose());
        partial = e.getPartialTick();
    }

    static void draw(RenderGuiEvent.Pre e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || (!Config.BLUR.get() && !Config.BOX.get())) return;
        GuiGraphics g = e.getGuiGraphics();
        List<Target> targets = collect(mc);
        // дальние первыми
        targets.sort((x, y) -> Double.compare(y.dist, x.dist));

        if (Config.BLUR.get()) {
            g.flush();
            for (Target t : targets) blur(mc, g, t);
        }
        if (Config.BOX.get()) {
            for (Target t : targets) box(mc, g, t);
        }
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
            out.add(new Target(living, kind(living), living.isDeadOrDying(), box,
                    head(living), headSize(living), pos.distanceTo(cam.getPosition())));
        }
        for (VisceralCompat.Body body : ragdolls.values()) {
            LivingEntity living = body.entity();
            if (living == cam.getEntity() && !cam.isDetached()) continue;
            out.add(new Target(living, kind(living), !body.alive(), body.box(), body.head(), body.headSize(),
                    body.box().getCenter().distanceTo(cam.getPosition())));
        }
        return out;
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

    /** Центр лица. У четвероногих и широких мобов голова вынесена вперёд. */
    private static Vec3 head(LivingEntity e) {
        Vec3 eye = e.getEyePosition(partial);
        if (e.getBbHeight() > e.getBbWidth() * 1.8) return eye;
        double yaw = Math.toRadians(e.yBodyRotO + net.minecraft.util.Mth.wrapDegrees(e.yBodyRot - e.yBodyRotO) * partial);
        double forward = e.getBbWidth() * 0.6;
        return eye.add(-Math.sin(yaw) * forward, 0, Math.cos(yaw) * forward);
    }

    private static double headSize(LivingEntity e) {
        return Math.max(0.3, Math.min(2.0, e.getBbWidth() * 0.9));
    }

    private static boolean visible(Minecraft mc, Vec3 point) {
        Vec3 from = mc.gameRenderer.getMainCamera().getPosition();
        return mc.level.clip(new ClipContext(from, point, ClipContext.Block.VISUAL,
                ClipContext.Fluid.NONE, mc.player)).getType() == HitResult.Type.MISS;
    }

    /** Мир -> координаты GUI; null, если точка позади камеры. */
    private static float[] project(Minecraft mc, Vec3 p) {
        Vec3 c = mc.gameRenderer.getMainCamera().getPosition();
        Vector4f v = new Vector4f((float) (p.x - c.x), (float) (p.y - c.y), (float) (p.z - c.z), 1f);
        MATRIX.transform(v);
        if (v.w <= 0.05f) return null;
        return new float[]{(v.x / v.w * 0.5f + 0.5f) * mc.getWindow().getGuiScaledWidth(),
                (0.5f - v.y / v.w * 0.5f) * mc.getWindow().getGuiScaledHeight()};
    }

    private static void blur(Minecraft mc, GuiGraphics g, Target t) {
        if (t.head == null || t.dist > Config.BLUR_DIST.get()) return;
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
        if (!allowed || !mode || !visible(mc, t.head)) return;

        float[] c = project(mc, t.head);
        Vector3f up = mc.gameRenderer.getMainCamera().getUpVector();
        float[] edge = project(mc, t.head.add(new Vec3(up.x(), up.y(), up.z()).scale(t.headSize / 2)));
        if (c == null || edge == null) return;
        double radius = Math.hypot(edge[0] - c[0], edge[1] - c[1]);
        double rx = radius * Config.BLUR_W.get() * 1.15, ry = radius * Config.BLUR_H.get() * 1.15;
        double cx = c[0] + Config.BLUR_X.get() * radius * 2, cy = c[1] - Config.BLUR_Y.get() * radius * 2;

        if (Config.BLUR_STYLE.get() == Config.BlurStyle.BLACK) {
            int rows = Math.max(1, (int) (ry * 2));
            boolean oval = Config.BLUR_SHAPE.get() == Config.BlurShape.OVAL;
            for (int i = 0; i < rows; i++) {
                double dy = (i + 0.5) / rows * 2 - 1;
                double half = oval ? rx * Math.sqrt(1 - dy * dy) : rx;
                int y = (int) Math.round(cy - ry + i);
                g.fill((int) Math.round(cx - half), y, (int) Math.round(cx + half), y + 1, 0xFF000000);
            }
            g.flush();
            return;
        }
        double sx = (double) mc.getMainRenderTarget().width / mc.getWindow().getGuiScaledWidth();
        double sy = (double) mc.getMainRenderTarget().height / mc.getWindow().getGuiScaledHeight();
        Blur.apply((int) ((cx - rx) * sx), (int) ((cy - ry) * sy), (int) ((cx + rx) * sx), (int) ((cy + ry) * sy));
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
        for (int i = 0; i < 8; i++) {
            float[] p = project(mc, new Vec3((i & 1) == 0 ? b.minX : b.maxX,
                    (i & 2) == 0 ? b.minY : b.maxY, (i & 4) == 0 ? b.minZ : b.maxZ));
            if (p == null) return;
            minX = Math.min(minX, p[0]);
            maxX = Math.max(maxX, p[0]);
            minY = Math.min(minY, p[1]);
            maxY = Math.max(maxY, p[1]);
        }
        int screenW = mc.getWindow().getGuiScaledWidth(), screenH = mc.getWindow().getGuiScaledHeight();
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
        int th = (int) Math.round(Config.THICKNESS.get());
        g.fill(x0, y0, x1, y0 + th, color);
        g.fill(x0, y1 - th, x1, y1, color);
        g.fill(x0, y0 + th, x0 + th, y1 - th, color);
        g.fill(x1 - th, y0 + th, x1, y1 - th, color);

        if (!Config.NAMES.get()) return;
        String name = t.entity.getDisplayName().getString();
        int textW = mc.font.width(name);
        if (textW == 0) return;
        // Длинное имя сжимается до ширины рамки (но не уже 50 единиц, чтобы читалось)
        float scale = (float) Math.min(Config.NAME_SCALE.get(), Math.max(x1 - x0, 50) / (double) textW);
        g.pose().pushPose();
        g.pose().translate((x0 + x1) / 2f, y0 - 10 * scale, 0);
        g.pose().scale(scale, scale, 1f);
        g.fill(-textW / 2 - 2, -1, textW / 2 + 2, 9, 0x80000000);
        g.drawString(mc.font, name, -textW / 2, 0, color, true);
        g.pose().popPose();
    }
}
