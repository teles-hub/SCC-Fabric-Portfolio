package de.scc.calculator.mixin.client;

import de.scc.calculator.client.WirelessPick;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Original {@code SccClientEvents.onPickBlock}: the wireless pick replaces the
 * vanilla pick-block when it sends a request to the network.
 */
@Environment(EnvType.CLIENT)
@Mixin(Minecraft.class)
public abstract class WirelessPickMixin {
    @Inject(method = "pickBlock", at = @At("HEAD"), cancellable = true)
    private void sccWirelessPick(CallbackInfo info) {
        if (WirelessPick.tryPick((Minecraft) (Object) this)) {
            info.cancel();
        }
    }
}
