package com.hidecommands.paper.gui;

import com.hidecommands.paper.model.GuiView;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

public final class HideCommandsInventoryHolder implements InventoryHolder {

    private Inventory inventory;
    private final GuiView view;

    public HideCommandsInventoryHolder(GuiView view) {
        this.view = view;
    }

    public GuiView getView() {
        return view;
    }

    public void setInventory(Inventory inventory) {
        this.inventory = inventory;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
