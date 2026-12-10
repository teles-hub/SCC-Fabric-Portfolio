package de.scc.calculator.mixin;

import de.scc.calculator.network.MagnetPickup;
import java.util.UUID;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fabric hook replacing NeoForge's {@code ItemEntityPickupEvent.Pre} for the terminal magnet. */
@Mixin(ItemEntity.class)
public abstract class ItemEntityPickupMixin {

    @Shadow @Nullable private UUID target;

    @Inject(method = "playerTouch(Lnet/minecraft/world/entity/player/Player;)V",
            at = @At("HEAD"), cancellable = true, require = 1)
    private void scc$magnetPickup(Player player, CallbackInfo ci) {
        if (this.target != null && !this.target.equals(player.getUUID())) {
            return;
        }
        if (MagnetPickup.tryPickup(player, (ItemEntity) (Object) this)) {
            ci.cancel();
        }
    }
}
