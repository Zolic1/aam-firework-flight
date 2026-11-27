package dev.aam.flight.bench;

import dev.aam.flight.AamConfig;
import dev.aam.flight.config.ConfigOption;
import dev.aam.flight.gun.LmgGun;
import dev.aam.flight.item.ItemStats;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 调参工作台界面（每行独立输入框喵） */
public class TuningScreen extends AbstractContainerScreen<TuningMenu> {

    private static final int ROW_H = 15;
    private static final int VISIBLE = 9;
    private static final int PANEL_X = 176;

    private final Map<String, Double> edits = new LinkedHashMap<>();
    private final EditBox[] fields = new EditBox[VISIBLE];
    private int scroll = 0;
    /** 程序回写值时屏蔽 responder（防止把旧值写回 edits 喵） */
    private boolean updating = false;

    public TuningScreen(TuningMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = 400;
        this.imageHeight = 206;
        this.inventoryLabelY = 112;
    }

    @Override
    protected void init() {
        super.init();

        for (int i = 0; i < VISIBLE; i++) {
            final int row = i;
            EditBox box = new EditBox(font, 0, 0, 56, 12, Component.literal("值"));
            box.setMaxLength(16);
            box.setResponder(text -> onType(row, text));
            addRenderableWidget(box);
            fields[i] = box;
        }

        addRenderableWidget(Button.builder(Component.literal("保存"), b -> save(false))
                .bounds(leftPos + imageWidth - 110, topPos + imageHeight - 24, 50, 18).build());
        addRenderableWidget(Button.builder(Component.literal("重置"), b -> save(true))
                .bounds(leftPos + imageWidth - 56, topPos + imageHeight - 24, 50, 18).build());
    }

    private void onType(int row, String text) {
        if (updating) return;
        List<ConfigOption> list = options();
        int idx = scroll + row;
        if (idx < 0 || idx >= list.size()) return;
        ConfigOption opt = list.get(idx);
        String t = text.trim();
        if (t.isEmpty()) {
            edits.remove(opt.name());
            return;
        }
        try {
            double v = Double.parseDouble(t);
            if (!Double.isFinite(v)) return;
            edits.put(opt.name(), Math.max(-1.0E9, Math.min(1.0E9, opt.fromDisplay(v))));
        } catch (NumberFormatException ignored) {
        }
    }

    private void save(boolean reset) {
        // 先把当前屏幕上输入框的值立刻同步进 edits（不依赖 responder 时机喵）
        List<ConfigOption> list = options();
        for (int i = 0; i < VISIBLE; i++) {
            int idx = scroll + i;
            if (idx < 0 || idx >= list.size()) continue;
            ConfigOption opt = list.get(idx);
            String text = fields[i].getValue().trim();
            if (text.isEmpty()) continue;
            try {
                double v = Double.parseDouble(text);
                if (Double.isFinite(v)) {
                    edits.put(opt.name(), Math.max(-1.0E9, Math.min(1.0E9, opt.fromDisplay(v))));
                }
            } catch (NumberFormatException ignored) {
            }
        }

        List<String> names = new ArrayList<>();
        List<Double> values = new ArrayList<>();
        if (!reset) {
            edits.forEach((k, v) -> {
                names.add(k);
                values.add(v);
            });
        }
        ClientPlayNetworking.send(new TuneApplyPayload(net.minecraft.core.BlockPos.ZERO, names, values, reset));
        edits.clear();
    }

    /** 只显示「这个物品有的」参数喵 */
    private List<ConfigOption> options() {
        ItemStack gun = menu.gun();
        if (gun.isEmpty()) return List.of();

        List<ConfigOption> all = AamConfig.options();
        List<ConfigOption> out = new ArrayList<>();

        if (LmgGun.isGun(null, gun)) {
            // 先列本类型的常用参数，再列模组全部参数（去重喵）
            int type = ItemStats.effectiveInt(gun, "lmg_type");
            java.util.List<String> names = AamConfig.effectiveParams(type);
            for (String n : names) {
                ConfigOption o = AamConfig.option(n);
                if (o != null) out.add(o);
            }
            for (ConfigOption o : all) {
                if (!out.contains(o)) out.add(o);   // 其余属性也展示喵
            }
            return out;
        }
        if (gun.getItem() instanceof BowItem || gun.getItem() instanceof CrossbowItem) {
            // 弓/弩：导弹与火箭参数喵
            for (ConfigOption o : all) {
                String n = o.name();
                if (n.startsWith("m") || n.equals("rsalvo")) out.add(o);
            }
            return out;
        }
        // 其它：只显示物品上已经设置过的参数喵
        for (ConfigOption o : all) {
            if (ItemStats.hasBase(gun, o.name())) out.add(o);
        }
        return out;
    }

    private double valueOf(ConfigOption opt) {
        Double edit = edits.get(opt.name());
        if (edit != null) return edit;
        ItemStack gun = menu.gun();
        if (!gun.isEmpty()) {
            if ("lmg_type".equals(opt.name()) && !ItemStats.hasBase(gun, "lmg_type")) {
                return LmgGun.gunType(gun);   // 没设过 → 显示推断出的类型喵
            }
            return ItemStats.effective(gun, opt.name());
        }
        return opt.get();
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;
        g.fill(x, y, x + imageWidth, y + imageHeight, 0xFF181820);
        g.fill(x + 1, y + 1, x + imageWidth - 1, y + imageHeight - 1, 0xFF2B2B36);

        // 三个槽位：物品 / 铁 / 火药（按菜单坐标画喵）
        for (int i = 0; i < 3; i++) {
            var s = menu.slots.get(i);
            int sx = x + s.x;
            int sy = y + s.y;
            g.fill(sx - 2, sy - 2, sx + 18, sy + 18, 0xFF11111A);
            g.fill(sx - 1, sy - 1, sx + 17, sy + 17, 0xFF3A3A48);
        }
        g.drawString(font, "铁", x + 40, y + 53, 0xFFBFBFBF, false);
        g.drawString(font, "火药", x + 40, y + 77, 0xFFBFBFBF, false);

        // 参数面板底色喵
        g.fill(x + PANEL_X - 2, y + 14, x + imageWidth - 6, y + 16 + VISIBLE * ROW_H, 0xFF14141C);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        renderTooltip(g, mouseX, mouseY);

        ItemStack gun = menu.gun();
        List<ConfigOption> list = options();

        if (gun.isEmpty()) {
            for (EditBox f : fields) f.setVisible(false);
            g.drawString(font, "把物品放进左边格子喵", leftPos + PANEL_X, topPos + 20, 0xFFFFD27A, false);
            return;
        }

        int px = leftPos + PANEL_X;
        int rowY = topPos + 18;

        for (int i = 0; i < VISIBLE; i++) {
            int idx = scroll + i;
            if (idx >= list.size()) {
                fields[i].setVisible(false);
                continue;
            }
            ConfigOption opt = list.get(idx);
            int y = rowY + i * ROW_H;
            boolean isEnum = !AamConfig.enumChoices(opt.name()).isEmpty();
            fields[i].setVisible(!isEnum);
            fields[i].setX(leftPos + imageWidth - 62);
            fields[i].setY(y);

            String name = ItemStats.displayNameClient(opt.name());
            boolean edited = edits.containsKey(opt.name());
            g.drawString(font, name, px, y + 2, edited ? 0xFF7CFF7C : 0xFFE6E6E6, false);

            if (isEnum) {
                var choices = AamConfig.enumChoices(opt.name());
                int v = (int) Math.round(valueOf(opt));
                v = Math.max(0, Math.min(choices.size() - 1, v));
                String label = "◀ " + choices.get(v) + " ▶";
                g.drawString(font, label, leftPos + imageWidth - 20 - font.width(label), y + 2,
                        edited ? 0xFF7CFF7C : 0xFFA8E0FF, false);
            }
            if (!fields[i].isFocused()) {
                double v = valueOf(opt);
                String text = opt.formatDisplay(v);
                if (!text.equals(fields[i].getValue())) {
                    updating = true;
                    fields[i].setValue(text);
                    updating = false;
                }
            }
        }
    }

    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubled) {
        ItemStack gun = menu.gun();
        if (!gun.isEmpty()) {
            double mx0 = event.x();
            double my0 = event.y();
            int px0 = leftPos + PANEL_X;
            int py0 = topPos + 18;
            if (mx0 >= px0 && mx0 <= leftPos + imageWidth - 8 && my0 >= py0 && my0 <= py0 + VISIBLE * ROW_H) {
                int idx0 = scroll + (int) ((my0 - py0) / ROW_H);
                List<ConfigOption> list0 = options();
                if (idx0 >= 0 && idx0 < list0.size()) {
                    ConfigOption opt0 = list0.get(idx0);
                    var choices0 = AamConfig.enumChoices(opt0.name());
                    if (!choices0.isEmpty()) {
                        int cur0 = (int) Math.round(valueOf(opt0));
                        int next0 = (mx0 > leftPos + imageWidth - 60) ? cur0 + 1 : cur0 - 1;
                        if (next0 < 0) next0 = choices0.size() - 1;
                        if (next0 >= choices0.size()) next0 = 0;
                        edits.put(opt0.name(), (double) next0);
                        return true;
                    }
                }
            }
        }
        if (super.mouseClicked(event, doubled)) return true;
        if (gun.isEmpty()) return false;

        double mx = event.x();
        double my = event.y();
        int px = leftPos + PANEL_X;
        int py = topPos + 18;
        if (mx < px || mx > leftPos + imageWidth - 8 || my < py || my > py + VISIBLE * ROW_H) return false;

        int idx = scroll + (int) ((my - py) / ROW_H);
        List<ConfigOption> list = options();
        if (idx < 0 || idx >= list.size()) return false;
        ConfigOption opt = list.get(idx);

        var choices = AamConfig.enumChoices(opt.name());
        if (choices.isEmpty()) return false;

        int cur = (int) Math.round(valueOf(opt));
        int next = (mx > leftPos + imageWidth - 60) ? cur + 1 : cur - 1;
        if (next < 0) next = choices.size() - 1;
        if (next >= choices.size()) next = 0;
        edits.put(opt.name(), (double) next);
        return true;
    }
    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        int max = Math.max(0, options().size() - VISIBLE);
        int old = scroll;
        scroll = (int) Math.max(0, Math.min(max, scroll - Math.signum(dy)));
        if (scroll != old) {
            for (EditBox f : fields) f.setFocused(false);
        }
        return true;
    }
}
