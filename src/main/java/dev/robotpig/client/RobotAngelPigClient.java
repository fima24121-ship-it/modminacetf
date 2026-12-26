package dev.robotpig.client;

import dev.robotpig.RobotAngelPig;
import dev.robotpig.RobotPigEntity;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityModelLayerRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.network.PacketByteBuf;
import org.lwjgl.glfw.GLFW;

public class RobotAngelPigClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        KeyBinding flip = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.robot_angel_pig.flip",
            InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_R, "category.robot_angel_pig"));
        EntityModelLayerRegistry.registerModelLayer(RobotPigModel.LAYER, RobotPigModel::getTexturedModelData);
        EntityRendererRegistry.register(RobotAngelPig.ROBOT_PIG, RobotPigRenderer::new);

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            boolean flipPressed = false;
            while (flip.wasPressed()) flipPressed = true;
            if (client.player == null || !(client.player.getVehicle() instanceof RobotPigEntity pig)
                    || pig.getPrimaryPassenger() != client.player) return;
            boolean free = client.currentScreen == null;
            pig.setInput(free && client.options.forwardKey.isPressed(), free && client.options.backKey.isPressed(),
                free && client.options.leftKey.isPressed(), free && client.options.rightKey.isPressed(),
                free && client.options.jumpKey.isPressed(), free && client.options.sneakKey.isPressed(),
                free && flipPressed);
            PacketByteBuf buf = PacketByteBufs.create();
            buf.writeFloat(pig.pose);
            buf.writeFloat(pig.roll);
            buf.writeFloat(pig.thrust);
            ClientPlayNetworking.send(RobotAngelPig.POSE_PACKET, buf);
        });
    }
}
