package de.texturemixer.gui;

import de.texturemixer.Whitelist;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Wird statt des Mod-Menüs gezeigt, wenn der Spieler nicht auf der Zugangsliste steht: ein leuchtendes Schloss und der
 * Hinweis, dass kein Zugang besteht. Wird die Liste gerade noch geladen und der Spieler steht darauf, öffnet sich
 * das Menü von selbst.
 */
public class LockedScreen extends Screen {
    private final Screen parent;
    private long opened;

    public LockedScreen(Screen parent) {
        super(Component.literal("Locked"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        if (opened == 0) opened = System.currentTimeMillis();
    }

    private float t() {
        return (System.currentTimeMillis() - opened) / 1000f;
    }

    private static float smooth(float a, float b, float x) {
        float k = Math.max(0f, Math.min(1f, (x - a) / (b - a)));
        return k * k * (3 - 2 * k);
    }

    private static int fade(int rgb, float a) {
        return (Math.max(0, Math.min(255, Math.round(a * 255))) << 24) | (rgb & 0xFFFFFF);
    }

    private int btnW() {
        return this.font.width(MonoFont.text("Close")) + 40;
    }

    private int btnX() {
        return (this.width - btnW()) / 2;
    }

    private int btnY() {
        return this.height / 2 + 74;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT
                && event.x() >= btnX() && event.x() < btnX() + btnW() && event.y() >= btnY() && event.y() < btnY() + 24) {
            onClose();
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public void onClose() {
        this.minecraft.gui.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
    }

    private void centered(GuiGraphicsExtractor ctx, String s, int y, int color) {
        ctx.text(this.font, MonoFont.text(s), (this.width - this.font.width(MonoFont.text(s))) / 2, y, color, false);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor ctx, int mx, int my, float delta) {
        Theme.update();
        Whitelist.State st = Whitelist.state();
        if (st == Whitelist.State.ALLOWED) { // Liste war noch beim Laden und der Spieler steht darauf
            this.minecraft.gui.setScreen(WelcomeScreen.entry(parent));
            return;
        }
        float t = t();
        float in = smooth(0f, 0.6f, t);
        int red = 0xFF4D5E;
        ctx.fillGradient(0, 0, this.width, this.height, fade(0x070A12, 0.94f * in), fade(0x120C16, 0.94f * in));
        float pulse = 0.5f + 0.5f * (float) Math.sin(t * 2.2f);
        int cx = this.width / 2, cy = this.height / 2 - 40;
        Fx.glow(ctx, cx - 60, cy - 50, 120, 110, 50, 0xFF000000 | red, (0.10f + 0.10f * pulse) * in);

        // Schloss: Bügel (Ring aus zwei Rundrechtecken), Körper, Schlüsselloch
        float drop = (1f - smooth(0.2f, 0.9f, t)) * 10f;
        int by = cy + 2 - (int) drop;
        Fx.roundRect(ctx, cx - 12, by - 26, 24, 34, 12, fade(0xE8ECF4, in));
        Fx.roundRect(ctx, cx - 7, by - 21, 14, 30, 7, fade(0x120C16, in));
        Fx.roundRect(ctx, cx - 20, by, 40, 32, 7, fade(red, in));
        Fx.roundRect(ctx, cx - 20, by, 40, 12, 7, fade(0xFFFFFF, 0.14f * in));
        Fx.roundRect(ctx, cx - 3, by + 9, 6, 6, 3, fade(0x120C16, in));
        ctx.fill(cx - 1, by + 13, cx + 2, by + 22, fade(0x120C16, in));

        float ta = smooth(0.5f, 1.1f, t);
        String head, line1, line2;
        switch (st) {
            case CHECKING -> {
                head = "Checking access";
                int dots = (int) (t * 2.5f) % 4;
                line1 = "Please wait a moment" + ".".repeat(dots);
                line2 = "";
            }
            case OFFLINE -> {
                head = "Could not check access";
                line1 = "No connection to the access list.";
                line2 = "Connect to the internet and try again.";
            }
            default -> {
                head = "No access";
                line1 = "You don't have access to this mod.";
                line2 = "Ask the owner to add your name to the list.";
            }
        }
        int ty = cy + 52;
        ctx.pose().pushMatrix();
        float sc = 1.6f;
        String hs = head;
        ctx.pose().translate((this.width - this.font.width(MonoFont.text(hs)) * sc) / 2f, ty);
        ctx.pose().scale(sc, sc);
        ctx.text(this.font, MonoFont.text(hs), 0, 0, fade(0xFFFFFF, ta), false);
        ctx.pose().popMatrix();
        centered(ctx, line1, ty + 22, fade(0xFFFFFF, 0.8f * ta));
        if (!line2.isEmpty()) centered(ctx, line2, ty + 35, fade(0xFFFFFF, 0.6f * ta));
        String who = "Player: " + Whitelist.playerName();
        centered(ctx, who, ty + 52, fade(red, 0.9f * ta));

        float ba = smooth(1.0f, 1.5f, t);
        if (ba > 0f) {
            int x = btnX(), y = btnY(), w = btnW();
            boolean hov = mx >= x && mx < x + w && my >= y && my < y + 24;
            Fx.panel(ctx, x, y, w, 24, fade(hov ? 0x3A2A33 : 0x241A22, ba), fade(0xFFFFFF, 0.25f * ba), 12);
            ctx.text(this.font, MonoFont.text("Close"), x + (w - this.font.width(MonoFont.text("Close"))) / 2, y + 8, fade(0xFFFFFF, ba), false);
        }
    }
}
