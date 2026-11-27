package pl.dripeuszek.farm;

import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/**
 * Rysuje w świecie obrysy zaznaczonych stref (delikatne kolory).
 * Gdyby ten plik robił problemy przy buildzie: usuń go oraz linijkę ZoneRenderer.register() w FarmMod.java.
 */
public class ZoneRenderer {

    public static void register() {
        WorldRenderEvents.AFTER_TRANSLUCENT.register(ctx -> {
            if (!FarmConfig.showZones || ctx.consumers() == null || ctx.matrixStack() == null) return;
            MatrixStack ms = ctx.matrixStack();
            Vec3d cam = ctx.camera().getPos();
            VertexConsumer vc = ctx.consumers().getBuffer(RenderLayer.getLines());

            ms.push();
            ms.translate(-cam.x, -cam.y, -cam.z);
            MatrixStack.Entry e = ms.peek();

            zone(e, vc, FarmConfig.harvest, 0.45f, 0.85f, 0.50f); // zbieranie – miętowa zieleń
            zone(e, vc, FarmConfig.plant, 0.45f, 0.70f, 0.95f);   // sadzenie – jasny niebieski
            zone(e, vc, FarmConfig.till, 0.90f, 0.70f, 0.45f);    // kopanie – piaskowy
            BlockPos c = FarmConfig.chest;
            if (c != null) {
                box(e, vc, c.getX(), c.getY(), c.getZ(), c.getX() + 1, c.getY() + 1, c.getZ() + 1, 0.95f, 0.85f, 0.45f, 0.8f);
            }
            ms.pop();
        });
    }

    private static void zone(MatrixStack.Entry e, VertexConsumer vc, Zone z, float r, float g, float b) {
        if (z.a == null) return;
        if (!z.isSet()) { // tylko punkt A
            BlockPos a = z.a;
            box(e, vc, a.getX(), a.getY(), a.getZ(), a.getX() + 1, a.getY() + 1, a.getZ() + 1, r, g, b, 0.8f);
            return;
        }
        int x1 = Math.min(z.a.getX(), z.b.getX()), x2 = Math.max(z.a.getX(), z.b.getX()) + 1;
        int y1 = Math.min(z.a.getY(), z.b.getY()), y2 = Math.max(z.a.getY(), z.b.getY()) + 2;
        int z1 = Math.min(z.a.getZ(), z.b.getZ()), z2 = Math.max(z.a.getZ(), z.b.getZ()) + 1;
        box(e, vc, x1, y1, z1, x2, y2, z2, r, g, b, 0.55f);
        if (x2 - x1 <= 30 && z2 - z1 <= 30) { // delikatna siatka na powierzchni
            for (int x = x1 + 1; x < x2; x++) line(e, vc, x, y1 + 1, z1, x, y1 + 1, z2, r, g, b, 0.18f);
            for (int zz = z1 + 1; zz < z2; zz++) line(e, vc, x1, y1 + 1, zz, x2, y1 + 1, zz, r, g, b, 0.18f);
        }
    }

    private static void box(MatrixStack.Entry e, VertexConsumer vc, double x1, double y1, double z1,
                            double x2, double y2, double z2, float r, float g, float b, float a) {
        line(e, vc, x1, y1, z1, x2, y1, z1, r, g, b, a);
        line(e, vc, x1, y1, z2, x2, y1, z2, r, g, b, a);
        line(e, vc, x1, y2, z1, x2, y2, z1, r, g, b, a);
        line(e, vc, x1, y2, z2, x2, y2, z2, r, g, b, a);
        line(e, vc, x1, y1, z1, x1, y1, z2, r, g, b, a);
        line(e, vc, x2, y1, z1, x2, y1, z2, r, g, b, a);
        line(e, vc, x1, y2, z1, x1, y2, z2, r, g, b, a);
        line(e, vc, x2, y2, z1, x2, y2, z2, r, g, b, a);
        line(e, vc, x1, y1, z1, x1, y2, z1, r, g, b, a);
        line(e, vc, x2, y1, z1, x2, y2, z1, r, g, b, a);
        line(e, vc, x1, y1, z2, x1, y2, z2, r, g, b, a);
        line(e, vc, x2, y1, z2, x2, y2, z2, r, g, b, a);
    }

    private static void line(MatrixStack.Entry e, VertexConsumer vc, double x1, double y1, double z1,
                             double x2, double y2, double z2, float r, float g, float b, float a) {
        float nx = (float) (x2 - x1), ny = (float) (y2 - y1), nz = (float) (z2 - z1);
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len > 0) { nx /= len; ny /= len; nz /= len; }
        vc.vertex(e, (float) x1, (float) y1, (float) z1).color(r, g, b, a).normal(e, nx, ny, nz);
        vc.vertex(e, (float) x2, (float) y2, (float) z2).color(r, g, b, a).normal(e, nx, ny, nz);
    }
}
