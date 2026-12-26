package dev.bodycamfx;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

/** Размытие и пикселизация только копированием кадровых буферов, без шейдеров. */
final class Blur {
    private static RenderTarget a, b;

    /** Координаты в пикселях экрана, начало сверху слева. */
    static void apply(int x0, int y0, int x1, int y1) {
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        int left = Math.max(0, x0), right = Math.min(main.width, x1);
        int bottom = Math.max(0, main.height - y1), top = Math.min(main.height, main.height - y0);
        int w = right - left, h = top - bottom;
        if (w < 2 || h < 2) return;
        ensure(main.width, main.height);
        RenderSystem.disableScissor();

        // Сила зависит от размера лица, чтобы вблизи и вдали оно было скрыто одинаково.
        double strength = Config.BLUR_STRENGTH.get();
        int cells = Math.max(2, (int) Math.round(64 / strength));
        int sw = Math.max(2, Math.min(w, cells));
        int sh = Math.max(2, Math.min(h, Math.round((float) cells * h / w)));
        boolean smooth = Config.BLUR_STYLE.get() == Config.BlurStyle.SMOOTH;
        Config.Quality q = Config.QUALITY.get();

        // Уменьшение
        RenderTarget src = main, dst = a;
        int sx = left, sy = bottom, cw = w, ch = h;
        do {
            boolean stepwise = smooth && q != Config.Quality.LOW;
            int nw = stepwise ? Math.max(sw, cw / 2) : sw;
            int nh = stepwise ? Math.max(sh, ch / 2) : sh;
            blit(src, sx, sy, cw, ch, dst, 0, 0, nw, nh, true);
            src = dst;
            dst = src == a ? b : a;
            sx = 0;
            sy = 0;
            cw = nw;
            ch = nh;
        } while (cw > sw || ch > sh);

        // Увеличение обратно
        while (smooth && q == Config.Quality.HIGH && (cw * 2 < w || ch * 2 < h)) {
            int nw = Math.min(w, cw * 2), nh = Math.min(h, ch * 2);
            blit(src, 0, 0, cw, ch, dst, 0, 0, nw, nh, true);
            src = dst;
            dst = src == a ? b : a;
            cw = nw;
            ch = nh;
        }
        blit(src, 0, 0, cw, ch, dst, 0, 0, w, h, smooth);

        // Перенос на экран: целиком или горизонтальными полосами в форме овала
        if (Config.BLUR_SHAPE.get() == Config.BlurShape.RECT) {
            blit(dst, 0, 0, w, h, main, left, bottom, w, h, false);
        } else {
            double cx = (x0 + x1) / 2.0, cy = main.height - (y0 + y1) / 2.0;
            double rx = (x1 - x0) / 2.0, ry = (y1 - y0) / 2.0;
            int strips = Math.min(q.ovalStrips, h);
            for (int i = 0; i < strips; i++) {
                int from = i * h / strips, to = (i + 1) * h / strips;
                double dy = (bottom + (from + to) / 2.0 - cy) / ry;
                double half = rx * Math.sqrt(Math.max(0, 1 - dy * dy));
                int l = (int) Math.max(left, cx - half), r = (int) Math.min(right, cx + half);
                if (r > l) blit(dst, l - left, from, r - l, to - from, main, l, bottom + from, r - l, to - from, false);
            }
        }
        main.bindWrite(true);
    }

    private static void ensure(int w, int h) {
        if (a != null && a.width == w && a.height == h) return;
        if (a == null) {
            a = new TextureTarget(w, h, false, Minecraft.ON_OSX);
            b = new TextureTarget(w, h, false, Minecraft.ON_OSX);
        } else {
            a.resize(w, h, Minecraft.ON_OSX);
            b.resize(w, h, Minecraft.ON_OSX);
        }
    }

    private static void blit(RenderTarget src, int sx, int sy, int sw, int sh,
                             RenderTarget dst, int dx, int dy, int dw, int dh, boolean linear) {
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, src.frameBufferId);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, dst.frameBufferId);
        GL30.glBlitFramebuffer(sx, sy, sx + sw, sy + sh, dx, dy, dx + dw, dy + dh,
                GL11.GL_COLOR_BUFFER_BIT, linear ? GL11.GL_LINEAR : GL11.GL_NEAREST);
    }
}
