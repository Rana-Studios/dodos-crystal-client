package dev.ranastudios.crystal.ui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

/** CC-styled yes/no dialog. The confirm button is red unless another kind is given (red: destructive actions). */
public final class ConfirmDialog extends Screen {
    private static final int W = 260;

    private final Screen parent;
    private final Component body;
    private final Component confirm;
    private final Runnable onConfirm;
    private final CButton.Kind kind;
    private List<FormattedCharSequence> lines = List.of();
    private int top;

    public ConfirmDialog(Screen parent, Component title, Component body, Component confirm, Runnable onConfirm) {
        this(parent, title, body, confirm, CButton.Kind.DANGER, onConfirm);
    }

    public ConfirmDialog(Screen parent, Component title, Component body, Component confirm, CButton.Kind kind, Runnable onConfirm) {
        super(title);
        this.kind = kind;
        this.parent = parent;
        this.body = body;
        this.confirm = confirm;
        this.onConfirm = onConfirm;
    }

    @Override
    protected void init() {
        lines = font.split(body, W - 24);
        int h = 44 + lines.size() * 10 + 28;
        top = (height - h) / 2;
        int left = (width - W) / 2;
        int by = top + h - 30;
        addRenderableWidget(new CButton(left + 12, by, (W - 28) / 2, 20, confirm, kind, b -> onConfirm.run()));
        addRenderableWidget(new CButton(left + 16 + (W - 28) / 2, by, (W - 28) / 2, 20, Component.translatable("gui.cancel"), b -> onClose()));
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float partialTick) {
        parent.renderBackground(g, mx, my, partialTick);
        g.fill(0, 0, width, height, 0x80000000);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        int left = (width - W) / 2;
        int h = 44 + lines.size() * 10 + 28;
        Style.box(g, left, top, W, h, Style.PANEL, Style.BORDER);
        g.drawString(font, title, left + 12, top + 12, Style.TEXT, false);
        for (int i = 0; i < lines.size(); i++) {
            g.drawString(font, lines.get(i), left + 12, top + 30 + i * 10, Style.TEXT_DIM, false);
        }
        Style.widgets(g, children(), mx, my, partialTick);
    }

    /** Dev self tests only: press the confirm button. */
    /** Dev self test only: the dialog's text. */
    public String testBody() {
        return body.getString();
    }

    public void testConfirm() {
        onConfirm.run();
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }
}
