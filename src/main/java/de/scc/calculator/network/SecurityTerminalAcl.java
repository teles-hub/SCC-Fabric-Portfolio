package de.scc.calculator.network;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Ownership and access list of a Security Terminal.
 *
 * <p>The original stored this data on the network's Calculator Controller and
 * this port keeps the same model: an owner, per-player rights (TAKE, PUT,
 * ORDER, BUILD) and per-team rights resolved through the scoreboard. Because
 * the controller is not part of this slice yet, the terminal itself owns the
 * list; it can be moved to the controller without changing the data model.</p>
 */
public final class SecurityTerminalAcl {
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

        @Nullable
        public static Right of(String id) {
            for (Right right : values()) if (right.id.equalsIgnoreCase(id)) return right;
            return null;
        }
    }

    public record Trusted(UUID id, String name, int bits) { }

    public record TeamTrust(String name, int bits, String members, int count) { }

    public record Row(boolean team, UUID id, String name, int bits, String members, int count) { }

    private boolean enabled = true;
    @Nullable private UUID owner;
    private String ownerName = "";
    private final Map<UUID, Trusted> trusted = new LinkedHashMap<>();
    private final Map<String, Integer> teams = new LinkedHashMap<>();

    public boolean enabled() { return enabled; }
    public void setEnabled(boolean value) { enabled = value; }

    @Nullable public UUID owner() { return owner; }
    public String ownerName() { return ownerName; }

    public boolean claim(UUID id, String name) {
        if (owner != null) return false;
        owner = id;
        ownerName = name == null ? "" : name;
        return true;
    }

    public List<Trusted> trusted() { return List.copyOf(trusted.values()); }

    public List<TeamTrust> teams(Level level) {
        List<TeamTrust> result = new ArrayList<>(teams.size());
        Scoreboard board = level == null ? null : level.getScoreboard();
        for (Map.Entry<String, Integer> entry : teams.entrySet()) {
            PlayerTeam team = board == null ? null : board.getPlayerTeam(entry.getKey());
            if (team == null) {
                result.add(new TeamTrust(entry.getKey(), entry.getValue(), "", -1));
            } else {
                result.add(new TeamTrust(entry.getKey(), entry.getValue(),
                        String.join(", ", team.getPlayers()), team.getPlayers().size()));
            }
        }
        return result;
    }

    public List<Row> rows(Level level) {
        List<Row> rows = new ArrayList<>();
        for (TeamTrust team : teams(level)) {
            rows.add(new Row(true, teamId(team.name()), team.name(), team.bits(), team.members(), team.count()));
        }
        for (Trusted entry : trusted.values()) {
            rows.add(new Row(false, entry.id(),
                    entry.name().isEmpty() ? entry.id().toString() : entry.name(), entry.bits(), "", 0));
        }
        return rows;
    }

    public static UUID teamId(String name) {
        return UUID.nameUUIDFromBytes(("scc-team:" + name).getBytes(StandardCharsets.UTF_8));
    }

    public int effectiveBits(Player player, Level level) {
        if (!enabled || owner == null || owner.equals(player.getUUID())) return Right.ALL;
        int bits = 0;
        Trusted entry = trusted.get(player.getUUID());
        if (entry != null) bits |= entry.bits();
        PlayerTeam team = level == null ? null
                : level.getScoreboard().getPlayersTeam(player.getGameProfile().getName());
        if (team != null) bits |= teams.getOrDefault(team.getName(), 0);
        return bits;
    }

    public boolean may(@Nullable Player player, Right right) {
        if (!enabled) return true;
        if (player == null) return owner == null;
        if (player.hasPermissions(2)) return true;
        if (owner == null || owner.equals(player.getUUID())) return true;
        return (effectiveBits(player, player.level()) & right.bit()) != 0;
    }

    /** Owner check used by offline callers such as network parts. */
    public boolean may(@Nullable UUID id, Right right) {
        return may(id, null, right, null);
    }

    /**
     * Owner/trusted/team check for an offline or partially known player. The
     * optional name and level let team rights apply even when the player is
     * not online, matching the original controller's effective-rights lookup.
     */
    public boolean may(@Nullable UUID id, @Nullable String playerName, Right right, @Nullable Level level) {
        if (!enabled) return true;
        if (owner == null) return true;
        if (id == null) return false;
        if (id.equals(owner)) return true;
        int bits = 0;
        Trusted entry = trusted.get(id);
        if (entry != null) bits |= entry.bits();
        if (level != null && playerName != null && !playerName.isEmpty()) {
            PlayerTeam team = level.getScoreboard().getPlayersTeam(playerName);
            if (team != null) bits |= teams.getOrDefault(team.getName(), 0);
        }
        return (bits & right.bit()) != 0;
    }

    public boolean mayManage(@Nullable Player player) {
        if (player == null) return false;
        return player.hasPermissions(2) || owner == null || owner.equals(player.getUUID());
    }

    public void addTrusted(UUID id, String name, int bits) {
        if (id == null) return;
        if (id.equals(owner)) return;
        Trusted current = trusted.get(id);
        int merged = (current == null ? 0 : current.bits()) | (bits & Right.ALL);
        trusted.put(id, new Trusted(id, name == null ? "" : name, merged));
    }

    public void removeTrusted(UUID id) {
        if (id != null) trusted.remove(id);
    }

    public void setTrustedBits(UUID id, int bits) {
        Trusted current = trusted.get(id);
        if (current == null) return;
        trusted.put(id, new Trusted(id, current.name(), bits & Right.ALL));
    }

    public void toggleTrustedRight(UUID id, Right right) {
        Trusted current = trusted.get(id);
        if (current != null) setTrustedBits(id, current.bits() ^ right.bit());
    }

    public void addTeam(String name, int bits) {
        if (name == null || name.isBlank()) return;
        teams.merge(name, bits & Right.ALL, (left, right) -> left | right);
    }

    public void removeTeam(String name) {
        if (name != null) teams.remove(name);
    }

    public void setTeamBits(String name, int bits) {
        if (teams.containsKey(name)) teams.put(name, bits & Right.ALL);
    }

    public void toggleTeamRight(String name, Right right) {
        Integer current = teams.get(name);
        if (current != null) teams.put(name, current ^ right.bit());
    }

    public void removeRow(Row row) {
        if (row == null) return;
        if (row.team()) removeTeam(row.name());
        else removeTrusted(row.id());
    }

    public void toggleRowRight(Row row, Right right) {
        if (row == null) return;
        if (row.team()) toggleTeamRight(row.name(), right);
        else toggleTrustedRight(row.id(), right);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("enabled", enabled);
        if (owner != null) {
            tag.putUUID("owner", owner);
            tag.putString("ownerName", ownerName);
        }
        ListTag trustedList = new ListTag();
        for (Trusted entry : trusted.values()) {
            CompoundTag item = new CompoundTag();
            item.putUUID("id", entry.id());
            item.putString("name", entry.name());
            item.putInt("bits", entry.bits());
            trustedList.add(item);
        }
        tag.put("trusted", trustedList);
        ListTag teamList = new ListTag();
        for (Map.Entry<String, Integer> entry : teams.entrySet()) {
            CompoundTag item = new CompoundTag();
            item.putString("name", entry.getKey());
            item.putInt("bits", entry.getValue());
            teamList.add(item);
        }
        tag.put("teams", teamList);
        return tag;
    }

    public void load(CompoundTag tag) {
        enabled = !tag.contains("enabled") || tag.getBoolean("enabled");
        owner = tag.hasUUID("owner") ? tag.getUUID("owner") : null;
        ownerName = tag.getString("ownerName");
        trusted.clear();
        ListTag trustedList = tag.getList("trusted", 10);
        for (int i = 0; i < trustedList.size(); i++) {
            CompoundTag item = trustedList.getCompound(i);
            if (!item.hasUUID("id")) continue;
            UUID id = item.getUUID("id");
            trusted.put(id, new Trusted(id, item.getString("name"), item.getInt("bits") & Right.ALL));
        }
        teams.clear();
        ListTag teamList = tag.getList("teams", 10);
        for (int i = 0; i < teamList.size(); i++) {
            CompoundTag item = teamList.getCompound(i);
            String name = item.getString("name");
            if (name.isBlank()) continue;
            teams.put(name, item.getInt("bits") & Right.ALL);
        }
    }
}
