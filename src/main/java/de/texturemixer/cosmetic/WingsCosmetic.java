package de.texturemixer.cosmetic;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import de.texturemixer.MixerConfig;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityRenderLayerRegistrationCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Kosmetik: kleine Engelsflügel im Pixel-Stil (weiße Federn mit blaugrauem Schatten, goldene Adern, leuchtende Edelsteine).
 * Die Flügel bestehen aus vielen kleinen Farbpixeln mit etwas Relief (drei Federreihen liegen gestaffelt übereinander),
 * bewegen sich langsam (Flattern) und sind nur für dich in der Außenansicht sichtbar.
 */
public final class WingsCosmetic {
    private WingsCosmetic() {
    }

    static final Identifier WHITE = Identifier.fromNamespaceAndPath("texturemixer", "wings_white");
    private static boolean textureReady;
    private static final WingsModel MODEL = new WingsModel();

    /** Einstellungen (liegen in der Mod-Config). */
    public static final class Settings {
        public boolean enabled = false;
        /** Farbe der Federn (RGB). */
        public int color = 0xFFFFFF;
        public boolean veins = true;
        /** Farbe der Adern (RGB). */
        public int veinColor = 0xE9B98A;
        public boolean gems = true;
        /** Farbe der Edelsteine (RGB). */
        public int gemColor = 0x3FE6D6;
        public double size = 1.0;
        /** Wie weit die Flügel nach hinten aufgespannt sind, in Grad. */
        public double spread = 40;
        public double speed = 1.0;
        public double flap = 1.0;
        /** 0 = fein, 1 = mittel, 2 = grob. */
        public int pixels = 0;
        public boolean hideWithElytra = true;

        public void reset() {
            enabled = false;
            color = 0xFFFFFF;
            veins = true;
            veinColor = 0xE9B98A;
            gems = true;
            gemColor = 0x3FE6D6;
            size = 1.0;
            spread = 40;
            speed = 1.0;
            flap = 1.0;
            pixels = 0;
            hideWithElytra = true;
        }
    }

    public static final String[] PIXEL_NAMES = {"Fine", "Medium", "Coarse"};
    private static final float[] PIXEL_SIZE = {0.4f, 0.55f, 0.8f};

    public static Settings cfg() {
        MixerConfig c = MixerConfig.get();
        if (c.wings == null) c.wings = new Settings();
        return c.wings;
    }

    public static void register() {
        LivingEntityRenderLayerRegistrationCallback.EVENT.register((type, renderer, helper, context) -> {
            if (renderer instanceof AvatarRenderer<?> playerRenderer) helper.register(new Layer(playerRenderer));
        });
    }

    /** Leeres Modell, dient nur dazu, den passenden RenderType für unsere eigene Geometrie zu bekommen. */
    private static final class WingsModel extends EntityModel<EntityRenderState> {
        WingsModel() {
            super(new ModelPart(List.of(), Map.of()));
        }
    }

    private static void ensureTexture(Minecraft client) {
        if (textureReady) return;
        NativeImage img = new NativeImage(4, 4, false);
        for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) img.setPixel(x, y, 0xFFFFFFFF);
        client.getTextureManager().register(WHITE, new DynamicTexture(() -> "Wings", img));
        textureReady = true;
    }

    // ---------- Flügelform ----------

    private static final int FEATHER = 0, VEIN = 1, GEM = 2;
    private static final float[] LAYER_DEPTH = {0f, 0.5f, 1.0f};

    /** Ein Pixel des Flügels: Mitte (u nach außen, v nach oben, in Minecraft-Pixeln), Art, Helligkeit und Höhe. */
    private static final class Shape {
        float[] u, v, shade, depth;
        byte[] type;
        int count;
        float pixel, maxU;
    }

    private static Shape shape;
    private static int shapePixels = -1;

    private static float hash(int x, int y) {
        int h = x * 374761393 + y * 668265263;
        h = (h ^ (h >>> 13)) * 1274126177;
        h ^= h >>> 16;
        return ((h & 0xFFFF) / 65535f) * 2f - 1f;
    }

    /** Federlänge der Hauptreihe je nach Winkel (Grad): die längsten zeigen schräg nach außen unten. */
    private static float mainLength(float deg) {
        float d = (deg + 30f) / 50f;
        return 6f + 9f * (float) Math.exp(-d * d);
    }

    /** Edelsteine (u, v) und Adernlinien (Punktfolge) in Minecraft-Pixeln. */
    private static final float[][] GEMS = {{2.4f, 3.8f}, {6.4f, 1.0f}, {3.8f, -1.8f}};
    private static final float[][] VEIN_LINES = {{0f, 0f, 1.3f, 3.0f}, {1.3f, 3.0f, 2.4f, 3.8f}, {2.4f, 3.8f, 4.4f, 3.4f},
            {4.4f, 3.4f, 6.4f, 1.0f}, {6.4f, 1.0f, 3.8f, -1.8f}, {3.8f, -1.8f, 0f, 0f}};

    private static float segDist(float px, float py, float ax, float ay, float bx, float by) {
        float dx = bx - ax, dy = by - ay;
        float l2 = dx * dx + dy * dy;
        float t = l2 < 1e-6f ? 0f : Math.max(0f, Math.min(1f, ((px - ax) * dx + (py - ay) * dy) / l2));
        float cx = ax + dx * t - px, cy = ay + dy * t - py;
        return (float) Math.sqrt(cx * cx + cy * cy);
    }

    private static Shape buildShape(float pixel) {
        // Drei Reihen von Federn, die von der Flügelwurzel (0,0) fächerförmig nach außen zeigen.
        int[] counts = {9, 8, 7};
        float[] startDeg = {100f, 92f, 84f};
        float stepDeg = 17f;
        float[] lenFactor = {1f, 0.68f, 0.44f};
        List<float[]> feathers = new ArrayList<>(); // layer, dirU, dirV, length
        for (int layer = 0; layer < 3; layer++) {
            for (int i = 0; i < counts[layer]; i++) {
                float deg = startDeg[layer] - i * stepDeg;
                float rad = (float) Math.toRadians(deg);
                float len = mainLength(deg) * lenFactor[layer];
                if (layer == 2) len = Math.max(len, 3.5f);
                feathers.add(new float[] {layer, (float) Math.cos(rad), (float) Math.sin(rad), len});
            }
        }
        float maxR = 16f;
        int n = (int) Math.ceil(maxR / pixel);
        int rows = n * 2;
        int[] layerG = new int[n * rows];
        float[] qG = new float[n * rows], tG = new float[n * rows];
        Arrays.fill(layerG, -1);
        for (int iu = 0; iu < n; iu++) {
            for (int iv = 0; iv < rows; iv++) {
                float u = (iu + 0.5f) * pixel, v = (iv - n + 0.5f) * pixel;
                int bestLayer = -1;
                float bestQ = 9f, bestT = 0;
                for (float[] f : feathers) {
                    int layer = (int) f[0];
                    if (bestLayer > layer) continue; // eine vordere Reihe schlägt jede hintere
                    float s = u * f[1] + v * f[2];
                    float perp = Math.abs(-u * f[2] + v * f[1]);
                    float len = f[3];
                    if (s < 0 || s > len) continue;
                    float t = s / len;
                    // spitz zulaufende Feder: ab der Mitte verjüngt sie sich zur Spitze
                    float tip = t < 0.62f ? 1f : Math.max(0f, 1f - (float) Math.pow((t - 0.62f) / 0.38f, 1.8));
                    float half = Math.max(0.5f, 0.155f * s) * tip;
                    if (half <= 0.05f) continue;
                    float q = perp / half;
                    if (q > 1f) continue;
                    if (layer > bestLayer || q < bestQ) {
                        bestLayer = layer;
                        bestQ = q;
                        bestT = t;
                    }
                }
                // Schulterkappe: kleiner runder Fleck an der Wurzel
                if (bestLayer < 2) {
                    float r = (float) Math.sqrt(u * u + v * v);
                    if (r < 2.4f) {
                        bestLayer = 2;
                        bestQ = r / 2.4f;
                        bestT = 0.2f;
                    }
                }
                layerG[iu * rows + iv] = bestLayer;
                qG[iu * rows + iv] = bestQ;
                tG[iu * rows + iv] = bestT;
            }
        }
        float[] us = new float[n * rows], vs = new float[n * rows], sh = new float[n * rows], dp = new float[n * rows];
        byte[] ty = new byte[n * rows];
        int count = 0;
        float maxU = 0;
        for (int iu = 0; iu < n; iu++) {
            for (int iv = 0; iv < rows; iv++) {
                int idx = iu * rows + iv;
                float u = (iu + 0.5f) * pixel, v = (iv - n + 0.5f) * pixel;
                int layer = layerG[idx];
                // Edelsteine: kleine runde Fläche, leicht erhaben
                int gem = -1;
                float gemD = 0;
                for (int g = 0; g < GEMS.length; g++) {
                    float dx = u - GEMS[g][0], dy = v - GEMS[g][1];
                    float d = (float) Math.sqrt(dx * dx + dy * dy);
                    if (d <= 0.78f) {
                        gem = g;
                        gemD = d;
                        break;
                    }
                }
                byte type = FEATHER;
                float shade, depth;
                if (gem >= 0) {
                    type = GEM;
                    float dx = u - GEMS[gem][0], dy = v - GEMS[gem][1];
                    shade = gemD < 0.28f ? 1.18f : 0.78f + 0.20f * (1f - gemD / 0.78f) + 0.10f * (-dx + dy);
                    depth = (layer >= 0 ? LAYER_DEPTH[layer] : 0.5f) + 0.9f;
                } else if (layer < 0) {
                    continue;
                } else {
                    // Adern: Linien zwischen den Edelsteinen und die Kante jeder darüberliegenden Federreihe
                    boolean vein = false;
                    for (float[] l : VEIN_LINES) {
                        if (segDist(u, v, l[0], l[1], l[2], l[3]) < pixel * 0.62f) {
                            vein = true;
                            break;
                        }
                    }
                    if (!vein && layer == 1) {
                        int[] nb = {idx - rows, idx + rows, idx - 1, idx + 1};
                        for (int k = 0; k < 4; k++) {
                            int ni = nb[k];
                            if (ni < 0 || ni >= layerG.length) continue;
                            if (k >= 2 && ni / rows != iu) continue;
                            if (layerG[ni] > layer) {
                                vein = true;
                                break;
                            }
                        }
                    }
                    if (vein) {
                        type = VEIN;
                        shade = 0.95f + hash(iu, iv) * 0.06f;
                        depth = LAYER_DEPTH[layer] + 0.25f;
                    } else {
                        float q = qG[idx], t = tG[idx];
                        float base = layer == 0 ? 0.90f : layer == 1 ? 0.96f : 1.0f;
                        // Wurzel blaugrau, zu den Spitzen hin weiß
                        float f = base * (0.64f + 0.36f * smooth(0.05f, 0.85f, t));
                        f *= 1.0f - 0.10f * q * q;
                        if (q > 0.85f) f *= 0.92f;
                        f += hash(iu, iv) * 0.045f;
                        shade = f;
                        depth = LAYER_DEPTH[layer] + 0.25f * (1f - q * q);
                    }
                }
                us[count] = u;
                vs[count] = v;
                sh[count] = Math.max(0.3f, Math.min(1.25f, shade));
                dp[count] = depth;
                ty[count] = type;
                count++;
                maxU = Math.max(maxU, u);
            }
        }
        Shape s = new Shape();
        s.u = Arrays.copyOf(us, count);
        s.v = Arrays.copyOf(vs, count);
        s.shade = Arrays.copyOf(sh, count);
        s.depth = Arrays.copyOf(dp, count);
        s.type = Arrays.copyOf(ty, count);
        s.count = count;
        s.pixel = pixel;
        s.maxU = Math.max(1f, maxU);
        return s;
    }

    private static float smooth(float a, float b, float x) {
        float t = Math.max(0f, Math.min(1f, (x - a) / (b - a)));
        return t * t * (3 - 2 * t);
    }

    private static Shape shapeFor(int pixels) {
        int p = Math.max(0, Math.min(PIXEL_SIZE.length - 1, pixels));
        if (shape == null || shapePixels != p) {
            shape = buildShape(PIXEL_SIZE[p]);
            shapePixels = p;
        }
        return shape;
    }

    // ---------- Zeichnen ----------

    private static final class Layer extends RenderLayer<AvatarRenderState, PlayerModel> {
        Layer(RenderLayerParent<AvatarRenderState, PlayerModel> parent) {
            super(parent);
        }

        @Override
        public void submit(PoseStack poses, SubmitNodeCollector collector, int light,
                           AvatarRenderState player, float yaw, float pitch) {
            Settings cfg = cfg();
            var client = Minecraft.getInstance();
            if (!cfg.enabled || !de.texturemixer.Whitelist.ok() || client.player == null || player.id != client.player.getId() ||
                    player.isSpectator || client.player.isInvisible() || client.player.isSleeping() ||
                    client.options.getCameraType().isFirstPerson()) return;
            if (cfg.hideWithElytra && client.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) return;
            ensureTexture(client);
            final Shape sp = shapeFor(cfg.pixels);
            final float size = (float) Math.max(0.3, cfg.size);
            final float time = player.ageInTicks * (float) cfg.speed;
            final float open = (float) Math.toRadians(cfg.spread);
            final float flap = (float) cfg.flap;
            final int feather = cfg.color & 0xFFFFFF;
            final int vein = cfg.veins ? cfg.veinColor & 0xFFFFFF : -1;
            final int gem = cfg.gems ? cfg.gemColor & 0xFFFFFF : -1;
            final boolean sneak = client.player.isCrouching();
            final int light0 = light;

            poses.pushPose();
            getParentModel().root().translateAndRotate(poses);
            getParentModel().body.translateAndRotate(poses);
            // Wurzel der Flügel: oberer Rücken (Modellpixel, y zeigt nach unten, z nach hinten)
            poses.translate(0.0, 2.4 / 16.0, 2.4 / 16.0);
            collector.submitCustomGeometry(poses, MODEL.renderType(WHITE), (pose, buf) ->
                    draw(pose.pose(), pose, buf, sp, size, time, open, flap, feather, vein, gem, sneak, light0));
            poses.popPose();
        }
    }

    private static void draw(Matrix4f m, PoseStack.Pose pose, VertexConsumer buf, Shape sp, float size, float time,
                             float spread, float flap, int featherRgb, int veinRgb, int gemRgb, boolean sneak, int light) {
        final float k = size / 16f;                 // Minecraft-Pixel -> Blöcke
        final float h = sp.pixel * 0.5f;
        final float tilt0 = 0.30f + (sneak ? 0.20f : 0f);
        final float breathe = 0.10f * flap * (float) Math.sin(time * 0.07f);
        final float open = spread + (sneak ? -0.15f : 0f);
        final float amp = 0.20f * flap;
        final float omega = 0.115f;
        final int FULL = 0xF000F0;

        // Drehung je Spalte (Spalten liegen auf dem Raster von sp.pixel); die Spitzen schwingen später nach
        int cols = (int) Math.ceil(sp.maxU / sp.pixel) + 3;
        float[] cs = new float[cols + 1], sn = new float[cols + 1];
        for (int c = 0; c <= cols; c++) {
            float u = c * sp.pixel;
            float reach = Math.min(1f, u / 14f);
            float phi = open + breathe + amp * reach * (float) Math.sin(time * omega - u * 0.10f)
                    + 0.04f * flap * reach * (float) Math.sin(time * omega * 2.1f - u * 0.20f + 1.3f);
            cs[c] = (float) Math.cos(phi);
            sn[c] = (float) Math.sin(phi);
        }
        float tau = tilt0 + 0.05f * flap * (float) Math.sin(time * omega + 0.6f);
        float ct = (float) Math.cos(tau), st = (float) Math.sin(tau);

        int fr = (featherRgb >> 16) & 255, fg = (featherRgb >> 8) & 255, fb = featherRgb & 255;
        for (int side = -1; side <= 1; side += 2) {
            for (int i = 0; i < sp.count; i++) {
                byte type = sp.type[i];
                int rgb;
                if (type == VEIN) {
                    if (veinRgb < 0) { rgb = -1; } else { rgb = veinRgb; }
                } else if (type == GEM) {
                    if (gemRgb < 0) { rgb = -1; } else { rgb = gemRgb; }
                } else {
                    rgb = featherRgb;
                }
                float f = sp.shade[i];
                int cr, cg, cb;
                if (type == FEATHER) {
                    cr = Math.min(255, (int) (fr * f));
                    cg = Math.min(255, (int) (fg * f));
                    cb = Math.min(255, (int) (fb * (f + 0.12f * (1f - f)))); // Schatten leicht bläulich
                } else if (rgb < 0) {
                    // ausgeschaltete Adern und Edelsteine: wie eine Feder zeichnen
                    cr = Math.min(255, (int) (fr * 0.9f));
                    cg = Math.min(255, (int) (fg * 0.9f));
                    cb = Math.min(255, (int) (fb * 0.95f));
                } else {
                    cr = Math.min(255, (int) (((rgb >> 16) & 255) * f));
                    cg = Math.min(255, (int) (((rgb >> 8) & 255) * f));
                    cb = Math.min(255, (int) ((rgb & 255) * f));
                }
                int lt = (type == GEM && rgb >= 0) ? FULL : light;
                float u = sp.u[i], v = sp.v[i], d = sp.depth[i];
                for (int q = 0; q < 4; q++) {
                    float uu = u + ((q == 1 || q == 2) ? h : -h);
                    float vv = v + (q >= 2 ? h : -h);
                    int c = Math.max(0, Math.min(cols, Math.round(uu / sp.pixel)));
                    float y1 = -vv * ct + d * st;
                    float z1 = vv * st + d * ct;
                    float x2 = uu * cs[c];
                    float z2 = z1 + uu * sn[c];
                    buf.addVertex(m, side * x2 * k, y1 * k, z2 * k)
                            .setColor(cr, cg, cb, 255)
                            .setUv(0.5f, 0.5f)
                            .setOverlay(OverlayTexture.NO_OVERLAY)
                            .setLight(lt)
                            .setNormal(pose, 0f, -1f, 0f);
                }
            }
        }
    }
}
