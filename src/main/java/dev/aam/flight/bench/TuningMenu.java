package dev.aam.flight.bench;

import dev.aam.flight.gun.LmgGun;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** 调参工作台菜单喵：0=物品，1=铁，2=火药，后面玩家背包喵 */
public class TuningMenu extends AbstractContainerMenu {

    public static final int SLOT_GUN = 0;
    public static final int SLOT_IRON = 1;
    public static final int SLOT_POWDER = 2;

    private final Container container;
    private final TuningBenchBlockEntity bench;

    /** 客户端构造喵 */
    public TuningMenu(int id, Inventory inv) {
        this(id, inv, new TuningBenchBlockEntity(net.minecraft.core.BlockPos.ZERO,
                ModBlocks.TUNING_BENCH.defaultBlockState()));
    }

    public TuningMenu(int id, Inventory inv, TuningBenchBlockEntity bench) {
        super(ModBlocks.TUNING_MENU, id);
        this.bench = bench;
        this.container = bench.container();

        addSlot(new Slot(container, 0, 17, 25) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return LmgGun.isGun(null, stack);
            }

            @Override
            public int getMaxStackSize() {
                return 1;
            }
        });
        addSlot(new Slot(container, 1, 17, 49) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return stack.is(Items.IRON_INGOT);
            }
        });
        addSlot(new Slot(container, 2, 17, 73) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return stack.is(Items.GUNPOWDER);
            }
        });

        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inv, col + row * 9 + 9, 8 + col * 18, 124 + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(inv, col, 8 + col * 18, 182));
        }
    }

    public TuningBenchBlockEntity bench() {
        return bench;
    }

    public ItemStack gun() {
        return container.getItem(0);
    }

    public ItemStack iron() {
        return container.getItem(1);
    }

    public ItemStack powder() {
        return container.getItem(2);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();
        if (index <= SLOT_POWDER) {
            if (!moveItemStackTo(stack, SLOT_POWDER + 1, slots.size(), true)) return ItemStack.EMPTY;
        } else if (LmgGun.isGun(null, stack)) {
            if (!moveItemStackTo(stack, SLOT_GUN, SLOT_GUN + 1, false)) return ItemStack.EMPTY;
        } else if (stack.is(Items.IRON_INGOT)) {
            if (!moveItemStackTo(stack, SLOT_IRON, SLOT_IRON + 1, false)) return ItemStack.EMPTY;
        } else if (stack.is(Items.GUNPOWDER)) {
            if (!moveItemStackTo(stack, SLOT_POWDER, SLOT_POWDER + 1, false)) return ItemStack.EMPTY;
        } else {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return copy;
    }

    @Override
    public boolean stillValid(Player player) {
        return true;
    }

    public void refresh() {
        if (bench != null) bench.setChanged();
        broadcastChanges();
    }
}
