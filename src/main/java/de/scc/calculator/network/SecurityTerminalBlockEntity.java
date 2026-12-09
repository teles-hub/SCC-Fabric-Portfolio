package de.scc.calculator.network;

import com.mojang.authlib.GameProfile;
import de.scc.calculator.registry.SccBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * Security Terminal. It owns this network's access list: an owner, per-player
 * rights and per-team rights. Every check goes through {@link SecurityTerminalAcl}
 * so the list can later move to the Calculator Controller without changing callers.
 */
public final class SecurityTerminalBlockEntity extends SccNetworkBlockEntity {
    private final SecurityTerminalAcl acl = new SecurityTerminalAcl();

    public SecurityTerminalBlockEntity(BlockPos pos, BlockState state) {
        super(SccBlockEntities.SECURITY_TERMINAL.get(), pos, state);
    }

    @Nullable
    public static SecurityTerminalBlockEntity find(Level level, BlockPos pos, @Nullable net.minecraft.core.Direction side) {
        if (level == null || pos == null) return null;
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity instanceof SecurityTerminalBlockEntity terminal) return terminal;
        if (entity instanceof SccCableBusBlockEntity bus) {
            if (side != null && bus.part(side) instanceof SecurityTerminalBlockEntity terminal) return terminal;
            for (BlockEntity part : bus.parts()) {
                if (part instanceof SecurityTerminalBlockEntity terminal) return terminal;
            }
        }
        return null;
    }

    public SecurityTerminalAcl acl() {
        return acl;
    }

    public boolean may(@Nullable Player player, SecurityTerminalAcl.Right right) {
        return acl.may(player, right);
    }

    public boolean may(@Nullable UUID id, SecurityTerminalAcl.Right right) {
        if (id == null || level == null) return acl.may(id, right);
        String name = "";
        MinecraftServer server = level.getServer();
        if (server != null) {
            var cache = server.getProfileCache();
            if (cache != null) name = cache.get(id).map(GameProfile::getName).orElse("");
        }
        return acl.may(id, name, right, level);
    }

    public boolean mayManage(@Nullable Player player) {
        return acl.mayManage(player);
    }

    public List<SecurityTerminalAcl.Row> rows() {
        return acl.rows(level);
    }

    public void claim(Player player) {
        if (acl.claim(player.getUUID(), player.getGameProfile().getName())) changed();
    }

    public void toggleEnabled() {
        acl.setEnabled(!acl.enabled());
        changed();
    }

    public void removeRow(SecurityTerminalAcl.Row row) {
        acl.removeRow(row);
        changed();
    }

    public void toggleRowRight(SecurityTerminalAcl.Row row, SecurityTerminalAcl.Right right) {
        acl.toggleRowRight(row, right);
        changed();
    }

    /** Adds a player by name, resolving online players first and then the profile cache. */
    public boolean addPlayer(String name, int bits) {
        GameProfile profile = resolve(name);
        if (profile == null) return false;
        acl.addTrusted(profile.getId(), profile.getName(), bits);
        changed();
        return true;
    }

    public void addTeam(String name, int bits) {
        if (name == null || name.isBlank()) return;
        acl.addTeam(name, bits);
        changed();
    }

    @Nullable
    public GameProfile resolve(String name) {
        if (name == null || name.isBlank() || level == null) return null;
        MinecraftServer server = level.getServer();
        if (server == null) return null;
        var online = server.getPlayerList().getPlayerByName(name);
        if (online != null) return online.getGameProfile();
        var cache = server.getProfileCache();
        return cache == null ? null : cache.get(name).orElse(null);
    }

    private void changed() {
        setChanged();
        sync();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("Acl", acl.save());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        acl.load(tag.getCompound("Acl"));
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Nullable
    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
