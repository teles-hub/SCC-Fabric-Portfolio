package de.scc.calculator.mixin.client;

import de.scc.calculator.client.SccSoundGate;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Replaces NeoForge's {@code PlaySoundEvent}: every sound that reaches the
 * vanilla engine is offered to {@link SccSoundGate} first.
 */
@Environment(EnvType.CLIENT)
@Mixin(SoundEngine.class)
public abstract class SoundEngineMixin {

    @Inject(method = "play", at = @At("HEAD"), cancellable = true)
    private void scc$gateSound(SoundInstance sound, CallbackInfo callback) {
        if (!SccSoundGate.allow(sound)) {
            callback.cancel();
        }
    }
}
