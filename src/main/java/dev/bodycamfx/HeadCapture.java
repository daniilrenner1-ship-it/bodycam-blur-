package dev.bodycamfx;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.AgeableListModel;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HeadedModel;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.client.event.RenderLivingEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Запоминает голову ровно там, где она нарисована в этом кадре, со всеми анимациями
 * (в том числе из ресурспаков вроде Fresh Animations). Ничего сам не рисует.
 */
final class HeadCapture<T extends LivingEntity, M extends EntityModel<T>> extends RenderLayer<T, M> {
    /**
     * 8 углов главного куба головы в координатах камеры.
     * Бит 0: x, бит 1: y (1 = низ), бит 2: z (0 = лицо).
     */
    static final Map<LivingEntity, Vector3f[]> HEADS = new HashMap<>();
    private static final Set<Object> ATTACHED = Collections.newSetFromMap(new WeakHashMap<>());

    private HeadCapture(RenderLayerParent<T, M> parent) {
        super(parent);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static void attach(RenderLivingEvent.Pre<?, ?> event) {
        LivingEntityRenderer renderer = event.getRenderer();
        if (ATTACHED.add(renderer)) renderer.addLayer(new HeadCapture(renderer));
    }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffers, int light, T entity, float limbSwing,
                       float limbSwingAmount, float partialTick, float age, float headYaw, float headPitch) {
        M model = getParentModel();
        // у детёнышей такие модели увеличивают голову уже после расчёта частей
        if (entity.isBaby() && model instanceof AgeableListModel<?>) return;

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

        pose.pushPose();
        if (root != null) root.translateAndRotate(pose);
        float[] best = {0};
        Vector3f[] corners = new Vector3f[8];
        head.visit(pose, (part, path, index, cube) -> {
            float volume = (cube.maxX - cube.minX) * (cube.maxY - cube.minY) * (cube.maxZ - cube.minZ);
            if (volume <= best[0]) return; // нос, шляпа и т.п. не в счёт
            best[0] = volume;
            Matrix4f m = part.pose();
            for (int i = 0; i < 8; i++) {
                corners[i] = m.transformPosition(new Vector3f(
                        ((i & 1) == 0 ? cube.minX : cube.maxX) / 16f,
                        ((i & 2) == 0 ? cube.minY : cube.maxY) / 16f,
                        ((i & 4) == 0 ? cube.minZ : cube.maxZ) / 16f));
            }
        });
        pose.popPose();
        if (best[0] > 0) HEADS.put(entity, corners);
    }
}
