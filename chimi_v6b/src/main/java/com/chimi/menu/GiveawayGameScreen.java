package com.chimi.menu;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Plays the giveaway game. The winner is drawn first (SecureRandom), then the animation is scripted so that it ends on
 * that winner - every game is a pure function of the elapsed time, so Skip simply jumps to the end.
 */
public class GiveawayGameScreen extends Screen {
    private static final int GOLD = 0xFFFFD24A;
    private static final long INTRO = 3200; // every entrant's face is shown first

    interface Game {
        void init(List<Giveaway.Entrant> p, int win, Random r);
        long duration();
        void draw(Ctx c, long t);
    }

    record Ctx(GuiGraphicsExtractor g, Minecraft mc, int x, int y, int w, int h) {
        void text(String s, int x, int y, int color) { g.text(mc.font, s, x, y, color); }
        int width(String s) { return mc.font.width(s); }

        /** Name centred on cx, cut short to fit maxW. */
        void name(String s, int cx, int y, int maxW, int color) {
            while (s.length() > 2 && width(s) > maxW) s = s.substring(0, s.length() - 1);
            text(s, cx - width(s) / 2, y, color);
        }

        void box(int x1, int y1, int x2, int y2, int color) {
            g.fill(x1, y1, x2, y1 + 1, color);
            g.fill(x1, y2 - 1, x2, y2, color);
            g.fill(x1, y1, x1 + 1, y2, color);
            g.fill(x2 - 1, y1, x2, y2, color);
        }

        void head(Giveaway.Entrant e, int x, int y, int size) { Giveaway.head(g, mc, e, x, y, size); }
    }

    private final List<Giveaway.Entrant> all;
    private List<Giveaway.Entrant> pool;
    private final String gameName;
    private final String prize;
    private final Random rnd = new Random();
    private Game game;
    private Giveaway.Entrant winner;
    private long startMs;
    private boolean skipped, recorded;
    private long skipAt;
    private Button skipBtn, againBtn, nextBtn;

    public GiveawayGameScreen(List<Giveaway.Entrant> players, String gameName, String prize) {
        super(Component.literal("Giveaway"));
        this.all = new ArrayList<>(players);
        this.pool = new ArrayList<>(players);
        this.gameName = gameName;
        this.prize = prize == null ? "" : prize.trim();
        begin();
    }

    private static Game create(String name) {
        return switch (name) {
            case "Free-for-all" -> new Ffa();
            case "Roulette" -> new Roulette();
            case "Hot Potato" -> new Potato();
            case "Bracket" -> new Bracket();
            case "High Roll" -> new HighRoll();
            case "Spotlight" -> new Spotlight();
            case "Sumo" -> new Sumo();
            case "Floor is Lava" -> new Lava();
            case "Boss Fight" -> new Boss();
            case "Lava Climb" -> new Climb();
            case "Balloon Pop" -> new Balloons();
            case "Musical Chairs" -> new Chairs();
            case "Minefield" -> new Mines();
            case "Archery" -> new Archery();
            default -> new Race();
        };
    }

    /** How far to zoom the arena out for a crowd: 1 = normal, 3 = three times as much room with everything a third the size. */
    static float zoom(int players) { return Math.max(1f, Math.min(3f, (float) Math.sqrt(players / 24.0))); }

    /** Draws the winner from everybody still in the pool, then sets the game up to end on them. */
    private void begin() {
        winner = pool.get(Giveaway.pickWinner(pool.size()));
        List<Giveaway.Entrant> p = new ArrayList<>(pool);
        Collections.shuffle(p, rnd);
        p.remove(winner);
        p.add(winner);
        Collections.shuffle(p, rnd);
        game = create(gameName);
        game.init(p, p.indexOf(winner), rnd);
        startMs = System.currentTimeMillis();
        skipped = false;
        recorded = false;
    }

    private long time() {
        long e = System.currentTimeMillis() - startMs - INTRO;
        return skipped ? game.duration() + (System.currentTimeMillis() - skipAt) : e;
    }

    @Override
    protected void init() {
        int by = height - 26, bw = 96, gap = 6, total = bw * 4 + gap * 3, x = (width - total) / 2;
        skipBtn = Button.builder(Component.literal("Skip"), b -> { if (!skipped && time() < game.duration()) { skipped = true; skipAt = System.currentTimeMillis(); } })
                .bounds(x, by, bw, 20).build();
        againBtn = Button.builder(Component.literal("Draw again"), b -> begin()).bounds(x + (bw + gap), by, bw, 20).build();
        nextBtn = Button.builder(Component.literal("Next winner"), b -> { pool.remove(winner); if (!pool.isEmpty()) begin(); })
                .bounds(x + 2 * (bw + gap), by, bw, 20).build();
        Button close = Button.builder(Component.literal("Close"), b -> onClose()).bounds(x + 3 * (bw + gap), by, bw, 20).build();
        addRenderableWidget(skipBtn);
        addRenderableWidget(againBtn);
        addRenderableWidget(nextBtn);
        addRenderableWidget(close);
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        long t = time();
        boolean done = t >= game.duration();
        g.fill(0, 0, width, height, 0xF00C0C16);
        g.text(font, "GIVEAWAY  -  " + gameName, 16, 10, GOLD);
        if (!prize.isEmpty()) {
            String pz = "Prize: " + prize;
            g.text(font, pz, width - 16 - font.width(pz), 10, 0xFFFFFFFF);
        }
        Ctx c = new Ctx(g, Minecraft.getInstance(), 16, 28, width - 32, height - 28 - 34);
        g.fill(c.x(), c.y(), c.x() + c.w(), c.y() + c.h(), 0x40000000);
        if (t < 0) rollCall(c, t + INTRO);
        else {
            float k = zoom(pool.size());
            g.pose().pushMatrix();
            g.pose().scale(1f / k, 1f / k);
            game.draw(new Ctx(g, c.mc(), Math.round(c.x() * k), Math.round(c.y() * k), Math.round(c.w() * k), Math.round(c.h() * k)), t);
            g.pose().popMatrix();
        }

        if (done) {
            if (!recorded) {
                recorded = true;
                Giveaway.HISTORY.add(0, winner.name + (prize.isEmpty() ? "" : "  -  " + prize));
                while (Giveaway.HISTORY.size() > 8) Giveaway.HISTORY.remove(Giveaway.HISTORY.size() - 1);
            }
            confetti(c, t - game.duration());
            winnerPanel(c, Math.min(1f, (t - game.duration()) / 450f));
        }
        skipBtn.active = !done;
        againBtn.active = done;
        nextBtn.active = done && pool.size() > 1;
        super.extractRenderState(g, mx, my, delta);
    }

    /** Everybody who is still in the draw, faces popping in one after another. */
    private void rollCall(Ctx c, long since) {
        Ctx area = new Ctx(c.g(), c.mc(), c.x(), c.y() + 16, c.w(), c.h() - 16);
        Grid gr = new Grid(area, pool.size());
        int hs = Math.max(4, Math.min(40, gr.cs - (gr.cs >= 30 ? 14 : 2)));
        for (int i = 0; i < pool.size(); i++) {
            if (since < i * 1500L / pool.size()) break;
            int x = gr.x(i) + (gr.cs - hs) / 2, y = gr.y(i) + 2;
            c.head(pool.get(i), x, y, hs);
            if (gr.cs >= 30) c.name(pool.get(i).name, gr.x(i) + gr.cs / 2, y + hs + 2, gr.cs - 2, 0xFFC9C6EE);
        }
        c.text("In this draw: " + pool.size(), c.x() + 6, c.y() + 4, 0xFFFFFFFF);
    }

    private void confetti(Ctx c, long since) {
        for (int k = 0; k < 90; k++) {
            int h1 = (k * 7919 + 13) & 0x7fffffff, h2 = (k * 104729 + 7) & 0x7fffffff;
            int x = c.x() + h1 % c.w();
            int y = c.y() + (int) ((h2 % c.h() + since * (0.08f + (k % 5) * 0.03f)) % c.h());
            int col = 0xFF000000 | (java.awt.Color.HSBtoRGB((k % 12) / 12f, 0.75f, 1f) & 0xFFFFFF);
            c.g().fill(x, y, x + 3, y + 5, col);
        }
    }

    private void winnerPanel(Ctx c, float in) {
        int pw = 300, ph = 104, px = c.x() + (c.w() - pw) / 2, py = c.y() + (int) ((c.h() - ph) / 2 - (1 - in) * 20);
        GuiGraphicsExtractor g = c.g();
        g.fill(px - 2, py - 2, px + pw + 2, py + ph + 2, GOLD);
        g.fill(px, py, px + pw, py + ph, 0xFF14141F);
        c.head(winner, px + 12, py + 12, 80);
        c.box(px + 11, py + 11, px + 93, py + 93, GOLD);
        int tx = px + 104, tw = pw - 104 - 10;
        g.text(font, "WINNER!", tx, py + 12, GOLD);
        float sc = Math.min(2f, tw / (float) Math.max(1, font.width(winner.name)));
        g.pose().pushMatrix();
        g.pose().translate(tx, py + 28);
        g.pose().scale(sc, sc);
        g.text(font, winner.name, 0, 0, 0xFFFFFFFF);
        g.pose().popMatrix();
        if (!prize.isEmpty()) g.text(font, "wins " + fit(prize, tw - 30), tx, py + 52, 0xFFB8F0C8);
        if (!winner.viewer.startsWith("test:")) {
            String v = winner.viewer.substring(winner.viewer.indexOf(':') + 1);
            g.text(font, "chat: " + fit(v, tw - 40), tx, py + 66, 0xFF9A98C0);
        }
        g.text(font, "(" + all.size() + " entered)", tx, py + 82, 0xFF6A678F);
    }

    private String fit(String s, int w) {
        while (s.length() > 2 && font.width(s) > w) s = s.substring(0, s.length() - 1);
        return s;
    }

    // ================= helpers =================
    static int hue(float h) { return 0xFF000000 | (java.awt.Color.HSBtoRGB(h, 0.7f, 1f) & 0xFFFFFF); }

    static float clamp01(float x) { return x < 0 ? 0 : Math.min(1, x); }

    static float easeOut4(float x) { float p = 1 - clamp01(x); return 1 - p * p * p * p; }

    static float tri(float v) { // bounces between 0 and 1
        float m = ((v % 2f) + 2f) % 2f;
        return m < 1f ? m : 2f - m;
    }

    /** Best square grid for n cells in a w x h area. */
    static final class Grid {
        final int cols, rows, cs, ox, oy;

        Grid(Ctx c, int n) {
            int bc = 1, bs = 0;
            for (int cols = 1; cols <= n; cols++) {
                int rows = (n + cols - 1) / cols;
                int s = Math.min(c.w() / cols, c.h() / rows);
                if (s > bs) { bs = s; bc = cols; }
            }
            cols = bc;
            rows = (n + bc - 1) / bc;
            cs = Math.max(4, bs);
            ox = c.x() + (c.w() - cs * cols) / 2;
            oy = c.y() + (c.h() - cs * rows) / 2;
        }

        int x(int i) { return ox + (i % cols) * cs; }
        int y(int i) { return oy + (i / cols) * cs; }
    }

    // ================= 1. Race =================
    static final class Race implements Game {
        static final long RUN = 9000;
        List<Giveaway.Entrant> p;
        int n, win;
        float[] d, a, ph;
        int[] k;

        public void init(List<Giveaway.Entrant> pl, int w, Random r) {
            p = pl; n = pl.size(); win = w;
            d = new float[n]; a = new float[n]; ph = new float[n]; k = new int[n];
            for (int i = 0; i < n; i++) {
                d[i] = i == w ? 0f : 0.03f + r.nextFloat() * 0.2f;
                a[i] = 0.3f + r.nextFloat() * 0.65f;
                k[i] = 2 + r.nextInt(4);
                ph[i] = r.nextFloat() * 6.2832f;
            }
        }

        public long duration() { return RUN + 700; }

        /** 0..1 along the track. Always moves forward; the winner is exactly 1 at u = 1, everyone else falls short. */
        float prog(int i, float u) {
            if (u <= 1f) {
                float w = 6.2832f * k[i];
                return (1 - d[i]) * (u + a[i] * ((float) Math.sin(w * u + ph[i]) - (float) Math.sin(ph[i])) / w);
            }
            float base = prog(i, 1f);
            return base + (1 - base) * clamp01((u - 1f) / 0.1f);
        }

        public void draw(Ctx c, long t) {
            float u = Math.min(1.2f, t / (float) RUN);
            float lh = c.h() / (float) n;
            int hs = Math.max(14, Math.min(26, (int) lh - 2));
            int nameW = lh >= 10 ? 92 : 0;
            int x0 = c.x() + nameW + 4, fin = c.x() + c.w() - 14, x1 = fin - hs;
            int lead = 0;
            float best = -1;
            for (int i = 0; i < n; i++) { float pr = prog(i, u); if (pr > best) { best = pr; lead = i; } }
            for (int i = 0; i < n; i++) {
                int ly = c.y() + Math.round(i * lh);
                c.g().fill(c.x(), ly, c.x() + c.w(), ly + Math.round(lh), (i & 1) == 0 ? 0x28FFFFFF : 0x12FFFFFF);
                if (nameW > 0) c.text(trim(c, p.get(i).name, nameW - 4), c.x() + 3, ly + (int) (lh - 8) / 2, i == lead ? GOLD : 0xFFC9C6EE);
                float pr = prog(i, u);
                int hx = x0 + Math.round(pr * (x1 - x0));
                int bounce = u < 1f ? (int) Math.round(Math.sin(t / 90.0 + i * 1.7) * Math.min(1.5, lh / 8)) : 0;
                int hy = Math.max(c.y(), Math.min(c.y() + c.h() - hs, ly + (int) (lh - hs) / 2 + bounce));
                c.g().fill(x0, ly + (int) lh / 2, hx, ly + (int) lh / 2 + 1, 0x40FFFFFF);
                c.head(p.get(i), hx, hy, hs);
                if (i == lead && u < 1.1f) c.box(hx - 1, hy - 1, hx + hs + 1, hy + hs + 1, GOLD);
            }
            for (int yy = c.y(); yy < c.y() + c.h(); yy += 6) {
                c.g().fill(fin + 2, yy, fin + 6, yy + 3, 0xFFFFFFFF);
                c.g().fill(fin + 6, yy + 3, fin + 10, yy + 6, 0xFFFFFFFF);
            }
        }
    }

    static String trim(Ctx c, String s, int maxW) {
        while (s.length() > 2 && c.width(s) > maxW) s = s.substring(0, s.length() - 1);
        return s;
    }

    // ================= 2. Free-for-all =================
    static final class Ffa implements Game {
        static final long D = 10500;
        List<Giveaway.Entrant> p;
        int n, win;
        float[] px, py, vx, vy;
        long[] out;

        public void init(List<Giveaway.Entrant> pl, int w, Random r) {
            p = pl; n = pl.size(); win = w;
            px = new float[n]; py = new float[n]; vx = new float[n]; vy = new float[n]; out = new long[n];
            List<Integer> order = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                px[i] = r.nextFloat() * 2f; py[i] = r.nextFloat() * 2f;
                vx[i] = (0.07f + r.nextFloat() * 0.16f) * (r.nextBoolean() ? 1 : -1);
                vy[i] = (0.07f + r.nextFloat() * 0.16f) * (r.nextBoolean() ? 1 : -1);
                out[i] = Long.MAX_VALUE;
                if (i != w) order.add(i);
            }
            Collections.shuffle(order, r);
            long span = D - 3600 - 1500;
            for (int k = 0; k < order.size(); k++) out[order.get(k)] = 1500 + k * span / Math.max(1, order.size());
        }

        public long duration() { return D; }

        public void draw(Ctx c, long t) {
            int hs = Math.max(8, Math.min(30, (int) Math.sqrt(c.w() * (double) c.h() / (n * 7.0))));
            float sec = t / 1000f;
            int alive = 0;
            long lastOut = 0;
            for (int i = 0; i < n; i++) if (out[i] != Long.MAX_VALUE) lastOut = Math.max(lastOut, out[i]);
            for (int i = 0; i < n; i++) {
                if (t < out[i]) alive++;
                if (t - 700 >= out[i]) continue;
                int x = c.x() + Math.round(tri(px[i] + vx[i] * sec) * (c.w() - hs));
                int y = c.y() + Math.round(tri(py[i] + vy[i] * sec) * (c.h() - hs));
                if (t >= out[i]) {
                    float pr = (t - out[i]) / 700f;
                    int s = Math.max(2, Math.round(hs * (1 - pr)));
                    int rr = Math.round(hs * (0.6f + pr * 1.6f));
                    c.box(x + hs / 2 - rr, y + hs / 2 - rr, x + hs / 2 + rr, y + hs / 2 + rr, 0xFFFF4F4F);
                    c.head(p.get(i), x + (hs - s) / 2, y - Math.round(pr * 36) + (hs - s) / 2, s);
                } else {
                    c.head(p.get(i), x, y, hs);
                    if (hs >= 18) c.name(p.get(i).name, x + hs / 2, y + hs + 1, 70, 0xFFC9C6EE);
                    if (i == win && t > lastOut + 700) {
                        int pulse = 1 + (int) (Math.sin(t / 120.0) * 1.5 + 1.5);
                        c.box(x - pulse, y - pulse, x + hs + pulse, y + hs + pulse, GOLD);
                    }
                }
            }
            c.text("Alive: " + alive + " / " + n, c.x() + 6, c.y() + 5, 0xFFFFFFFF);
        }
    }

    // ================= 3. Roulette =================
    static final class Roulette implements Game {
        static final long RUN = 7500;
        int cells, winAt;
        List<Giveaway.Entrant> p;
        int win;
        int[] strip;
        float jitter;

        public void init(List<Giveaway.Entrant> pl, int w, Random r) {
            p = pl; win = w;
            int prev = -1;
            cells = Math.max(60, pl.size() + 12);
            winAt = cells - 12;
            strip = new int[cells];
            List<Integer> everyone = new ArrayList<>();
            for (int i = 0; i < pl.size(); i++) everyone.add(i);
            Collections.shuffle(everyone, r);
            for (int i = 0; i < cells; i++) {
                int v = i < everyone.size() ? everyone.get(i) : r.nextInt(pl.size());
                while (i >= everyone.size() && pl.size() > 1 && v == prev) v = r.nextInt(pl.size());
                strip[i] = v;
                prev = v;
            }
            strip[winAt] = w;
            jitter = (r.nextFloat() - 0.5f) * 0.7f;
        }

        public long duration() { return RUN + 600; }

        public void draw(Ctx c, long t) {
            int cell = Math.max(32, Math.min(72, c.h() / 3));
            int midY = c.y() + c.h() / 2;
            float target = winAt * cell + cell / 2f + jitter * cell;
            float scroll = target * easeOut4(t / (float) RUN);
            int cxm = c.x() + c.w() / 2;
            c.g().fill(c.x(), midY - cell / 2 - 6, c.x() + c.w(), midY + cell / 2 + 6, 0x30FFFFFF);
            int centerCell = Math.round((scroll - cell / 2f) / cell);
            for (int i = 0; i < cells; i++) {
                int x = Math.round(cxm - scroll + i * cell);
                if (x + cell < c.x() || x > c.x() + c.w()) continue;
                int hs = cell - 10;
                int x1 = Math.max(x, c.x()), x2 = Math.min(x + cell, c.x() + c.w());
                if (x1 != x || x2 != x + cell) continue; // partially outside: skip instead of spilling over the arena
                Giveaway.Entrant e = p.get(strip[i]);
                c.head(e, x + 5, midY - hs / 2 - 4, hs);
                c.name(e.name, x + cell / 2, midY + hs / 2 + 1, cell - 2, i == centerCell ? 0xFFFFFFFF : 0xFF8F8CB8);
            }
            int edge = Math.max(16, c.w() / 5);
            for (int k = 0; k < edge; k += 2) { // fade the sides
                int a = (int) (0xD0 * (1 - k / (float) edge));
                c.g().fill(c.x() + k, midY - cell / 2 - 6, c.x() + k + 2, midY + cell / 2 + 6, a << 24 | 0x0C0C16);
                c.g().fill(c.x() + c.w() - k - 2, midY - cell / 2 - 6, c.x() + c.w() - k, midY + cell / 2 + 6, a << 24 | 0x0C0C16);
            }
            c.g().fill(cxm - 1, midY - cell / 2 - 14, cxm + 1, midY + cell / 2 + 14, GOLD);
            c.g().fill(cxm - 5, midY - cell / 2 - 14, cxm + 5, midY - cell / 2 - 10, GOLD);
            c.g().fill(cxm - 5, midY + cell / 2 + 10, cxm + 5, midY + cell / 2 + 14, GOLD);
        }
    }

    // ================= 4. Hot Potato =================
    static final class Potato implements Game {
        static final long D = 11000;
        List<Giveaway.Entrant> p;
        int n, win, start;
        long[] elim;
        List<long[]> hops = new ArrayList<>(); // {time, from, to}
        long hopMs = 160;

        public void init(List<Giveaway.Entrant> pl, int w, Random r) {
            p = pl; n = pl.size(); win = w;
            elim = new long[n];
            java.util.Arrays.fill(elim, Long.MAX_VALUE);
            List<Integer> order = new ArrayList<>(), alive = new ArrayList<>();
            for (int i = 0; i < n; i++) { alive.add(i); if (i != w) order.add(i); }
            Collections.shuffle(order, r);
            double per = (D - 800 - 1700) / (double) Math.max(1, n - 1);
            int rounds = order.size();
            hopMs = (long) Math.max(60, Math.min(170, per * 0.16));
            int cur = alive.get(r.nextInt(alive.size()));
            start = cur;
            for (int k = 0; k < rounds; k++) {
                int loser = order.get(k);
                long rs = 800 + (long) (k * per);
                int nh = per >= 1000 ? 4 : per >= 600 ? 3 : per >= 350 ? 2 : 1;
                for (int h = 0; h < nh; h++) {
                    int to;
                    if (h == nh - 1) to = loser;
                    else do { to = alive.get(r.nextInt(alive.size())); } while (alive.size() > 1 && to == cur);
                    hops.add(new long[]{rs + (long) (h * per * 0.7 / nh), cur, to});
                    cur = to;
                }
                elim[loser] = rs + (long) (per * 0.82);
                alive.remove((Integer) loser);
                if (k < rounds - 1) {
                    int nx = alive.get(r.nextInt(alive.size()));
                    hops.add(new long[]{rs + (long) (per * 0.9), cur, nx});
                    cur = nx;
                }
            }
        }

        public long duration() { return D; }

        public void draw(Ctx c, long t) {
            int cx = c.x() + c.w() / 2, cy = c.y() + c.h() / 2;
            int rad = Math.min(c.w(), c.h()) / 2 - 22;
            int hs = Math.max(16, Math.min(34, (int) (2 * Math.PI * rad / n * 0.8)));
            if (n == 1) hs = 34;
            int[][] pos = new int[n][2];
            for (int i = 0; i < n; i++) {
                double ang = -Math.PI / 2 + i * 2 * Math.PI / n;
                pos[i][0] = cx + (int) Math.round(Math.cos(ang) * rad);
                pos[i][1] = cy + (int) Math.round(Math.sin(ang) * rad);
            }
            int alive = 0;
            for (int i = 0; i < n; i++) {
                if (t < elim[i]) alive++;
                if (t - 700 >= elim[i]) continue;
                int hx = pos[i][0] - hs / 2, hy = pos[i][1] - hs / 2;
                if (t >= elim[i]) {
                    float pr = (t - elim[i]) / 700f;
                    int rr = Math.round(hs * (0.5f + pr * 2f));
                    int col = pr < 0.5f ? 0xFFFFB02E : 0xFFFF4F4F;
                    c.box(pos[i][0] - rr, pos[i][1] - rr, pos[i][0] + rr, pos[i][1] + rr, col);
                    int s = Math.max(2, Math.round(hs * (1 - pr)));
                    c.head(p.get(i), pos[i][0] - s / 2, pos[i][1] - s / 2, s);
                } else {
                    c.head(p.get(i), hx, hy, hs);
                    if (hs >= 16) c.name(p.get(i).name, pos[i][0], hy + hs + 1, 70, 0xFFC9C6EE);
                }
            }
            // the potato
            int from = start, to = start;
            long since = Long.MAX_VALUE;
            for (long[] h : hops) {
                if (h[0] <= t) { from = (int) h[1]; to = (int) h[2]; since = t - h[0]; } else break;
            }
            float f = since >= hopMs ? 1f : since / (float) hopMs;
            int ex = Math.round(pos[from][0] + (pos[to][0] - pos[from][0]) * f);
            int ey = Math.round(pos[from][1] + (pos[to][1] - pos[from][1]) * f) - (int) (Math.sin(f * Math.PI) * 14);
            if (t < D - 500 || alive > 1) {
                int px = ex - 5 + (cx > ex ? hs / 2 + 2 : -hs / 2 - 2), py = ey - 5;
                boolean flash = (t / 110) % 2 == 0;
                c.g().fill(px, py, px + 10, py + 10, flash ? 0xFFFF7A1A : 0xFFE0A030);
                c.g().fill(px + 4, py - 4, px + 6, py, 0xFFFFFFFF);
                c.g().fill(px + 3, py - 6, px + 7, py - 4, flash ? 0xFFFF4F4F : 0xFFFFD24A);
            }
            c.text("Left: " + alive, c.x() + 6, c.y() + 5, 0xFFFFFFFF);
        }
    }

    // ================= 5. Bracket =================
    static final class Bracket implements Game {
        List<Giveaway.Entrant> p;
        int n, win, size, rounds;
        int[][] slot; // slot[round][i] = player index or -1

        public void init(List<Giveaway.Entrant> pl, int w, Random r) {
            p = pl; n = pl.size(); win = w;
            size = 2;
            while (size < n) size *= 2;
            rounds = Integer.numberOfTrailingZeros(size);
            slot = new int[rounds + 1][];
            for (int i = 0; i <= rounds; i++) { slot[i] = new int[size >> i]; java.util.Arrays.fill(slot[i], -1); }
            int byes = size - n;
            List<int[]> pairs = new ArrayList<>();
            List<Integer> ids = new ArrayList<>();
            for (int i = 0; i < n; i++) ids.add(i);
            Collections.shuffle(ids, r);
            int q = 0;
            for (int b = 0; b < byes; b++) pairs.add(new int[]{ids.get(q++), -1});
            while (q < n) { pairs.add(new int[]{ids.get(q), ids.get(q + 1)}); q += 2; }
            Collections.shuffle(pairs, r);
            for (int j = 0; j < pairs.size(); j++) {
                slot[0][2 * j] = pairs.get(j)[0];
                slot[0][2 * j + 1] = pairs.get(j)[1];
            }
            for (int rd = 0; rd < rounds; rd++) {
                for (int j = 0; j < slot[rd].length / 2; j++) {
                    int a = slot[rd][2 * j], b = slot[rd][2 * j + 1];
                    int res = a < 0 ? b : b < 0 ? a : a == w ? a : b == w ? b : (r.nextBoolean() ? a : b);
                    slot[rd + 1][j] = res;
                }
            }
        }

        public long duration() { return 1500 + rounds * 1700L; }

        long revealAt(int rd) { return 900 + rd * 1700L; } // when round rd's winners move on

        public void draw(Ctx c, long t) {
            int cols = rounds + 1, colW = c.w() / cols;
            for (int col = 0; col <= rounds; col++) {
                int slots = size >> col;
                float sh = c.h() / (float) slots;
                int hs = Math.max(4, Math.min(28, Math.min((int) sh - 2, colW - 26)));
                boolean shown = col == 0 || t >= revealAt(col - 1);
                int x = c.x() + col * colW + 6;
                for (int i = 0; i < slots; i++) {
                    int pi = slot[col][i];
                    if (pi < 0 || !shown) continue;
                    int y = c.y() + Math.round(i * sh + (sh - hs) / 2);
                    c.head(p.get(pi), x, y, hs);
                    boolean lost = col < rounds && t >= revealAt(col) && slot[col + 1][i / 2] != pi;
                    if (lost) c.g().fill(x, y, x + hs, y + hs, 0xB0000000);
                    else if (pi == win && col == rounds) c.box(x - 2, y - 2, x + hs + 2, y + hs + 2, GOLD);
                    if (hs >= 16 && col < rounds && !lost) c.name(p.get(pi).name, x + hs / 2, y + hs, colW - 4, 0xFFC9C6EE);
                    if (col < rounds && t >= revealAt(col) && !lost) {
                        // connector to the next round
                        int j = i / 2;
                        float nsh = c.h() / (float) (slots / 2);
                        int ny = c.y() + Math.round(j * nsh + nsh / 2);
                        int mx = c.x() + (col + 1) * colW + 1;
                        int cy2 = y + hs / 2;
                        c.g().fill(x + hs, cy2, mx, cy2 + 1, 0xFFFFD24A);
                        c.g().fill(mx, Math.min(cy2, ny), mx + 1, Math.max(cy2, ny) + 1, 0xFFFFD24A);
                    }
                }
            }
            int rd = 0;
            while (rd < rounds && t >= revealAt(rd)) rd++;
            String label = rd >= rounds ? "Final done" : rd == rounds - 1 ? "Final" : rd == rounds - 2 && rounds > 2 ? "Semi-finals" : "Round " + (rd + 1) + " of " + rounds;
            c.text(label, c.x() + 6, c.y() + 4, 0xFFFFFFFF);
        }
    }

    // ================= 6. High Roll =================
    static final class HighRoll implements Game {
        static final long D = 9500;
        List<Giveaway.Entrant> p;
        int n, win;
        int[] roll;
        long[] lock;

        public void init(List<Giveaway.Entrant> pl, int w, Random r) {
            p = pl; n = pl.size(); win = w;
            roll = new int[n];
            lock = new long[n];
            int top = 85 + r.nextInt(16);
            for (int i = 0; i < n; i++) roll[i] = i == w ? top : 1 + r.nextInt(top - 1);
            Integer[] idx = new Integer[n];
            for (int i = 0; i < n; i++) idx[i] = i;
            java.util.Arrays.sort(idx, (x, y) -> i2(roll[x], roll[y], x, y, w));
            long span = D - 2800 - 1400;
            for (int k = 0; k < n; k++) lock[idx[k]] = 1400 + k * span / Math.max(1, n - 1);
            lock[w] = D - 1000;
        }

        private static int i2(int a, int b, int x, int y, int w) {
            if (x == w) return 1;
            if (y == w) return -1;
            return Integer.compare(a, b);
        }

        public long duration() { return D; }

        public void draw(Ctx c, long t) {
            Grid gr = new Grid(c, n);
            int hs = gr.cs >= 26 ? gr.cs - 16 : gr.cs - 4;
            boolean nums = gr.cs >= 26;
            for (int i = 0; i < n; i++) {
                int x = gr.x(i), y = gr.y(i);
                boolean locked = t >= lock[i];
                boolean top = locked && i == win && t >= D - 1000;
                c.g().fill(x + 1, y + 1, x + gr.cs - 1, y + gr.cs - 1, locked ? 0x30FFFFFF : 0x18FFFFFF);
                c.head(p.get(i), x + (gr.cs - hs) / 2, y + 2, hs);
                if (nums) {
                    int shown = locked ? roll[i] : 1 + (int) (((t / 55) * 37 + i * 91L) % 100);
                    String s = String.valueOf(shown);
                    c.text(s, x + (gr.cs - c.width(s)) / 2, y + hs + 5, locked ? (top ? GOLD : 0xFFB8F0C8) : 0xFF8F8CB8);
                } else if (locked) {
                    c.g().fill(x + 1, y + gr.cs - 3, x + gr.cs - 1, y + gr.cs - 1, 0xFF4FD8A0);
                }
                if (top) c.box(x, y, x + gr.cs, y + gr.cs, GOLD);
            }
        }
    }

    // ================= 7. Spotlight =================
    static final class Spotlight implements Game {
        List<Giveaway.Entrant> p;
        int n, win;
        int[] seq;
        long[] at;

        public void init(List<Giveaway.Entrant> pl, int w, Random r) {
            p = pl; n = pl.size(); win = w;
            int steps = n == 1 ? 1 : 38;
            seq = new int[steps];
            at = new long[steps];
            long tt = 700;
            int prev = -1;
            for (int k = 0; k < steps; k++) {
                int v;
                if (k == steps - 1) v = w;
                else do { v = r.nextInt(n); } while (n > 1 && (v == prev || (n > 2 && k == steps - 2 && v == w)));
                seq[k] = v;
                prev = v;
                at[k] = tt;
                float f = k / (float) steps;
                tt += (long) (60 + 460 * f * f * f);
            }
        }

        public long duration() { return at[at.length - 1] + 900; }

        public void draw(Ctx c, long t) {
            Grid gr = new Grid(c, n);
            int hs = Math.max(4, gr.cs - 8);
            int cur = -1, prev = -1;
            for (int k = 0; k < seq.length; k++) { if (at[k] <= t) { prev = cur; cur = seq[k]; } else break; }
            boolean end = t >= at[at.length - 1];
            for (int i = 0; i < n; i++) {
                int x = gr.x(i), y = gr.y(i);
                c.g().fill(x + 1, y + 1, x + gr.cs - 1, y + gr.cs - 1, 0x18FFFFFF);
                c.head(p.get(i), x + (gr.cs - hs) / 2, y + (gr.cs - hs) / 2, hs);
                if (cur >= 0 && i != cur) c.g().fill(x + 1, y + 1, x + gr.cs - 1, y + gr.cs - 1, 0x88000000);
            }
            if (prev >= 0 && !end) c.box(gr.x(prev), gr.y(prev), gr.x(prev) + gr.cs, gr.y(prev) + gr.cs, 0x80FFD24A);
            if (cur >= 0) {
                int x = gr.x(cur), y = gr.y(cur);
                int pulse = end ? (int) (Math.sin(t / 110.0) * 1.5 + 1.5) : 0;
                c.box(x - pulse, y - pulse, x + gr.cs + pulse, y + gr.cs + pulse, GOLD);
                c.box(x + 1 - pulse, y + 1 - pulse, x + gr.cs - 1 + pulse, y + gr.cs - 1 + pulse, GOLD);
                if (gr.cs >= 34) c.name(p.get(cur).name, x + gr.cs / 2, y + gr.cs - 9, gr.cs, 0xFFFFFFFF);
            }
        }
    }

    // ---------- shared by the elimination games ----------
    /** When each player goes out, spread from first to last (ms). The winner never does. */
    static long[] outTimes(int n, int win, Random r, long first, long last) {
        long[] out = new long[n];
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < n; i++) if (i != win) order.add(i);
        Collections.shuffle(order, r);
        for (int k = 0; k < order.size(); k++)
            out[order.get(k)] = order.size() == 1 ? last : first + k * (last - first) / (order.size() - 1);
        out[win] = Long.MAX_VALUE;
        return out;
    }

    static void disc(Ctx c, int cx, int cy, int r, int color) {
        for (int dy = -r; dy < r; dy += 2) {
            int half = (int) Math.sqrt(Math.max(0, r * r - (dy + 1) * (dy + 1)));
            c.g().fill(cx - half, cy + dy, cx + half, cy + dy + 2, color);
        }
    }

    static int alive(long[] out, long t) {
        int a = 0;
        for (long o : out) if (t < o) a++;
        return a;
    }

    static void winnerBox(Ctx c, int x, int y, int size, long t) {
        int pulse = 1 + (int) (Math.sin(t / 120.0) * 1.5 + 1.5);
        c.box(x - pulse, y - pulse, x + size + pulse, y + size + pulse, GOLD);
    }

    // ================= 8. Sumo =================
    static final class Sumo implements Game {
        static final long D = 11000;
        List<Giveaway.Entrant> p;
        int n, win;
        float[] ang, rad, ph;
        long[] out;

        public void init(List<Giveaway.Entrant> pl, int w, Random r) {
            p = pl; n = pl.size(); win = w;
            ang = new float[n]; rad = new float[n]; ph = new float[n];
            for (int i = 0; i < n; i++) {
                ang[i] = i * 6.2832f / n;
                rad[i] = 0.25f + r.nextFloat() * 0.65f;
                ph[i] = r.nextFloat() * 6.2832f;
            }
            out = outTimes(n, w, r, 1500, D - 1400);
        }

        public long duration() { return D; }

        public void draw(Ctx c, long t) {
            int cx = c.x() + c.w() / 2, cy = c.y() + c.h() / 2;
            int full = Math.min(c.w(), c.h()) / 2 - 6;
            int ring = Math.round(full * (1f - 0.6f * clamp01(t / (float) (D - 1400))));
            int hs = Math.max(7, Math.min(28, (int) (full * 1.6 / Math.sqrt(n))));
            disc(c, cx, cy, ring + 4, 0xFFB0303A);
            disc(c, cx, cy, ring, 0xFFD8B67A);
            float sec = t / 1000f;
            for (int i = 0; i < n; i++) {
                if (t - 700 >= out[i]) continue;
                long at = Math.min(t, out[i]);
                float a = ang[i] + at / 2600f + (float) Math.sin(at / 420.0 + ph[i]) * 0.35f;
                float rr = rad[i] * (float) (0.8 + 0.2 * Math.sin(at / 300.0 + ph[i] * 2));
                if (i == win) rr *= 1f - clamp01((t - (D - 2000)) / 800f);
                int rn = t >= out[i] ? Math.round(full * (1f - 0.6f * clamp01(out[i] / (float) (D - 1400)))) : ring;
                float dist = rr * Math.max(0, rn - hs / 2f);
                int s = hs;
                if (t >= out[i]) { // shoved out of the ring
                    float pr = (t - out[i]) / 700f;
                    dist += pr * full;
                    s = Math.max(2, Math.round(hs * (1 - pr)));
                }
                int x = cx + Math.round((float) Math.cos(a) * dist) - s / 2;
                int y = cy + Math.round((float) Math.sin(a) * dist) - s / 2;
                x = Math.max(c.x(), Math.min(c.x() + c.w() - s, x));
                y = Math.max(c.y(), Math.min(c.y() + c.h() - s, y));
                c.head(p.get(i), x, y, s);
                if (i == win && alive(out, t) == 1) winnerBox(c, x, y, s, t);
            }
            c.text("In the ring: " + alive(out, t), c.x() + 6, c.y() + 5, 0xFFFFFFFF);
        }
    }

    // ================= 9. Floor is Lava =================
    static final class Lava implements Game {
        static final long D = 11000;
        List<Giveaway.Entrant> p;
        int n, win;
        long[] out;

        public void init(List<Giveaway.Entrant> pl, int w, Random r) {
            p = pl; n = pl.size(); win = w;
            out = outTimes(n, w, r, 1800, D - 1400);
        }

        public long duration() { return D; }

        public void draw(Ctx c, long t) {
            c.g().fill(c.x(), c.y(), c.x() + c.w(), c.y() + c.h(), 0xFFB63A0A);
            for (int k = 0; k < 110; k++) {
                int x = c.x() + (k * 7919 + 31) % Math.max(1, c.w() - 6);
                int y = c.y() + (k * 4793 + 17) % Math.max(1, c.h() - 4);
                if (((t / 260) + k) % 3 == 0) c.g().fill(x, y, x + 6, y + 3, 0xFFFFA32A);
            }
            Grid gr = new Grid(c, n);
            int hs = Math.max(4, Math.min(34, gr.cs - 8));
            for (int i = 0; i < n; i++) {
                int x = gr.x(i), y = gr.y(i), m = (gr.cs - hs) / 2;
                if (t < out[i]) {
                    boolean warn = out[i] != Long.MAX_VALUE && out[i] - t < 700 && (t / 90) % 2 == 0;
                    c.g().fill(x + 2, y + 2, x + gr.cs - 2, y + gr.cs - 2, warn ? 0xFFE83030 : 0xFF6E6A74);
                    int hop = (int) Math.abs(Math.sin(t / 210.0 + i * 1.3) * 3);
                    c.head(p.get(i), x + m, y + m - hop, hs);
                    if (i == win && alive(out, t) == 1) winnerBox(c, x + m, y + m - hop, hs, t);
                } else if (t < out[i] + 600) {
                    int s = Math.max(2, Math.round(hs * (1 - (t - out[i]) / 600f)));
                    c.head(p.get(i), x + (gr.cs - s) / 2, y + (gr.cs - s) / 2 + (hs - s) / 3, s);
                }
            }
            c.text("Still standing: " + alive(out, t), c.x() + 6, c.y() + 5, 0xFFFFFFFF);
        }
    }

    // ================= 10. Boss Fight =================
    static final class Boss implements Game {
        static final long RUN = 9500;
        List<Giveaway.Entrant> p;
        int n, win;
        int[] dmg;
        float[] curve;

        public void init(List<Giveaway.Entrant> pl, int w, Random r) {
            p = pl; n = pl.size(); win = w;
            dmg = new int[n]; curve = new float[n];
            int top = 900 + r.nextInt(100);
            for (int i = 0; i < n; i++) {
                dmg[i] = i == w ? top : (int) (top * (0.3f + r.nextFloat() * 0.66f));
                curve[i] = i == w ? 1.45f : 0.55f + r.nextFloat() * 0.75f;
            }
        }

        public long duration() { return RUN + 1000; }

        public void draw(Ctx c, long t) {
            float u = clamp01(t / (float) RUN);
            long total = 0, now = 0;
            int lead = 0;
            float[] val = new float[n];
            for (int i = 0; i < n; i++) {
                val[i] = dmg[i] * (float) Math.pow(u, curve[i]);
                total += dmg[i];
                now += (long) val[i];
                if (val[i] > val[lead]) lead = i;
            }
            float hp = u >= 1 ? 0 : 1f - now / (float) total;
            int top = 46, cx = c.x() + c.w() / 2;
            if (u < 1) {
                int shake = (t / 70) % 3 == 0 ? 2 : 0, bx = cx - 14 + shake, by = c.y() + 4;
                c.g().fill(bx, by, bx + 28, by + 28, 0xFF3E7A32);
                c.g().fill(bx + 5, by + 8, bx + 11, by + 13, 0xFFFF3030);
                c.g().fill(bx + 17, by + 8, bx + 23, by + 13, 0xFFFF3030);
                c.g().fill(bx + 7, by + 19, bx + 21, by + 23, 0xFF15260F);
            } else {
                disc(c, cx, c.y() + 18, 8 + (int) Math.min(16, (t - RUN) / 40), 0xFFFFA32A);
            }
            int bw = Math.min(220, c.w() - 40);
            c.g().fill(cx - bw / 2, c.y() + 35, cx + bw / 2, c.y() + 41, 0xFF401418);
            c.g().fill(cx - bw / 2, c.y() + 35, cx - bw / 2 + Math.round(bw * hp), c.y() + 41, 0xFFE83848);
            int cols = n > 100 ? 6 : n > 40 ? 4 : n > 10 ? 2 : 1, rows = (n + cols - 1) / cols;
            float lh = (c.h() - top) / (float) rows;
            int hs = Math.max(4, Math.min(18, (int) lh - 2)), colW = c.w() / cols;
            for (int i = 0; i < n; i++) {
                int x = c.x() + (i / rows) * colW + 4, y = c.y() + top + Math.round((i % rows) * lh);
                c.head(p.get(i), x, y, hs);
                int barMax = colW - hs - 48;
                int len = Math.round(barMax * val[i] / 1000f);
                c.g().fill(x + hs + 4, y + 1, x + hs + 4 + len, y + hs - 1, i == lead ? GOLD : 0xFF4F7BE8);
                if (hs >= 8) c.text(String.valueOf((int) val[i]), x + hs + 8 + len, y + (hs - 8) / 2, 0xFFFFFFFF);
                if (hs >= 10 && len > 50) c.text(trim(c, p.get(i).name, len - 6), x + hs + 7, y + (hs - 8) / 2, 0xFF101018);
                if (i == win && u >= 1) winnerBox(c, x, y, hs, t);
            }
        }
    }

    // ================= 11. Lava Climb =================
    static final class Climb implements Game {
        static final long D = 11000;
        List<Giveaway.Entrant> p;
        int n, win;
        float[] gap, ph;
        long[] out;

        public void init(List<Giveaway.Entrant> pl, int w, Random r) {
            p = pl; n = pl.size(); win = w;
            gap = new float[n]; ph = new float[n];
            for (int i = 0; i < n; i++) {
                gap[i] = 0.06f + r.nextFloat() * 0.2f;
                ph[i] = r.nextFloat() * 6.2832f;
            }
            out = outTimes(n, w, r, 2200, D - 1400);
        }

        public long duration() { return D; }

        static float level(long t) { return 0.78f * clamp01((t - 900) / (float) (D - 2300)); }

        public void draw(Ctx c, long t) {
            float lw = c.w() / (float) n;
            int hs = Math.max(14, Math.min(30, (int) lw - 2));
            int usable = c.h() - hs - 18, floor = c.y() + c.h();
            for (int i = 0; i < n; i++) {
                int lx = c.x() + Math.round(i * lw), x = lx + (int) (lw - hs) / 2;
                c.g().fill(x + hs / 2 - 1, c.y() + 16, x + hs / 2 + 1, floor, 0x40FFFFFF);
                if (t - 500 >= out[i]) continue;
                long at = Math.min(t, out[i]);
                float left = i == win ? 1f : clamp01((out[i] - at) / 1600f); // losers slip back into the lava
                float g = (gap[i] + 0.03f * (float) Math.sin(at / 260.0 + ph[i])) * left;
                float h = (level(at) + g) * clamp01(at / 900f);
                int s = t >= out[i] ? Math.max(2, Math.round(hs * (1 - (t - out[i]) / 500f))) : hs;
                int y = floor - Math.round(h * usable) - s;
                c.head(p.get(i), x + (hs - s) / 2, y, s);
                if (i == win && alive(out, t) == 1) winnerBox(c, x, y, s, t);
            }
            int top = floor - Math.round(level(t) * usable);
            c.g().fill(c.x(), top, c.x() + c.w(), floor, 0xD0E8540C);
            for (int x = c.x(); x < c.x() + c.w() - 6; x += 10)
                if (((t / 200) + x / 10) % 2 == 0) c.g().fill(x, top - 2, x + 6, top, 0xFFFFB02E);
            c.text("Still climbing: " + alive(out, t), c.x() + 6, c.y() + 5, 0xFFFFFFFF);
        }
    }

    // ================= 12. Balloon Pop =================
    static final class Balloons implements Game {
        static final long D = 10500;
        List<Giveaway.Entrant> p;
        int n, win;
        long[] out;

        public void init(List<Giveaway.Entrant> pl, int w, Random r) {
            p = pl; n = pl.size(); win = w;
            out = outTimes(n, w, r, 1500, D - 1500);
        }

        public long duration() { return D; }

        public void draw(Ctx c, long t) {
            Grid gr = new Grid(c, n);
            int hs = Math.max(4, Math.min(24, gr.cs / 2 - 4)), br = Math.max(3, Math.min(14, gr.cs / 4));
            for (int i = 0; i < n; i++) {
                int bob = (int) Math.round(Math.sin(t / 330.0 + i) * 2);
                int bx = gr.x(i) + gr.cs / 2, by = gr.y(i) + br + 2 + bob, hy = by + br + 4;
                if (i == win && t > D - 1400) { int up = (int) ((t - (D - 1400)) / 90); by -= up; hy -= up; }
                int col = hue((i * 0.137f) % 1f);
                if (t < out[i]) {
                    c.g().fill(bx, by + br, bx + 1, hy, 0xFFDDDDDD);
                    disc(c, bx, by, br, col);
                    c.head(p.get(i), bx - hs / 2, hy, hs);
                    if (i == win && alive(out, t) == 1) winnerBox(c, bx - hs / 2, hy, hs, t);
                    if (out[i] != Long.MAX_VALUE && out[i] - t < 350) { // dart on its way
                        float f = 1 - (out[i] - t) / 350f;
                        int dx = c.x() + c.w() / 2 + Math.round((bx - c.x() - c.w() / 2) * f);
                        int dy = c.y() + c.h() + Math.round((by - c.y() - c.h()) * f);
                        c.g().fill(dx - 1, dy, dx + 2, dy + 8, 0xFFFFFFFF);
                    }
                } else if (t < out[i] + 700) {
                    float pr = (t - out[i]) / 700f;
                    int rr = br + Math.round(pr * br);
                    if (pr < 0.4f) c.box(bx - rr, by - rr, bx + rr, by + rr, col);
                    int fall = hy + Math.round(pr * pr * 60);
                    if (fall + hs < c.y() + c.h()) c.head(p.get(i), bx - hs / 2, fall, hs);
                }
            }
            c.text("Floating: " + alive(out, t), c.x() + 6, c.y() + 5, 0xFFFFFFFF);
        }
    }

    // ================= 13. Musical Chairs =================
    static final class Chairs implements Game {
        static final long ROUND = 1900;
        List<Giveaway.Entrant> p;
        int n, win, rounds;
        int[] outRound; // the round each player misses a chair in

        public void init(List<Giveaway.Entrant> pl, int w, Random r) {
            p = pl; n = pl.size(); win = w;
            rounds = Math.max(1, Math.min(6, n - 1));
            outRound = new int[n];
            List<Integer> order = new ArrayList<>();
            for (int i = 0; i < n; i++) if (i != w) order.add(i);
            Collections.shuffle(order, r);
            for (int k = 0; k < order.size(); k++) outRound[order.get(k)] = k * rounds / order.size();
            outRound[w] = rounds;
        }

        public long duration() { return rounds * ROUND + 800; }

        public void draw(Ctx c, long t) {
            int round = (int) Math.min(rounds - 1, t / ROUND);
            long in = t - round * ROUND;
            boolean sit = in >= 1100;
            boolean over = t >= rounds * ROUND;
            int cx = c.x() + c.w() / 2, cy = c.y() + c.h() / 2;
            int rad = Math.min(c.w(), c.h()) / 2 - 16;
            int hs = Math.max(16, Math.min(28, (int) (2 * Math.PI * rad / n * 0.75)));
            int chairs = 0, standing = 0;
            for (int i = 0; i < n; i++) { if (outRound[i] > round) chairs++; if (outRound[i] >= round) standing++; }
            int idx = 0;
            for (int i = 0; i < n; i++) if (outRound[i] > round) {
                double a = -Math.PI / 2 + idx++ * 2 * Math.PI / chairs;
                int r2 = chairs == 1 ? 0 : (int) (rad * 0.55);
                int x = cx + (int) Math.round(Math.cos(a) * r2), y = cy + (int) Math.round(Math.sin(a) * r2);
                c.g().fill(x - hs / 2 - 2, y - hs / 2 - 2, x + hs / 2 + 2, y + hs / 2 + 2, 0xFF8A5A2B);
                c.g().fill(x - hs / 2 - 2, y - hs / 2 - 6, x + hs / 2 + 2, y - hs / 2 - 2, 0xFF6B431E);
            }
            idx = 0;
            int seat = 0;
            for (int i = 0; i < n; i++) {
                if (outRound[i] < round) continue;
                double a = -Math.PI / 2 + idx++ * 2 * Math.PI / standing + Math.min(t, round * ROUND + 1100) / 700.0;
                float wx = cx + (float) Math.cos(a) * rad, wy = cy + (float) Math.sin(a) * rad;
                boolean safe = outRound[i] > round;
                float tx = wx, ty = wy;
                if (safe) {
                    double sa = -Math.PI / 2 + seat++ * 2 * Math.PI / chairs;
                    int r2 = chairs == 1 ? 0 : (int) (rad * 0.55);
                    tx = cx + (float) Math.cos(sa) * r2;
                    ty = cy + (float) Math.sin(sa) * r2;
                }
                float f = sit ? clamp01((in - 1100) / 300f) : 0;
                int x = Math.round(wx + (tx - wx) * f) - hs / 2, y = Math.round(wy + (ty - wy) * f) - hs / 2;
                c.head(p.get(i), x, y, hs);
                if (sit && !safe) c.box(x - 2, y - 2, x + hs + 2, y + hs + 2, 0xFFFF4F4F);
                if (over && i == win) winnerBox(c, x, y, hs, t);
            }
            c.text("Round " + (round + 1) + " of " + rounds + (sit ? "  -  SIT!" : "  -  music playing..."), c.x() + 6, c.y() + 5, 0xFFFFFFFF);
        }
    }

    // ================= 14. Minefield =================
    static final class Mines implements Game {
        static final long D = 11000;
        List<Giveaway.Entrant> p;
        int n, win;
        float[] ph;
        long[] out;

        public void init(List<Giveaway.Entrant> pl, int w, Random r) {
            p = pl; n = pl.size(); win = w;
            ph = new float[n];
            for (int i = 0; i < n; i++) ph[i] = r.nextFloat() * 6.2832f;
            out = outTimes(n, w, r, 1500, D - 1800);
        }

        public long duration() { return D; }

        public void draw(Ctx c, long t) {
            float lh = c.h() / (float) n;
            int hs = Math.max(14, Math.min(24, (int) lh - 2));
            int fin = c.x() + c.w() - 12, run = fin - hs - c.x() - 6;
            c.g().fill(c.x(), c.y(), c.x() + c.w(), c.y() + c.h(), 0xFF2F5A2C);
            for (int yy = c.y(); yy < c.y() + c.h() - 3; yy += 6) c.g().fill(fin, yy, fin + 6, yy + 3, 0xFFFFFFFF);
            for (int i = 0; i < n; i++) {
                int y = Math.max(c.y(), Math.min(c.y() + c.h() - hs, c.y() + Math.round(i * lh) + (int) (lh - hs) / 2));
                long at = Math.min(t, out[i]);
                float u = clamp01(at / (float) (D - 900));
                float wob = (float) (Math.sin(at / 500.0 + ph[i]) - Math.sin(ph[i])) * 0.03f * (1 - u);
                int x = c.x() + 4 + Math.round(clamp01(u + wob) * run);
                if (t < out[i]) {
                    c.head(p.get(i), x, y, hs);
                    if (i == win && alive(out, t) == 1) winnerBox(c, x, y, hs, t);
                } else {
                    float pr = (t - out[i]) / 600f;
                    if (pr < 1) disc(c, x + hs / 2, y + hs / 2, 4 + Math.round(pr * hs), pr < 0.5f ? 0xFFFFD24A : 0xFFFF5A1F);
                    else c.g().fill(x + 2, y + hs / 2 - 1, x + hs - 2, y + hs / 2 + 2, 0xFF1B1B1B);
                }
            }
            c.text("Survivors: " + alive(out, t), c.x() + 6, c.y() + 5, 0xFFFFFFFF);
        }
    }

    // ================= 15. Archery =================
    static final class Archery implements Game {
        List<Giveaway.Entrant> p;
        int n, win;
        int[] score, order;
        float[] ang;
        long step;

        public void init(List<Giveaway.Entrant> pl, int w, Random r) {
            p = pl; n = pl.size(); win = w;
            score = new int[n]; order = new int[n]; ang = new float[n];
            int top = 90 + r.nextInt(10);
            for (int i = 0; i < n; i++) {
                score[i] = i == w ? top : 5 + r.nextInt(top - 6);
                ang[i] = r.nextFloat() * 6.2832f;
                order[i] = i;
            }
            for (int i = n - 1; i > 0; i--) { int j = r.nextInt(i + 1); int tmp = order[i]; order[i] = order[j]; order[j] = tmp; }
            step = Math.min(900, 9000 / n);
        }

        public long duration() { return 600 + n * step + 900; }

        public void draw(Ctx c, long t) {
            int rad = Math.min(c.w() / 2, c.h()) / 2 - 8;
            int cx = c.x() + c.w() / 2 - c.w() / 8, cy = c.y() + c.h() / 2;
            int[] rings = {0xFFEDEDED, 0xFF202028, 0xFF3A7BE0, 0xFFE03A3A, 0xFFFFD24A};
            for (int k = 0; k < 5; k++) disc(c, cx, cy, rad * (5 - k) / 5, rings[k]);
            int hs = Math.max(8, Math.min(20, rad / 5));
            int shot = (int) Math.min(n, Math.max(0, (t - 600) / step));
            int best = -1;
            for (int k = 0; k < Math.min(n, shot + 1); k++) {
                int i = order[k];
                float d = (100 - score[i]) / 100f * rad;
                int x = cx + Math.round((float) Math.cos(ang[i]) * d), y = cy + Math.round((float) Math.sin(ang[i]) * d);
                if (k == shot) { // in the air
                    if (t < 600) break;
                    float f = clamp01(((t - 600) % step) / (float) step);
                    int sx = c.x() + 10, sy = c.y() + c.h() - 20;
                    c.head(p.get(i), Math.round(sx + (x - sx) * f) - hs / 2, Math.round(sy + (y - sy) * f - (float) Math.sin(f * Math.PI) * 40) - hs / 2, hs);
                    c.text(trim(c, p.get(i).name, 110) + " shoots...", c.x() + 6, c.y() + 5, 0xFFFFFFFF);
                } else {
                    c.head(p.get(i), x - hs / 2, y - hs / 2, hs);
                    if (best < 0 || score[i] > score[best]) best = i;
                }
            }
            int lx = cx + rad + 14, lw = c.x() + c.w() - lx - 6;
            if (best >= 0 && lw > 40) {
                c.text("Best shot", lx, cy - 40, GOLD);
                c.head(p.get(best), lx, cy - 26, 32);
                c.text(trim(c, p.get(best).name, lw), lx, cy + 12, 0xFFFFFFFF);
                c.text(score[best] + " points", lx, cy + 24, 0xFFB8F0C8);
                if (shot >= n) winnerBox(c, lx, cy - 26, 32, t);
            }
            c.text("Arrows: " + shot + " / " + n, c.x() + 6, c.y() + c.h() - 12, 0xFFFFFFFF);
        }
    }
}
