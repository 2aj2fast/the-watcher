package com.watcher;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

/** Runs on servers (and the built-in server). Registers the messages and ticks the one shared Watcher. */
public class WatcherMain implements ModInitializer {
    @Override
    public void onInitialize() {
        Net.register();
        ModBlocks.register();
        ShrineGen.init();
        ServerPlayNetworking.registerGlobalReceiver(Net.Report.ID, (payload, context) ->
            ServerWatcher.report(context.player().getUuid(), payload.trauma(), payload.bp()));
        ServerTickEvents.END_SERVER_TICK.register(ServerWatcher::tick);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> ServerWatcher.forceModeBroadcast());
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> ServerWatcher.drop(handler.player.getUuid()));
    }
}
