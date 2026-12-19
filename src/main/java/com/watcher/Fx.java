package com.watcher;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.MovingSoundInstance;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;

/** Sound helpers. Everything uses vanilla sounds (pitched / layered), so there are no audio files to download. */
public final class Fx {
    private Fx() {}

    private static final Random RNG = Random.create();

    public static SoundEvent ev(String id) {
        return SoundEvent.of(Identifier.ofVanilla(id));
    }

    /** Sound coming from a spot in the world. */
    public static void at(String id, Vec3d p, float vol, float pitch) {
        MinecraftClient.getInstance().getSoundManager().play(
            new PositionedSoundInstance(ev(id), SoundCategory.HOSTILE, vol, pitch, RNG, p.x, p.y, p.z));
    }

    /** Sound that plays "inside your head". */
    public static void head(String id, float vol, float pitch) {
        MinecraftClient.getInstance().getSoundManager().play(PositionedSoundInstance.master(ev(id), pitch, vol));
    }

    /** The looping buzz that follows the Watcher (a pitched-down angry bee loop). */
    public static class Buzz extends MovingSoundInstance {
        public Buzz() {
            super(ev("entity.bee.loop_aggressive"), SoundCategory.HOSTILE, Random.create());
            this.repeat = true;
            this.repeatDelay = 0;
            this.volume = 0.01f;
            this.pitch = 0.6f;
        }

        public void set(Vec3d p, float v, float pi) {
            this.x = p.x;
            this.y = p.y + 1.2;
            this.z = p.z;
            this.volume = v;
            this.pitch = pi;
        }

        @Override
        public void tick() {}

        public void end() {
            setDone();
            MinecraftClient.getInstance().getSoundManager().stop(this);
        }
    }
}
