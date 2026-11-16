package dev.ranastudios.crystal.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;

import java.util.function.Consumer;

/** Flat CC button. PRIMARY is purple, DANGER red; SELECTED marks the active tab or option. */
public class CButton extends AbstractButton {
    public enum Kind { NORMAL, PRIMARY, DANGER }

    private final Kind kind;
    private final Consumer<CButton> onPress;
    private boolean selected;

    public CButton(int x, int y, int w, int h, Component label, Kind kind, Consumer<CButton> onPress) {
        super(x, y, w, h, label);
        this.kind = kind;
        this.onPress = onPress;
    }

    public CButton(int x, int y, int w, int h, Component label, Consumer<CButton> onPress) {
        this(x, y, w, h, label, Kind.NORMAL, onPress);
    }

    public CButton selected(boolean selected) {
        this.selected = selected;
        return this;
    }

    public boolean isSelected() {
        return selected;
    }

    @Override
    public void onPress(InputWithModifiers input) {
        onPress.accept(this);
    }

    @Override
    protected void renderContents(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        boolean hot = active && isHoveredOrFocused();
        int fill;
        int border;
        int text = active ? Style.TEXT : Style.TEXT_FAINT;
        switch (kind) {
            case PRIMARY -> {
                fill = !active ? Style.CARD : hot ? Style.ACCENT_HOVER : Style.ACCENT;
                border = !active ? Style.BORDER : fill;
            }
            case DANGER -> {
                fill = !active ? Style.CARD : hot ? Style.DANGER_HOVER : Style.DANGER;
                border = !active ? Style.BORDER : fill;
            }
            default -> {
                fill = selected ? Style.ACCENT_SOFT : hot ? Style.CARD_HOVER : Style.CARD;
                border = selected || (hot && isFocused()) ? Style.ACCENT : Style.BORDER;
                if (!active) {
                    fill = Style.CARD;
                }
            }
        }
        Style.box(g, getX(), getY(), width, height, ARGB.multiplyAlpha(fill, alpha), ARGB.multiplyAlpha(border, alpha));
        Font font = Minecraft.getInstance().font;
        String label = font.plainSubstrByWidth(getMessage().getString(), width - 6);
        g.drawString(font, label, getX() + (width - font.width(label)) / 2, getY() + (height - 8) / 2,
            ARGB.multiplyAlpha(text, alpha), false);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
