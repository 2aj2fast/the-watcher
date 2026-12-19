package com.watcher;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;

public class WatcherClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ClientTickEvents.START_CLIENT_TICK.register(Haunt::tick);
        WorldRenderEvents.LAST.register(WatcherRenderer::render);
        HudRenderCallback.EVENT.register(Hud::render);

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
            ClientCommandManager.literal("watcher")
                .executes(c -> {
                    c.getSource().sendFeedback(Text.literal(
                        "/watcher spawn | scare | trauma <0-100> | break | calm | safe | unsafe | off | on"));
                    return 1;
                })
                .then(ClientCommandManager.literal("spawn").executes(c -> {
                    boolean ok = Haunt.forceSpawn(MinecraftClient.getInstance());
                    c.getSource().sendFeedback(Text.literal(ok ? "It is behind you." : "No ground found nearby, try again."));
                    return 1;
                }))
                .then(ClientCommandManager.literal("scare").executes(c -> {
                    Haunt.forceScare(MinecraftClient.getInstance());
                    return 1;
                }))
                .then(ClientCommandManager.literal("trauma")
                    .then(ClientCommandManager.argument("amount", DoubleArgumentType.doubleArg(0, 100)).executes(c -> {
                        Haunt.trauma = DoubleArgumentType.getDouble(c, "amount");
                        return 1;
                    })))
                .then(ClientCommandManager.literal("break").executes(c -> {
                    Haunt.forceBreak(MinecraftClient.getInstance());
                    return 1;
                }))
                .then(ClientCommandManager.literal("calm").executes(c -> {
                    Haunt.calmDown(MinecraftClient.getInstance());
                    c.getSource().sendFeedback(Text.literal("Everything is quiet. For now."));
                    return 1;
                }))
                .then(ClientCommandManager.literal("safe").executes(c -> {
                    Haunt.safeMode = true;
                    c.getSource().sendFeedback(Text.literal("Safe mode ON: Breaking Point will not drop your items or hunt anyone/anything."));
                    return 1;
                }))
                .then(ClientCommandManager.literal("unsafe").executes(c -> {
                    Haunt.safeMode = false;
                    c.getSource().sendFeedback(Text.literal("Safe mode OFF: full Breaking Point."));
                    return 1;
                }))
                .then(ClientCommandManager.literal("off").executes(c -> {
                    Haunt.enabled = false;
                    Haunt.hardReset(MinecraftClient.getInstance());
                    c.getSource().sendFeedback(Text.literal("The Watcher is disabled."));
                    return 1;
                }))
                .then(ClientCommandManager.literal("on").executes(c -> {
                    Haunt.enabled = true;
                    c.getSource().sendFeedback(Text.literal("The Watcher is enabled."));
                    return 1;
                }))
        ));
    }
}
