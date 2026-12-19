package de.texturemixer.gui;

import de.texturemixer.gui.PanelScreen.Row;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Smooth HUD: Die Hotbar sieht aus wie in Minecraft (Bilder aus dem aktiven Texturepack), aber der Auswahlrahmen springt
 * nicht mehr von Slot zu Slot, sondern gleitet weich dorthin, auch beim Durchscrollen. Alles andere (Herzen, Rüstung,
 * Hunger) bleibt unverändert. Mit "Off" zeichnet wieder die normale Hotbar.
 */
public final class SmoothHud {
    private SmoothHud() {}

    public static boolean enabled = true;
    public static float hotbarSpeed = 14f;
    public static int hotbarCurve = 0; // 0 weich, 1 federnd

    public static final String[] CURVES = {"Smooth", "Springy"};

    private static final Path CONFIG = FabricLoader.getInstance().getConfigDir().resolve("pikachu_smoothhud.txt");

    private static final Identifier BG = sprite("hotbar");
    private static final Identifier SEL = sprite("hotbar_selection");
    private static final Identifier OFF_L = sprite("hotbar_offhand_left");
    private static final Identifier OFF_R = sprite("hotbar_offhand_right");

    private static float selPos = -1f, selVel;
    private static long lastNs;

    private static Identifier sprite(String name) {
        return Identifier.fromNamespaceAndPath("minecraft", "textures/gui/sprites/hud/" + name + ".png");
    }

    public static void register() {
        load();
        HudElementRegistry.replaceElement(VanillaHudElements.HOTBAR, original -> (ctx, delta) -> {
            Player p = Minecraft.getInstance().player;
            if (!enabled || p == null || p.isSpectator() || !de.texturemixer.Whitelist.ok()) {
                original.extractRenderState(ctx, delta);
                return;
            }
            drawHotbar(ctx, p);
        });
    }

    private static void sprite(GuiGraphicsExtractor ctx, Identifier id, int x, int y, int w, int h) {
        ctx.blit(RenderPipelines.GUI_TEXTURED, id, x, y, 0f, 0f, w, h, w, h, w, h);
    }

    private static void drawHotbar(GuiGraphicsExtractor ctx, Player p) {
        Minecraft mc = Minecraft.getInstance();
        Inventory inv = p.getInventory();
        int sel = Math.max(0, Math.min(8, inv.getSelectedSlot()));

        long now = System.nanoTime();
        float dt = lastNs == 0 ? 0.016f : Math.min(0.1f, (now - lastNs) / 1e9f);
        lastNs = now;
        if (selPos < 0f) selPos = sel;
        float spd = Math.max(3f, hotbarSpeed);
        if (hotbarCurve == 1) { // Feder mit leichtem Überschwingen
            float w0 = spd * 0.85f;
            float h = dt / 2f;
            for (int i = 0; i < 2; i++) {
                float acc = w0 * w0 * (sel - selPos) - 2f * 0.62f * w0 * selVel;
                selVel += acc * h;
                selPos += selVel * h;
            }
            selPos = Math.max(-0.3f, Math.min(8.3f, selPos));
        } else {
            selPos += (sel - selPos) * (1f - (float) Math.exp(-dt * spd));
            selVel = 0f;
        }

        int W = ctx.guiWidth(), H = ctx.guiHeight();
        int bx = W / 2 - 91, by = H - 22;

        sprite(ctx, BG, bx, by, 182, 22);

        // Zweithand wie in Minecraft: links, wenn die Haupthand rechts ist
        ItemStack off = p.getOffhandItem();
        if (!off.isEmpty()) {
            boolean left = p.getMainArm() != net.minecraft.world.entity.HumanoidArm.LEFT;
            if (left) {
                sprite(ctx, OFF_L, bx - 29, by - 1, 29, 24);
                item(ctx, mc, off, bx - 26, by + 3);
            } else {
                sprite(ctx, OFF_R, bx + 182, by - 1, 29, 24);
                item(ctx, mc, off, bx + 182 + 10, by + 3);
            }
        }

        // Auswahlrahmen: gleitet an die Stelle des gewählten Slots
        sprite(ctx, SEL, bx - 1 + Math.round(selPos * 20f), by - 1, 24, 23);

        for (int i = 0; i < 9; i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty()) item(ctx, mc, s, bx + 3 + i * 20, by + 3);
        }
    }

    /** Gegenstand mit Stapelzahl und Haltbarkeitsbalken wie in Minecraft. */
    private static void item(GuiGraphicsExtractor ctx, Minecraft mc, ItemStack s, int x, int y) {
        ctx.item(s, x, y);
        if (s.isDamaged() && s.getMaxDamage() > 0) {
            float f = Math.max(0f, Math.min(1f, 1f - (float) s.getDamageValue() / s.getMaxDamage()));
            int bc = Theme.mix(0xFFFF4D4D, 0xFF4DFF7A, f) & 0xFFFFFF;
            ctx.fill(x + 2, y + 13, x + 15, y + 15, 0xFF000000);
            ctx.fill(x + 2, y + 13, x + 2 + Math.max(1, Math.round(13 * f)), y + 14, 0xFF000000 | bc);
        }
        if (s.getCount() > 1) {
            String str = Integer.toString(s.getCount());
            ctx.text(mc.font, net.minecraft.network.chat.Component.literal(str),
                    x + 17 - mc.font.width(str), y + 9, 0xFFFFFFFF, true);
        }
    }

    // ---------- Einstellungen ----------

    public static Screen panel(Screen parent) {
        PanelScreen p = new PanelScreen(parent, "Smooth HUD").onSave(SmoothHud::save);
        p.add(Row.toggle("Smooth hotbar selection", () -> enabled, v -> enabled = v));
        p.add(Row.cycle("Motion", CURVES, () -> hotbarCurve, v -> hotbarCurve = v));
        p.add(Row.slider("Speed", 3, 30, 0, "", () -> hotbarSpeed, v -> hotbarSpeed = (float) v));
        return p;
    }

    public static void save() {
        try {
            Files.writeString(CONFIG, "enabled=" + enabled + "\nhotbarSpeed=" + hotbarSpeed
                    + "\nhotbarCurve=" + hotbarCurve + "\n");
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private static void load() {
        try {
            if (!Files.exists(CONFIG)) return;
            for (String line : Files.readString(CONFIG).split("\\R")) {
                int i = line.indexOf('=');
                if (i < 0) continue;
                String k = line.substring(0, i).trim(), v = line.substring(i + 1).trim();
                try {
                    switch (k) {
                        case "enabled" -> enabled = Boolean.parseBoolean(v);
                        case "hotbarSpeed" -> hotbarSpeed = Float.parseFloat(v);
                        case "hotbarCurve" -> hotbarCurve = Math.max(0, Math.min(1, Integer.parseInt(v)));
                        default -> { }
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}
