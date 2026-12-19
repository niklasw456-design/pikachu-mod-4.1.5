package de.texturemixer.gui;

import de.texturemixer.MixerConfig;
import de.texturemixer.cosmetic.PikachuCosmetic;
import de.texturemixer.cosmetic.WingsCosmetic;
import de.texturemixer.gui.PanelScreen.Row;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Reiter "Cosmetics": untereinander Rechtecke, jedes Rechteck ist ein Cosmetic (das erste ist Pikachu).
 * Ein Klick öffnet das Fenster mit den Einstellungen des Cosmetics.
 */
public class CosmeticsHubScreen extends Screen {
    private record Field(String name, String desc, BooleanSupplier on, Supplier<Screen> open) {}

    private final Screen parent;
    private int pxL, pxR, pyT, pyB, rx, rw;
    private boolean wasLeft, mouseInit;
    private int scroll;
    private static final int FIELD_H = 40;

    public CosmeticsHubScreen(Screen parent) {
        super(Component.literal("Cosmetics"));
        this.parent = parent;
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
        boolean r = super.mouseClicked(event, doubleClick);
        ClickState.set(event.button(), true);
        return r;
    }

    @Override
    public boolean mouseReleased(net.minecraft.client.input.MouseButtonEvent event) {
        ClickState.set(event.button(), false);
        return super.mouseReleased(event);
    }

    @Override
    protected void init() {
        ClickState.reset();
        int w = Math.min(this.width - 16, 380);
        int h = Math.min(this.height - 16, 400);
        pxL = (this.width - w) / 2;
        pxR = pxL + w;
        pyT = (this.height - h) / 2;
        pyB = pyT + h;
        rx = pxL + 14;
        rw = w - 28;
    }

    private List<Field> fields() {
        return List.of(
                new Field("Pikachu", "A little Pikachu on your shoulder or head", () -> PikachuCosmetic.cfg().enabled,
                        () -> new CosmeticsScreen(this)),
                new Field("Angel Wings", "Small angel wings with golden veins and gems", () -> WingsCosmetic.cfg().enabled,
                        () -> wings()));
    }

    // ---------- Fenster der Flügel ----------

    private Screen wings() {
        WingsCosmetic.Settings s = WingsCosmetic.cfg();
        PanelScreen p = new PanelScreen(this, "Angel Wings").onSave(() -> MixerConfig.get().save());
        // Flügel sieht man nur von außen: der Test schaltet auf die Außenansicht und blendet das Fenster kurz aus
        p.test(() -> net.minecraft.client.Minecraft.getInstance().options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK), 8f);
        p.add(Row.toggle("Enabled", () -> s.enabled, v -> s.enabled = v));
        p.add(Row.header("Colors"));
        p.add(Row.color("Feathers", () -> s.color, v -> s.color = v));
        p.add(Row.toggle("Golden veins", () -> s.veins, v -> s.veins = v));
        p.add(Row.color("Vein color", () -> s.veinColor, v -> s.veinColor = v));
        p.add(Row.toggle("Gems", () -> s.gems, v -> s.gems = v));
        p.add(Row.color("Gem color", () -> s.gemColor, v -> s.gemColor = v));
        p.add(Row.header("Shape"));
        p.add(Row.slider("Size", 0.5, 2.5, 2, "x", () -> s.size, v -> s.size = v));
        p.add(Row.slider("Spread", 0, 80, 0, " deg", () -> s.spread, v -> s.spread = v));
        p.add(Row.cycle("Pixel size", WingsCosmetic.PIXEL_NAMES, () -> s.pixels, v -> s.pixels = v));
        p.add(Row.header("Flutter"));
        p.add(Row.slider("Speed", 0.2, 3, 1, "x", () -> s.speed, v -> s.speed = v));
        p.add(Row.slider("Amount", 0, 2, 1, "x", () -> s.flap, v -> s.flap = v));
        p.add(Row.header("Other"));
        p.add(Row.toggle("Hide with elytra", () -> s.hideWithElytra, v -> s.hideWithElytra = v));
        p.add(Row.action("Reset wings", s::reset));
        return p;
    }

    // ---------- Maus und Zeichnen ----------

    private int fieldY(int i) {
        return pyT + 36 + i * (FIELD_H + 8) - scroll;
    }

    private int areaT() {
        return pyT + 32;
    }

    private int areaB() {
        return pyB - 36;
    }

    private int maxScroll() {
        int n = fields().size();
        return Math.max(0, 4 + n * (FIELD_H + 8) - (areaB() - areaT()));
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        scroll = Math.max(0, Math.min(maxScroll(), scroll - (int) (verticalAmount * 24)));
        return true;
    }

    private int tw(String s) {
        return this.font.width(MonoFont.text(s));
    }

    private void txt(GuiGraphicsExtractor ctx, String s, int x, int y, int color) {
        ctx.text(this.font, MonoFont.text(s), x, y, color, false);
    }

    private static boolean in(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private void click(int mx, int my) {
        List<Field> fs = fields();
        for (int i = 0; i < fs.size(); i++) {
            if (my >= areaT() && my < areaB() && in(mx, my, rx, fieldY(i), rw, FIELD_H)) {
                this.minecraft.gui.setScreen(fs.get(i).open().get());
                return;
            }
        }
        if (in(mx, my, rx, pyB - 30, rw, 22)) onClose();
    }

    private void handleMouse(int mx, int my) {
        if (this.minecraft == null) return;
        boolean left = ClickState.left(this.minecraft);
        if (!mouseInit) {
            mouseInit = true;
            wasLeft = left;
            return;
        }
        boolean press = left && !wasLeft;
        wasLeft = left;
        if (press) click(mx, my);
    }

    @Override
    public void onClose() {
        MixerConfig.get().save();
        this.minecraft.gui.setScreen(parent);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor ctx, int mouseX, int mouseY, float delta) {
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor ctx, int mx, int my, float delta) {
        handleMouse(mx, my);
        if (this.minecraft == null || this.minecraft.gui.screen() != this) return;
        Theme.update();
        ctx.fill(0, 0, this.width, this.height, Theme.scrim());
        Fx.window(ctx, pxL, pyT, pxR - pxL, pyB - pyT, 10, 1f);
        Fx.roundRect(ctx, pxL + 1, pyT + 1, pxR - pxL - 2, 27, 9, Theme.header(), true, false);
        Fx.rectF(ctx, pxL + 8, pyT + 28f, pxR - pxL - 16, 0.6f, Theme.border());
        Fx.rectF(ctx, pxL + 8, pyT + 27.7f, 60, 1f, Theme.accent());
        txt(ctx, "COSMETICS", pxL + 14, pyT + 10, Theme.text());


        scroll = Math.max(0, Math.min(maxScroll(), scroll));
        ctx.enableScissor(pxL + 2, areaT(), pxR - 2, areaB());
        List<Field> fs = fields();
        for (int i = 0; i < fs.size(); i++) {
            Field f = fs.get(i);
            int y = fieldY(i);
            boolean hov = my >= areaT() && my < areaB() && in(mx, my, rx, y, rw, FIELD_H);
            Fx.panel(ctx, rx, y, rw, FIELD_H, hov ? Theme.cardHover() : Theme.card(), hov ? Theme.hoverBorder() : Theme.border(), 7);
            txt(ctx, f.name(), rx + 12, y + 9, Theme.text());
            txt(ctx, f.desc(), rx + 12, y + 23, Theme.muted());
            boolean on = f.on().getAsBoolean();
            String chip = on ? "ON" : "OFF";
            int cw = tw(chip) + 12;
            Fx.panel(ctx, rx + rw - cw - 28, y + 11, cw, 18, on ? Theme.accentFill() : Theme.button(), on ? Theme.accent() : Theme.border(), 9);
            txt(ctx, chip, rx + rw - cw - 22, y + 16, on ? Theme.accentText() : Theme.muted());
            txt(ctx, ">", rx + rw - 16, y + 16, hov ? Theme.accent() : Theme.muted());
        }
        ctx.disableScissor();
        if (maxScroll() > 0) { // schmale Leiste rechts zeigt die Scroll-Position
            int th = areaB() - areaT() - 8;
            int bh = Math.max(16, th * th / (th + maxScroll()));
            int by = areaT() + 4 + (th - bh) * scroll / maxScroll();
            Fx.roundRect(ctx, pxR - 8, by, 3, bh, 1, Theme.accent());
        }

        boolean hb = in(mx, my, rx, pyB - 30, rw, 22);
        Fx.panel(ctx, rx, pyB - 30, rw, 22, hb ? Theme.field() : Theme.button(), hb ? Theme.hoverBorder() : Theme.border(), 5);
        txt(ctx, "Back", rx + (rw - tw("Back")) / 2, pyB - 23, Theme.text());
    }
}
