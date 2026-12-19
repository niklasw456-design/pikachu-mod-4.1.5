package de.texturemixer.killfx;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * Treffer-Effekt: bei jedem Treffer sprühen leuchtende Funken (als weiche Lichtstriche mit Schweif) aus der Trefferstelle,
 * dazu ein Energiering, der zur Kamera zeigt, und ein kurzes Aufblitzen. Alles additiv, ohne sichtbare Pixel.
 */
public final class HitFx {
    private HitFx() {}

    private static final List<Burst> LIST = new ArrayList<>();

    private static final class Burst {
        final Vec3 pos;
        final long start, seed;
        final boolean crit;

        Burst(Vec3 pos, boolean crit) {
            this.pos = pos;
            this.crit = crit;
            this.start = System.currentTimeMillis();
            this.seed = System.nanoTime();
        }
    }

    /** Wird vom Netzwerk-Hook gerufen, wenn ein Lebewesen den Treffer-Event bekommt (Event 2). */
    public static void hit(LivingEntity e) {
        if (KillFx.hitCritOnly) return; // nur bei kritischen Treffern
        hit(e, false);
    }

    /** Kritischer Treffer (Animations-Paket 4 oder 5): zusätzlicher, stärkerer Funkenausbruch. */
    public static void crit(LivingEntity e) {
        if (KillFx.hitCrit || KillFx.hitCritOnly) hit(e, true);
    }

    private static void hit(LivingEntity e, boolean crit) {
        if (!KillFx.hitEnabled || !de.texturemixer.Whitelist.ok()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || e == mc.player) return;
        if (KillFx.hitOwnOnly) {
            boolean mine = mc.hitResult instanceof EntityHitResult r && r.getEntity() == e;
            if (!mine || mc.player.distanceTo(e) > 7f) return;
        } else if (mc.player.distanceTo(e) > 48f) {
            return;
        }
        Vec3 p = e.position().add(0, e.getBbHeight() * 0.62, 0);
        Vec3 toMe = mc.player.getEyePosition().subtract(p);
        if (toMe.lengthSqr() > 1e-4) p = p.add(toMe.normalize().scale(e.getBbWidth() * 0.45));
        add(p, crit);
    }

    public static void add(Vec3 pos) {
        add(pos, false);
    }

    public static void add(Vec3 pos, boolean crit) {
        LIST.add(new Burst(pos, crit));
        while (LIST.size() > 28) LIST.remove(0);
    }

    public static void clear() {
        LIST.clear();
    }

    public static void render(LevelRenderContext ctx) {
        if (LIST.isEmpty()) return;
        long now = System.currentTimeMillis();
        long life = (long) (Math.max(0.2f, KillFx.hitSeconds) * 1000);
        LIST.removeIf(b -> now - b.start >= life);
        if (LIST.isEmpty()) return;
        Vec3 cam = ctx.levelState().cameraRenderState.pos;
        for (Burst b : LIST) {
            final Vec3 base = b.pos.subtract(cam);
            ctx.submitNodeCollector().submitCustomGeometry(ctx.poseStack(), RenderTypes.lightning(),
                    (pose, buf) -> draw(buf, pose.pose(), b, base, now));
        }
    }

    private static int hue(float h) {
        h = h - (float) Math.floor(h);
        float r = Math.max(0f, Math.min(1f, Math.abs(h * 6f - 3f) - 1f));
        float g = Math.max(0f, Math.min(1f, 2f - Math.abs(h * 6f - 2f)));
        float b = Math.max(0f, Math.min(1f, 2f - Math.abs(h * 6f - 4f)));
        return ((int) (r * 255) << 16) | ((int) (g * 255) << 8) | (int) (b * 255);
    }

    /**
     * Weiches Band zwischen zwei Punkten, immer zur Kamera gedreht (die Kamera liegt im Ursprung).
     * Mitte hell und deckend, Ränder durchsichtig: so entsteht ein glatter Strahl ohne harte Kanten.
     */
    private static void ribbon(VertexConsumer buf, Matrix4f m, double ax, double ay, double az, double bx, double by, double bz,
                               float w0, float w1, int edge0, int edge1, int core0, int core1, float a0, float a1) {
        double dx = bx - ax, dy = by - ay, dz = bz - az;
        // Breitenrichtung = Linie x Blickrichtung (zeigt die Fläche zur Kamera)
        double mx = (ax + bx) * 0.5, my = (ay + by) * 0.5, mz = (az + bz) * 0.5;
        double sx = dy * mz - dz * my, sy = dz * mx - dx * mz, sz = dx * my - dy * mx;
        double sl = Math.sqrt(sx * sx + sy * sy + sz * sz);
        if (sl < 1e-9) return;
        sx /= sl; sy /= sl; sz /= sl;
        double[] aL = {ax + sx * w0, ay + sy * w0, az + sz * w0}, aM = {ax, ay, az}, aR = {ax - sx * w0, ay - sy * w0, az - sz * w0};
        double[] bL = {bx + sx * w1, by + sy * w1, bz + sz * w1}, bM = {bx, by, bz}, bR = {bx - sx * w1, by - sy * w1, bz - sz * w1};
        // zwei Hälften; jede Fläche von beiden Seiten
        for (int pass = 0; pass < 2; pass++) {
            for (int side = 0; side < 2; side++) {
                double[] e0 = side == 0 ? aL : aR, e1 = side == 0 ? bL : bR;
                double[][] pts = {aM, bM, e1, e0};
                int[] cols = {core0, core1, edge1, edge0};
                float[] al = {a0, a1, 0f, 0f};
                if (pass == 0) {
                    for (int k = 0; k < 4; k++) FxGeom.v(buf, m, pts[k][0], pts[k][1], pts[k][2], cols[k], al[k]);
                } else {
                    for (int k = 3; k >= 0; k--) FxGeom.v(buf, m, pts[k][0], pts[k][1], pts[k][2], cols[k], al[k]);
                }
            }
        }
    }

    private static void draw(VertexConsumer buf, Matrix4f m, Burst b, Vec3 base, long now) {
        float life = Math.max(0.2f, KillFx.hitSeconds);
        float t = (now - b.start) / 1000f;
        float u = t / life;
        float size = Math.max(0.2f, KillFx.hitSize) * (b.crit ? 1.35f : 1f);
        float bright = Math.max(0.2f, KillFx.hitBright);
        int n = Math.max(4, Math.min(64, KillFx.hitAmount));
        if (b.crit) n = Math.min(100, n * 2);
        final int baseCol = b.crit ? KillFx.hitCritColor : KillFx.hitColor;

        // Blickrichtung zur Trefferstelle (die Kamera liegt im Ursprung): Basis für kamerazugewandte Leuchtflecken
        double dl0 = base.length();
        double[] vn = dl0 > 1e-3 ? new double[] {-base.x / dl0, -base.y / dl0, -base.z / dl0} : new double[] {0, 0, 1};
        double[] vu = Math.abs(vn[1]) > 0.95 ? new double[] {1, 0, 0} : new double[] {0, 1, 0};
        double[] g1v = {vn[1] * vu[2] - vn[2] * vu[1], vn[2] * vu[0] - vn[0] * vu[2], vn[0] * vu[1] - vn[1] * vu[0]};
        double gl = Math.sqrt(g1v[0] * g1v[0] + g1v[1] * g1v[1] + g1v[2] * g1v[2]);
        g1v[0] /= gl; g1v[1] /= gl; g1v[2] /= gl;
        double[] g2v = {vn[1] * g1v[2] - vn[2] * g1v[1], vn[2] * g1v[0] - vn[0] * g1v[2], vn[0] * g1v[1] - vn[1] * g1v[0]};

        // Funken: Bahnkurven mit Luftwiderstand und Schwerkraft, als weich auslaufende Bänder mit heißem Kopf
        final float G = 4.2f;
        final int K = 8; // Stücke je Schweif
        for (int i = 0; i < n; i++) {
            boolean ember = (i % 4) == 3; // jeder vierte ist eine langsame Glut statt eines schnellen Funkens
            float x = FxGeom.hash(b.seed, i * 7), y = FxGeom.hash(b.seed, i * 7 + 1), z = FxGeom.hash(b.seed, i * 7 + 2);
            // Funken bevorzugt zur Kamera hin und nach oben: wirkt wie ein Aufprall an der Oberfläche
            x += (float) vn[0] * 0.55f; y += (float) vn[1] * 0.55f + 0.18f; z += (float) vn[2] * 0.55f;
            double len = Math.sqrt(x * x + y * y + z * z);
            if (len < 0.05) continue;
            x /= len; y /= len; z /= len;
            float r1 = FxGeom.hash01(b.seed, i * 7 + 3);
            float speed = (ember ? 0.9f + 1.2f * r1 : 3.0f + 5.2f * r1 * r1) * KillFx.hitSpeed * size * (b.crit ? 1.25f : 1f);
            float drag = ember ? life * 0.55f : life * 0.30f; // Zeitkonstante des Abbremsens
            float delay = 0.035f * FxGeom.hash01(b.seed, i * 7 + 4);
            float tt = t - delay;
            if (tt <= 0f) continue;
            float lifeI = life * (ember ? 1.0f : 0.55f + 0.45f * FxGeom.hash01(b.seed, i * 7 + 5));
            float ui = tt / lifeI;
            if (ui >= 1f) continue;
            float fade = 1f - FxGeom.smooth(0.45f, 1f, ui);
            float flick = 0.82f + 0.18f * (float) Math.sin(tt * 60f + i * 3.1f);
            float heat = 1f - FxGeom.smooth(0.05f, 0.95f, ui); // 1 = weißglühend, 0 = dunkelrot
            int col = KillFx.hitRainbow ? hue(FxGeom.hash01(b.seed, i * 7 + 6) + t * 0.6f) : baseCol;
            int hot = FxGeom.mix(col, 0xFFFFFF, 0.35f + 0.55f * heat);
            int cool = FxGeom.mix(col, 0xFF2200, 0.65f);
            float w = (ember ? 0.010f : 0.014f) * size * (0.7f + 0.6f * r1) * (b.crit ? 1.2f : 1f);
            float trailT = ember ? 0.05f : (0.06f + 0.07f * r1);

            double[] px = new double[K + 1], py = new double[K + 1], pz = new double[K + 1];
            for (int j = 0; j <= K; j++) {
                float tau = Math.max(0f, tt - trailT * (1f - j / (float) K));
                double dist = speed * drag * (1.0 - Math.exp(-tau / drag));
                double fall = 0.5 * G * tau * tau * (ember ? 0.55 : 1.0);
                px[j] = base.x + x * dist;
                py[j] = base.y + y * dist - fall;
                pz[j] = base.z + z * dist;
            }
            for (int j = 0; j < K; j++) {
                float f0 = j / (float) K, f1 = (j + 1) / (float) K;
                float a0 = (float) Math.pow(f0, 1.7) * fade * flick * bright, a1 = (float) Math.pow(f1, 1.7) * fade * flick * bright;
                float w0 = w * (0.10f + 0.90f * (float) Math.pow(f0, 0.8)), w1 = w * (0.10f + 0.90f * (float) Math.pow(f1, 0.8));
                int c0 = FxGeom.mix(cool, hot, f0), c1 = FxGeom.mix(cool, hot, f1);
                int core0 = FxGeom.mix(c0, 0xFFFFFF, 0.55f * f0), core1 = FxGeom.mix(c1, 0xFFFFFF, 0.55f * f1);
                ribbon(buf, m, px[j], py[j], pz[j], px[j + 1], py[j + 1], pz[j + 1], w0, w1, c0, c1, core0, core1,
                        Math.min(1f, a0), Math.min(1f, a1));
            }
            // heller Kopf: weicher Leuchtfleck zur Kamera, dahinter ein größerer Schein
            float ha = Math.min(1f, fade * flick * bright);
            double hr = w * (ember ? 3.2 : 2.6);
            FxGeom.ring(buf, m, px[K], py[K], pz[K], g1v, g2v, 0, hr, ha, 0f, FxGeom.mix(hot, 0xFFFFFF, 0.6f), 10);
            FxGeom.ring(buf, m, px[K], py[K], pz[K], g1v, g2v, 0, hr * 3.4, ha * 0.28f, 0f, col, 10);
        }

        // Energiering, zur Kamera gedreht, plus Aufblitzen
        if (KillFx.hitRing) {
            double dl = base.length();
            if (dl > 1e-3) {
                double[] nrm = {-base.x / dl, -base.y / dl, -base.z / dl};
                double[] up = Math.abs(nrm[1]) > 0.95 ? new double[] {1, 0, 0} : new double[] {0, 1, 0};
                double[] e1 = {nrm[1] * up[2] - nrm[2] * up[1], nrm[2] * up[0] - nrm[0] * up[2], nrm[0] * up[1] - nrm[1] * up[0]};
                double l1 = Math.sqrt(e1[0] * e1[0] + e1[1] * e1[1] + e1[2] * e1[2]);
                e1[0] /= l1; e1[1] /= l1; e1[2] /= l1;
                double[] e2 = {nrm[1] * e1[2] - nrm[2] * e1[1], nrm[2] * e1[0] - nrm[0] * e1[2], nrm[0] * e1[1] - nrm[1] * e1[0]};
                float ru = Math.min(1f, t / (life * 0.55f));
                float ease = 1f - (1f - ru) * (1f - ru) * (1f - ru);
                double r = 0.15 * size + 0.75 * size * ease;
                float a = (1f - ru) * 0.9f * bright;
                int rc = KillFx.hitRainbow ? hue(t * 0.8f) : baseCol;
                if (a > 0.01f) {
                    FxGeom.ring(buf, m, base.x, base.y, base.z, e1, e2, r - 0.09 * size, r, 0f, a, rc, 72);
                    FxGeom.ring(buf, m, base.x, base.y, base.z, e1, e2, r, r + 0.025 * size, a, 0f, FxGeom.mix(rc, 0xFFFFFF, 0.5f), 72);
                }
                float fu = Math.min(1f, t / (life * 0.25f));
                if (fu < 1f) {
                    float fa = (1f - fu) * 0.8f * bright;
                    FxGeom.ring(buf, m, base.x, base.y, base.z, e1, e2, 0, 0.3 * size * (0.4 + fu), fa, 0f, 0xFFFFFF, 40);
                }
            }
        }
    }
}
