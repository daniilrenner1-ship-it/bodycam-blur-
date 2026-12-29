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

    /** Найденный куб головы вместе с его положением. */
    private static final class Found {
        float score = Float.MAX_VALUE;
        Matrix4f pose;
        Matrix3f normal;
        ModelPart.Cube cube;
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
        pose.pushPose();
        if (babyHumanoid) {
            // то же, что делает ванильная модель для головы ребёнка
            pose.scale(0.75f, 0.75f, 0.75f);
            pose.translate(0f, 1f, 0f);
        }
        if (root != null) root.translateAndRotate(pose);
        Found found = new Found();
        head.visit(pose, (part, path, index, cube) -> {
            if (path.contains("hat")) return; // у разбойников шляпа выше головы и сдвигала бы полосу
            float score = (float) (Math.abs(cube.maxX - cube.minX - dims[0])
                    + Math.abs(cube.maxY - cube.minY - dims[1]) + Math.abs(cube.maxZ - cube.minZ - dims[2]));
            if (score >= found.score) return;
            found.score = score;
            found.cube = cube;
            found.pose = new Matrix4f(part.pose());
            found.normal = new Matrix3f(part.normal());
        });
        pose.popPose();
        ModelPart.Cube cube = found.cube;
        if (cube == null) return;

        Vector3f[] corners = new Vector3f[8];
        for (int i = 0; i < 8; i++) {
            corners[i] = found.pose.transformPosition(new Vector3f(
                    ((i & 1) == 0 ? cube.minX : cube.maxX) / 16f,
                    ((i & 2) == 0 ? cube.minY : cube.maxY) / 16f,
                    ((i & 4) == 0 ? cube.minZ : cube.maxZ) / 16f));
        }
        HEADS.put(entity, corners);

        Bars.Mob bar = Bars.of(entity.getType());
        if (bar == null || !Config.EYES.get() || !bar.on.get()) return;
        float pixel = (cube.maxY - cube.minY) / (float) dims[1];
        float middle = (cube.minX + cube.maxX) / 2;
        float half = (cube.maxX - cube.minX) / 2 * bar.width.get().floatValue();
        float y = cube.maxY - bar.eye.get().floatValue() * pixel;
        float halfHeight = bar.height.get().floatValue() * pixel / 2;
        float z = cube.minZ - 0.6f; // чуть впереди лица и второго слоя скина
        VertexConsumer out = buffers.getBuffer(RenderType.entityCutoutNoCull(BLACK));
        vertex(out, found, middle - half, y - halfHeight, z, light);
        vertex(out, found, middle - half, y + halfHeight, z, light);
        vertex(out, found, middle + half, y + halfHeight, z, light);
        vertex(out, found, middle + half, y - halfHeight, z, light);
    }

    private static void vertex(VertexConsumer out, Found f, float x, float y, float z, int light) {
        out.vertex(f.pose, x / 16f, y / 16f, z / 16f).color(255, 255, 255, 255).uv(0.5f, 0.5f)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(f.normal, 0f, 0f, -1f).endVertex();
    }
}
