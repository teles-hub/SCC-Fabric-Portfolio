package de.scc.calculator.network;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Network rights facade over the ported {@link SecurityTerminalAcl}.
 *
 * <p>Reconstructs SCC 1.7.1 {@code SccSecurity} on top of the ACL that already
 * lives on the Security Terminal: {@code may/mayId/mayManage/check/checkBreak/
 * mayJoin}, the reach check, and the parse/show helpers. FTB team lookups stay
 * with the ACL's scoreboard-team path.</p>
 */
public final class SccSecurity {
    private static final double REACH = 12.0;

    private SccSecurity() { }

    public enum Right {
        TAKE("take", 1), PUT("put", 2), ORDER("order", 4), BUILD("build", 8);

        public static final int ALL = 15;
        private final String id;
        private final int bit;

        Right(String id, int bit) {
            this.id = id;
            this.bit = bit;
        }

        public String id() { return id; }
        public int bit() { return bit; }

        public SecurityTerminalAcl.Right acl() {
            SecurityTerminalAcl.Right converted = SecurityTerminalAcl.Right.of(id);
            return converted == null ? SecurityTerminalAcl.Right.TAKE : converted;
        }

        @Nullable
        public static Right of(String id) {
            for (Right right : values()) if (right.id.equalsIgnoreCase(id)) return right;
            return null;
        }
    }

    public record Trusted(UUID id, String name, int bits) { }

    public record TeamTrust(UUID id, String name, int bits, String members, int count) { }

    @Nullable
    private static CalculatorControllerBlockEntity controllerOf(@Nullable SccNetworkView view) {
        List<CalculatorControllerBlockEntity> controllers = ControllerRegistry.controllers(view);
        return controllers.isEmpty() ? null : controllers.get(0);
    }

    public static boolean may(@Nullable Player player, @Nullable SccNetworkView view, Right right) {
        if (player == null || view == null) return true;
        if (!ControllerRegistry.securityEnabled()) return true;
        if (player.hasPermissions(2)) return true;
        CalculatorControllerBlockEntity controller = controllerOf(view);
        return controller == null || controller.may(player, right.acl());
    }

    public static boolean mayId(@Nullable UUID player, @Nullable SccNetworkView view, Right right) {
        if (view == null) return true;
        if (!ControllerRegistry.securityEnabled()) return true;
        CalculatorControllerBlockEntity controller = controllerOf(view);
        if (controller == null) return true;
        if (player == null) return false;
        // The ACL resolves team rights by player name; an online player's name
        // comes from the server list. Offline callers still get trusted-by-UUID rights.
        String name = null;
        if (controller.getLevel() instanceof ServerLevel server) {
            ServerPlayer online = server.getServer().getPlayerList().getPlayer(player);
            if (online != null) name = online.getGameProfile().getName();
        }
        return controller.may(player, name, right.acl());
    }

    public static boolean mayManage(@Nullable Player player, @Nullable CalculatorControllerBlockEntity controller) {
        if (player == null) return false;
        if (player.hasPermissions(2)) return true;
        if (controller == null) return false;
        return controller.mayManage(player);
    }

    public static boolean check(@Nullable Player player, @Nullable SccNetworkView view, Right right) {
        if (may(player, view, right)) return true;
        if (player != null) {
            SccNotices.say(player, Component.translatable("scc.msg.security.denied",
                    Component.translatable("scc.right." + right.id())));
        }
        return false;
    }

    public static boolean checkBreak(@Nullable Player player, SccNetworkBlockEntity entity) {
        if (player == null) return true;
        if (!ControllerRegistry.securityEnabled()) return true;
        if (entity instanceof CalculatorControllerBlockEntity controller) {
            if (mayManage(player, controller)) return true;
            SccNotices.say(player, Component.translatable("scc.msg.security.controller"));
            return false;
        }
        return check(player, networkOf(entity), Right.BUILD);
    }

    @Nullable
    private static SccNetworkView networkOf(SccNetworkBlockEntity entity) {
        Level level = entity.getLevel();
        return level == null ? null : SccNetworkCache.view(level, entity.getBlockPos());
    }

    public static boolean mayJoin(@Nullable Player player, @Nullable SccNetworkView view, BlockPos pos) {
        if (player == null || view == null) return true;
        if (!ControllerRegistry.securityEnabled()) return true;
        if (player.hasPermissions(2)) return true;
        for (CalculatorControllerBlockEntity controller : ControllerRegistry.controllers(view)) {
            if (controller.getBlockPos().equals(pos)) continue;
            if (!controller.may(player, Right.BUILD.acl())) return false;
        }
        return true;
    }

    public static boolean inReach(@Nullable ServerPlayer player, @Nullable BlockPos pos) {
        if (player == null || pos == null) return false;
        return player.level().isLoaded(pos) && player.blockPosition().distSqr(pos) <= REACH * REACH;
    }

    public static int parse(@Nullable String encoded) {
        if (encoded == null || encoded.isBlank()) return Right.ALL;
        int bits = 0;
        for (String part : encoded.split("[,;+ ]")) {
            Right right = Right.of(part.trim());
            if (right != null) bits |= right.bit();
        }
        return bits == 0 ? Right.ALL : bits;
    }

    public static String show(int bits) {
        if (bits == Right.ALL) return "all";
        StringBuilder result = new StringBuilder();
        for (Right right : Right.values()) {
            if ((bits & right.bit()) == 0) continue;
            if (result.length() > 0) result.append(',');
            result.append(right.id());
        }
        return result.length() == 0 ? "none" : result.toString();
    }

    public static List<Trusted> trusted(CalculatorControllerBlockEntity controller) {
        List<Trusted> result = new ArrayList<>();
        for (SecurityTerminalAcl.Trusted entry : controller.security().trusted()) {
            result.add(new Trusted(entry.id(), entry.name(), entry.bits()));
        }
        return result;
    }

    public static List<TeamTrust> teams(CalculatorControllerBlockEntity controller, Level level) {
        List<TeamTrust> result = new ArrayList<>();
        for (SecurityTerminalAcl.TeamTrust team : controller.security().teams(level)) {
            result.add(new TeamTrust(SecurityTerminalAcl.teamId(team.name()), team.name(),
                    team.bits(), team.members(), team.count()));
        }
        return result;
    }
}
