package greenchests;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

public class GreenChestsConfigScreen extends Screen {
    private final Screen parent;

    public GreenChestsConfigScreen(Screen parent) {
        super(Component.literal("Ambient Core"));
        this.parent = parent;
    }

    private static Component chestLabel() {
        return Component.literal("Подсветка сундуков (включая двойные): "
                + (GreenChestsConfig.chestsEnabled ? "ВКЛ" : "ВЫКЛ"));
    }

    private static Component portalLabel() {
        return Component.literal("Подсветка рамок портала Энда: "
                + (GreenChestsConfig.portalFramesEnabled ? "ВКЛ" : "ВЫКЛ"));
    }

    private static Component spawnerLabel() {
        return Component.literal("Подсветка спавнеров: "
                + (GreenChestsConfig.spawnersEnabled ? "ВКЛ" : "ВЫКЛ"));
    }

    @Override
    protected void init() {
        int buttonWidth = Math.min(320, this.width - 20);
        int left = (this.width - buttonWidth) / 2;
        int top = this.height / 2 - 54;

        this.addRenderableWidget(Button.builder(chestLabel(), button -> {
            GreenChestsConfig.chestsEnabled = !GreenChestsConfig.chestsEnabled;
            GreenChestsConfig.save();
            button.setMessage(chestLabel());
        }).bounds(left, top, buttonWidth, 20).build());

        this.addRenderableWidget(Button.builder(portalLabel(), button -> {
            GreenChestsConfig.portalFramesEnabled = !GreenChestsConfig.portalFramesEnabled;
            GreenChestsConfig.save();
            button.setMessage(portalLabel());
        }).bounds(left, top + 28, buttonWidth, 20).build());

        this.addRenderableWidget(Button.builder(spawnerLabel(), button -> {
            GreenChestsConfig.spawnersEnabled = !GreenChestsConfig.spawnersEnabled;
            GreenChestsConfig.save();
            button.setMessage(spawnerLabel());
        }).bounds(left, top + 56, buttonWidth, 20).build());

        this.addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> this.onClose())
                .bounds(this.width / 2 - 100, top + 88, 200, 20).build());
    }

    @Override
    public void onClose() {
        GreenChestsConfig.save();
        this.minecraft.gui.setScreen(this.parent);
    }
}
