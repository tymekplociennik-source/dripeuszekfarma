package pl.dripeuszek.farm;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

public class FarmScreen extends Screen {
    private static final int W = 320;
    private static final int ROW = 34;
    private static final int[] KEEP_VALUES = {0, 16, 32, 64, 128, 256};
    private static final int[] CAM_VALUES = {3, 5, 7, 10, 14};
    private static final int[] DEP_VALUES = {1, 9, 18, 27};

    private static final String[] NAMES = {"Kopanie (motyka)", "Sadzenie", "Zbieranie", "Skrzynie (odkładanie)"};
    private static final String[] EMPTY = {
            "brak – naprawia grządki w strefie zbierania/sadzenia",
            "brak – sadzi w strefie zbierania / w zasięgu",
            "brak – zbiera w całym zasięgu",
            "brak – marchewki zostają w ekwipunku"
    };
    private int zoneY;
    private int topY;

    public FarmScreen() {
        super(Text.literal("DripeuszekFarm"));
    }

    private static Text onOff(String name, boolean v) {
        return Text.literal(name + ": " + (v ? "\u00a7aWŁ" : "\u00a7cWYŁ"));
    }

    private static Text keepText() {
        return Text.literal("Zostaw na sadzenie: " + FarmConfig.keep);
    }

    private static Text depText() {
        int v = FarmConfig.depositSlots;
        String n = v <= 1 ? "1 stack" : v <= 9 ? "1/4 eq" : v <= 18 ? "pół eq" : "3/4 eq";
        return Text.literal("Odkładaj od: " + n);
    }

    private static Text delayText() {
        return Text.literal("Opóźnienie: " + FarmConfig.delay + " tick");
    }

    private static Text camText() {
        int c = FarmConfig.camSpeed;
        String n = c <= 3 ? "bardzo wolno" : c <= 5 ? "wolno" : c <= 7 ? "średnio" : c <= 10 ? "szybko" : "bardzo szybko";
        return Text.literal("Kamera: " + n);
    }

    private static Zone zone(int i) {
        return i == 0 ? FarmConfig.till : i == 1 ? FarmConfig.plant : FarmConfig.harvest;
    }

    private static int next(int[] values, int current) {
        for (int v : values) {
            if (v > current) return v;
        }
        return values[0];
    }

    @Override
    protected void init() {
        int x = width / 2 - W / 2;
        int y = Math.max(18, (height - 330) / 2 + 8);
        topY = y;
        int half = W / 2 - 2;
        int rx = x + W / 2 + 2;

        addDrawableChild(ButtonWidget.builder(onOff("Autofarm", FarmConfig.enabled), b -> {
            FarmConfig.toggle(client);
            b.setMessage(onOff("Autofarm", FarmConfig.enabled));
        }).dimensions(x, y, W, 20).build());

        addDrawableChild(new RadiusSlider(x, y + 24, W, 20));

        addDrawableChild(ButtonWidget.builder(delayText(), b -> {
            FarmConfig.delay = FarmConfig.delay >= 10 ? 1 : FarmConfig.delay + 1;
            b.setMessage(delayText());
        }).dimensions(x, y + 48, half, 20).build());

        addDrawableChild(ButtonWidget.builder(camText(), b -> {
            FarmConfig.camSpeed = next(CAM_VALUES, FarmConfig.camSpeed);
            b.setMessage(camText());
        }).dimensions(rx, y + 48, half, 20).build());

        addDrawableChild(ButtonWidget.builder(keepText(), b -> {
            FarmConfig.keep = next(KEEP_VALUES, FarmConfig.keep);
            b.setMessage(keepText());
        }).dimensions(x, y + 72, half, 20).build());

        addDrawableChild(ButtonWidget.builder(depText(), b -> {
            FarmConfig.depositSlots = next(DEP_VALUES, FarmConfig.depositSlots);
            b.setMessage(depText());
        }).dimensions(rx, y + 72, half, 20).build());

        addDrawableChild(ButtonWidget.builder(onOff("Chodzenie", FarmConfig.walk), b -> {
            FarmConfig.walk = !FarmConfig.walk;
            b.setMessage(onOff("Chodzenie", FarmConfig.walk));
        }).dimensions(x, y + 96, half, 20).build());

        addDrawableChild(ButtonWidget.builder(onOff("Pokaż strefy", FarmConfig.showZones), b -> {
            FarmConfig.showZones = !FarmConfig.showZones;
            b.setMessage(onOff("Pokaż strefy", FarmConfig.showZones));
        }).dimensions(rx, y + 96, half, 20).build());

        addDrawableChild(ButtonWidget.builder(onOff("Kilof", FarmConfig.usePickaxe), b -> {
            FarmConfig.usePickaxe = !FarmConfig.usePickaxe;
            b.setMessage(onOff("Kilof", FarmConfig.usePickaxe));
        }).dimensions(x, y + 120, half, 20).build());

        addDrawableChild(ButtonWidget.builder(onOff("Sadzenie z drugiej ręki", FarmConfig.offhandPlant), b -> {
            FarmConfig.offhandPlant = !FarmConfig.offhandPlant;
            b.setMessage(onOff("Sadzenie z drugiej ręki", FarmConfig.offhandPlant));
        }).dimensions(rx, y + 120, half, 20).build());

        addDrawableChild(ButtonWidget.builder(onOff("Naprawiaj grządki", FarmConfig.retill), b -> {
            FarmConfig.retill = !FarmConfig.retill;
            b.setMessage(onOff("Naprawiaj grządki", FarmConfig.retill));
        }).dimensions(x, y + 144, half, 20).build());

        addDrawableChild(ButtonWidget.builder(onOff("Dirt w dziurach", FarmConfig.fillDirt), b -> {
            FarmConfig.fillDirt = !FarmConfig.fillDirt;
            b.setMessage(onOff("Dirt w dziurach", FarmConfig.fillDirt));
        }).dimensions(rx, y + 144, half, 20).build());

        zoneY = y + 172;
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            int by = zoneY + i * ROW;
            addDrawableChild(ButtonWidget.builder(Text.literal(idx == 3 ? "Dodaj" : "Zaznacz"), b -> {
                if (idx == 3) FarmBot.startSelectChest(client);
                else FarmBot.startSelect(client, zone(idx), NAMES[idx]);
            }).dimensions(x + W - 142, by, 70, 20).build());
            addDrawableChild(ButtonWidget.builder(Text.literal("Wyczyść"), b -> {
                if (idx == 3) FarmConfig.chests.clear();
                else zone(idx).clear();
                FarmConfig.save();
                FarmBot.reset(client);
            }).dimensions(x + W - 68, by, 68, 20).build());
        }

        addDrawableChild(ButtonWidget.builder(Text.literal("Zamknij"), b -> close())
                .dimensions(x, zoneY + 4 * ROW + 2, W, 20).build());
    }

    private String chestsText() {
        if (FarmConfig.chests.isEmpty()) return null;
        StringBuilder sb = new StringBuilder(FarmConfig.chests.size() + " szt.: ");
        boolean first = true;
        for (BlockPos c : FarmConfig.chests) {
            if (!first) sb.append("; ");
            sb.append(c.getX()).append(' ').append(c.getY()).append(' ').append(c.getZ());
            first = false;
        }
        String s = sb.toString();
        if (textRenderer.getWidth(s) > W) s = textRenderer.trimToWidth(s, W - 12) + "…";
        return s;
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        int x = width / 2 - W / 2;
        ctx.drawCenteredTextWithShadow(textRenderer, Text.literal("DripeuszekFarm – autofarm marchewek"), width / 2, topY - 12, 0xFFFFFF);
        for (int i = 0; i < 4; i++) {
            int by = zoneY + i * ROW;
            ctx.drawTextWithShadow(textRenderer, Text.literal(NAMES[i]), x, by + 6, 0xFFFFFF);
            String d = i == 3 ? chestsText() : zone(i).describe();
            ctx.drawTextWithShadow(textRenderer, Text.literal(d != null ? d : EMPTY[i]), x, by + 22, d != null ? 0x55FF55 : 0xAAAAAA);
        }
    }

    @Override
    public void removed() {
        FarmConfig.save();
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    private static class RadiusSlider extends SliderWidget {
        RadiusSlider(int x, int y, int w, int h) {
            super(x, y, w, h, Text.empty(), (FarmConfig.radius - 1) / 99.0);
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            setMessage(Text.literal("Zasięg: " + FarmConfig.radius + " bloków"));
        }

        @Override
        protected void applyValue() {
            FarmConfig.radius = 1 + (int) Math.round(value * 99);
        }
    }
}
