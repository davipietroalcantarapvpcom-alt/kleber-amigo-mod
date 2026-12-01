package com.kleber.mod.client;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

/** Jumpscare desenhado só com retângulos (sem textura): rosto pálido, olhos vazios, boca com dentes. */
public class JumpscareScreen extends Screen {
    private final int life;
    private int ticks;

    public JumpscareScreen(int life) { super(Text.empty()); this.life = life; }

    @Override public void tick() { if (++ticks >= life) close(); }
    @Override public boolean shouldCloseOnEsc() { return false; }
    @Override public boolean shouldPause() { return false; }

    @Override
    public void render(DrawContext c, int mx, int my, float delta) {
        boolean flash = (ticks / 2) % 2 == 0;
        c.fill(0, 0, width, height, flash ? 0xFF000000 : 0xFF3A0000);
        int s = Math.min(width, height) / 7;
        int grow = Math.min(ticks * 2, s / 2);
        int cx = width / 2 + (int) (Math.sin(ticks * 5.0) * s / 12.0);
        int cy = height / 2 + (int) (Math.cos(ticks * 7.0) * s / 12.0);
        int u = s + grow / 2;
        // cabeça
        c.fill(cx - 3 * u / 2 * 2 / 2 - u, cy - 2 * u, cx + 3 * u / 2 * 2 / 2 + u, cy + 2 * u, 0xFFB9B9BE);
        // olhos vazios + pupilas vermelhas
        c.fill(cx - u - u / 2, cy - u, cx - u / 3, cy, 0xFF000000);
        c.fill(cx + u / 3, cy - u, cx + u + u / 2, cy, 0xFF000000);
        c.fill(cx - u, cy - u / 2 - 2, cx - u + 6, cy - u / 2 + 4, 0xFFFF0000);
        c.fill(cx + u - 6, cy - u / 2 - 2, cx + u, cy - u / 2 + 4, 0xFFFF0000);
        // boca
        int mt = cy + u / 2, mb = cy + 3 * u / 2;
        c.fill(cx - u - u / 2, mt, cx + u + u / 2, mb, 0xFF000000);
        int tw = (3 * u) / 7;
        for (int i = 0; i < 7; i++) {
            int x = cx - u - u / 2 + i * tw;
            c.fill(x + 2, mt, x + tw - 2, mt + u / 3 + (i % 2) * (u / 4), 0xFFFFFFFF);
            c.fill(x + 2, mb - u / 3 - ((i + 1) % 2) * (u / 4), x + tw - 2, mb, 0xFFFFFFFF);
        }
    }
}
