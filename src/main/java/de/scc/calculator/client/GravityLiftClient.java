package de.scc.calculator.client;

import de.scc.calculator.network.GravityLift;
import de.scc.calculator.network.GravityLiftBlock;
import de.scc.calculator.network.GravityLiftBlockEntity;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Client half of the Gravity Lift. It keeps the local ride copy that makes the
 * shaft non-colliding and drives the rider's motion; the server keeps the
 * authoritative copy for power and fall-damage safety.
 */
@Environment(EnvType.CLIENT)
public final class GravityLiftClient {
    @Nullable private static GravityLift.Ride ride;
    private static int rideTicks;
    private static boolean lastJump;
    private static boolean lastSneak;
    private static int cooldown;
    private static boolean installed;

    private GravityLiftClient() { }

    public static void install() {
        if (installed) return;
        installed = true;
        GravityLift.clientPasses = (entity, pos) -> {
            GravityLift.Ride current = ride;
            return current != null && entity == Minecraft.getInstance().player && current.passes(pos, entity.getY());
        };
        GravityLift.localRideRequest = GravityLiftClient::requestLocal;
        ClientTickEvents.END_CLIENT_TICK.register(GravityLiftClient::tick);
    }

    private static void tick(Minecraft client) {
        LocalPlayer player = client.player;
        if (player == null || client.level == null) {
            ride = null;
            return;
        }
        if (cooldown > 0) cooldown--;
        boolean jump = player.input.jumping;
        boolean sneak = player.input.shiftKeyDown;
        boolean jumpPressed = jump && !lastJump;
        boolean sneakPressed = sneak && !lastSneak;
        lastJump = jump;
        lastSneak = sneak;
        if (ride != null) {
            drive(player);
            return;
        }
        if ((jumpPressed || sneakPressed) && cooldown <= 0 && client.screen == null) {
            BlockPos lift = liftFor(player);
            if (lift != null) {
                cooldown = 6;
                requestLocal(client.level, lift, jumpPressed);
            }
        }
    }

    /** Starts the local collision copy after the player clicked a lift block. */
    public static void requestLocal(Level level, BlockPos pos, boolean up) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return;
        GravityLift.Ride computed = GravityLift.computeRide(level, pos, up, player.getY());
        if (computed == null) return;
        ride = computed;
        rideTicks = 0;
    }

    public static boolean riding() {
        return ride != null;
    }

    private static void drive(LocalPlayer player) {
        GravityLift.Ride current = ride;
        if (current == null) return;
        rideTicks++;
        double y = player.getY();
        double dx = current.x() + 0.5D - player.getX();
        double dz = current.z() + 0.5D - player.getZ();
        double remaining = current.up() ? current.targetY() - y : y - current.targetY();
        boolean expired = player.level().getGameTime() > current.until() || rideTicks > 400;
        boolean landed = !current.up() && player.onGround() && remaining < 0.6D && rideTicks > 2;
        if ((!current.up() || remaining > 0.0D) && !landed && !expired && dx * dx + dz * dz <= 6.25D) {
            double speed = Math.min(GravityLift.MAX_SPEED, 0.2D + rideTicks * 0.12D);
            speed = Math.min(speed, 0.12D + Math.max(0.0D, remaining) * 0.45D);
            player.setDeltaMovement(dx * 0.35D, current.up() ? speed : -speed, dz * 0.35D);
            player.resetFallDistance();
            if (rideTicks % 2 == 0) {
                Level level = player.level();
                level.addParticle(ParticleTypes.END_ROD,
                        player.getX() + (level.random.nextDouble() - 0.5D) * 0.8D,
                        y + level.random.nextDouble() * 1.8D,
                        player.getZ() + (level.random.nextDouble() - 0.5D) * 0.8D,
                        0.0D, current.up() ? -0.05D : 0.05D, 0.0D);
            }
        } else {
            Vec3 motion = player.getDeltaMovement();
            if (current.up() && y < current.targetY() && y > current.targetY() - 1.0D) {
                player.setPos(player.getX(), current.targetY(), player.getZ());
            }
            player.setDeltaMovement(motion.x * 0.3D, current.up() ? 0.05D : motion.y, motion.z * 0.3D);
            ride = null;
        }
    }

    @Nullable
    private static BlockPos liftFor(LocalPlayer player) {
        Level level = player.level();
        BlockPos base = BlockPos.containing(player.getX(), player.getY() - 0.05D, player.getZ());
        if (isLift(level, base)) return base;
        double half = player.getBbWidth() / 2.0D - 0.01D;
        for (int corner = 0; corner < 4; corner++) {
            BlockPos candidate = BlockPos.containing(
                    player.getX() + ((corner & 1) == 0 ? -half : half),
                    player.getY() - 0.05D,
                    player.getZ() + ((corner & 2) == 0 ? -half : half));
            if (!candidate.equals(base) && isLift(level, candidate)) return candidate;
        }
        BlockPos cursor = base;
        for (int depth = 0; depth <= 65; depth++) {
            BlockPos current = cursor.below(depth);
            if (level.getBlockEntity(current) instanceof GravityLiftBlockEntity lift) {
                return lift.up() > 0 && current.getY() + lift.up() + 1 > player.getY() ? current : null;
            }
            if (!level.getBlockState(current).getCollisionShape(level, current).isEmpty()) return null;
        }
        return null;
    }

    private static boolean isLift(Level level, BlockPos pos) {
        return level.getBlockState(pos).getBlock() instanceof GravityLiftBlock;
    }
}
