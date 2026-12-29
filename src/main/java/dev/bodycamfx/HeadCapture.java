package dev.bodycamfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.AgeableListModel;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HeadedModel;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.client.event.RenderLivingEvent;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Слой модели: запоминает, где нарисована голова, и рисует полосу прямо на передней грани головы,
 * поэтому она ведёт себя как часть текстуры (повороты, анимации ресурспаков, дети).
 */
final class HeadCapture<T extends LivingEntity, M extends EntityModel<T>> extends RenderLayer<T, M> {
    /** 8 углов головы в координатах камеры. Бит 0: x, бит 1: y (1 = низ), бит 2: z (0 = лицо). */
    static final Map<LivingEntity, Vector3f[]> HEADS = new HashMap<>();
    private static final Set<Object> ATTACHED = Collections.newSetFromMap(new WeakHashMap<>());
    private static final ResourceLocation BLACK = new ResourceLocation(BodycamFx.ID, "textures/black.png");

    private HeadCapture(RenderLayerParent<T, M> parent) {
        super(parent);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static void attach(RenderLivingEvent.Pre<?, ?> event) {
        LivingEntityRenderer renderer = event.getRenderer();
        if (ATTACHED.add(renderer)) renderer.addLayer(new HeadCapture(renderer));
    }

    /** Куб головы в пикселях модели и его положение. */
    private static final class Found {
        float score = 1.5f; // хуже этого совпадения по размеру головой не считаем
        Matrix4f pose;
        Matrix3f normal;
        float minX, minY, minZ, maxX, maxY, maxZ;
    }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffers, int light, T entity, float limbSwing,
                       float limbSwingAmount, float partialTick, float age, float headYaw, float headPitch) {
        if (entity.isInvisible()) return;
        M model = getParentModel();
        boolean babyHumanoid = model.young && model instanceof HumanoidModel<?>;
        if (model.young && model instanceof AgeableListModel<?> && !babyHumanoid) return;

        ModelPart root = model instanceof HierarchicalModel<?> h ? h.root() : null;
        ModelPart head = null;
        if (model instanceof HeadedModel headed) {
            head = headed.getHead();
        } else if (root != null) {
            try {
                head = root.getChild("head");
            } catch (NoSuchElementException ignored) {
                return;
            }
        }
        if (head == null) return;

        double[] dims = Faces.dims(entity.getType()); // ширина, высота, глубина в пикселях
        Bars.Mob bar = Bars.of(entity.getType());
        boolean drawBar = bar != null && Config.EYES.get() && bar.on.get();
        boolean search = Config.FA_BLUR.get() || Config.FA_BOX.get() || (drawBar && Config.FA_BARS.get());

        pose.pushPose();
        if (babyHumanoid) {
            // то же, что делает ванильная модель для головы ребёнка
            pose.scale(0.75f, 0.75f, 0.75f);
            pose.translate(0f, 1f, 0f);
        }

        // Обычная голова: ванильные размеры на ванильной части модели
        Found vanilla = new Found();
        pose.pushPose();
        if (root != null) root.translateAndRotate(pose);
        head.translateAndRotate(pose);
        vanilla.pose = new Matrix4f(pose.last().pose());
        vanilla.normal = new Matrix3f(pose.last().normal());
        vanilla.minX = (float) -dims[0] / 2;
        vanilla.maxX = (float) dims[0] / 2;
        vanilla.minY = (float) -dims[1];
        vanilla.maxY = 0;
        vanilla.minZ = (float) -dims[2] / 2;
        vanilla.maxZ = (float) dims[2] / 2;
        pose.popPose();

        // Ресурспаки (Fresh Animations) прячут обычную голову и рисуют лицо в других частях модели
        Found drawn = new Found();
        if (search) {
            if (root != null) {
                search(pose, root, dims, drawn);
            } else if (model instanceof HumanoidModel<?> humanoid) {
                search(pose, humanoid.head, dims, drawn);
                search(pose, humanoid.hat, dims, drawn);
                if (!babyHumanoid) search(pose, humanoid.body, dims, drawn);
            } else {
                search(pose, head, dims, drawn);
            }
        }
        pose.popPose();

        Found shown = drawn.pose != null ? drawn : vanilla;
        Vector3f[] corners = new Vector3f[8];
        for (int i = 0; i < 8; i++) {
            corners[i] = shown.pose.transformPosition(new Vector3f(
                    ((i & 1) == 0 ? shown.minX : shown.maxX) / 16f,
                    ((i & 2) == 0 ? shown.minY : shown.maxY) / 16f,
                    ((i & 4) == 0 ? shown.minZ : shown.maxZ) / 16f));
        }
        HEADS.put(entity, corners);

        if (drawBar) drawBar(buffers, light, bar, Config.FA_BARS.get() ? shown : vanilla, (float) dims[1]);
    }

    private static void search(PoseStack pose, ModelPart from, double[] dims, Found found) {
        from.visit(pose, (part, path, index, cube) -> {
            float score = (float) (Math.abs(cube.maxX - cube.minX - dims[0])
                    + Math.abs(cube.maxY - cube.minY - dims[1]) + Math.abs(cube.maxZ - cube.minZ - dims[2]));
            if (score >= found.score) return;
            found.score = score;
            found.pose = new Matrix4f(part.pose());
            found.normal = new Matrix3f(part.normal());
            found.minX = cube.minX;
            found.minY = cube.minY;
            found.minZ = cube.minZ;
            found.maxX = cube.maxX;
            found.maxY = cube.maxY;
            found.maxZ = cube.maxZ;
        });
    }

    /** Лицевая грань плюс заход на бока: полоса облегает голову, как часть текстуры. */
    private static void drawBar(MultiBufferSource buffers, int light, Bars.Mob bar, Found f, float headHeight) {
        float pixel = (f.maxY - f.minY) / headHeight;
        float middle = (f.minX + f.maxX) / 2;
        float width = f.maxX - f.minX;
        float half = width / 2 * bar.width.get().floatValue();
        float y = f.maxY - bar.eye.get().floatValue() * pixel;
        float halfHeight = bar.height.get().floatValue() * pixel / 2;
        float top = y - halfHeight, bottom = y + halfHeight;
        float gap = bar.offset.get().floatValue();
        float z = f.minZ - gap;
        boolean wrap = bar.wrap.get() && half > width / 2;
        float left = wrap ? f.minX - gap : middle - half;
        float right = wrap ? f.maxX + gap : middle + half;

        VertexConsumer out = buffers.getBuffer(RenderType.entityCutoutNoCull(BLACK));
        quad(out, f, light, left, z, right, z, top, bottom, 0, -1);
        if (wrap) {
            float back = Math.min(f.minZ + half - width / 2, f.maxZ + gap);
            quad(out, f, light, left, z, left, back, top, bottom, -1, 0);
            quad(out, f, light, right, z, right, back, top, bottom, 1, 0);
        }
    }

    private static void quad(VertexConsumer out, Found f, int light, float x1, float z1, float x2, float z2,
                             float top, float bottom, int nx, int nz) {
        vertex(out, f, x1, top, z1, light, nx, nz);
        vertex(out, f, x1, bottom, z1, light, nx, nz);
        vertex(out, f, x2, bottom, z2, light, nx, nz);
        vertex(out, f, x2, top, z2, light, nx, nz);
    }

    private static void vertex(VertexConsumer out, Found f, float x, float y, float z, int light, int nx, int nz) {
        out.vertex(f.pose, x / 16f, y / 16f, z / 16f).color(255, 255, 255, 255).uv(0.5f, 0.5f)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(f.normal, nx, 0f, nz).endVertex();
    }
}
