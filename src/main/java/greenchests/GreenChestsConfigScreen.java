package greenchests;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

public class GreenChestsConfigScreen extends Screen {
    private final Screen parent;

    public GreenChestsConfigScreen(Screen parent) {
        super(Component.literal("Green Chests"));
        this.parent = parent;
    }

    private static Component label() {
        return Component.literal("Подсветка сундуков через стены: "
                + (GreenChestsConfig.enabled ? "ВКЛ" : "ВЫКЛ"));
    }

    @Override
    protected void init() {
        this.addRenderableWidget(Button.builder(label(), button -> {
            GreenChestsConfig.enabled = !GreenChestsConfig.enabled;
            GreenChestsConfig.save();
            button.setMessage(label());
        }).bounds(this.width / 2 - 140, this.height / 2 - 24, 280, 20).build());

        this.addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> this.onClose())
                .bounds(this.width / 2 - 100, this.height / 2 + 8, 200, 20).build());
    }

    @Override
    public void onClose() {
        GreenChestsConfig.save();
        this.minecraft.gui.setScreen(this.parent);
    }
}
