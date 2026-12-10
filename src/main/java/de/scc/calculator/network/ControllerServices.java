package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.network.payload.ControllerUpgradePayload;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Support services of {@link CalculatorControllerBlockEntity}: NBT
 * persistence, configuration operations and the security bridge.
 *
 * <p>Split out so the block entity itself stays under the project's 500-line
 * limit. It is package-private and only touches controller state through
 * package-private members, mirroring the SCC 1.6.5 controller keys.</p>
 */
final class ControllerServices {
    /** Keys owned by an older build; kept so a downgrade does not lose them. */
    private static final List<String> LEGACY_KEYS = List.of("orders");

    private ControllerServices() { }

    // ---- NBT -----------------------------------------------------------------

    static void save(CalculatorControllerBlockEntity controller, CompoundTag tag,
                     HolderLookup.Provider registries) {
        tag.putInt("energy", (int) Math.min(Integer.MAX_VALUE, controller.energy.stored()));
        tag.putLong("rate", controller.ratePerTick);
        tag.putLong("netfe", controller.netStored);
        tag.putLong("netmax", controller.netCapacity);
        tag.putInt("nodes", controller.nodeCount);
        tag.putBoolean("online", controller.online);
        if (!controller.leadAt.isEmpty()) tag.putString("leadat", controller.leadAt);
        ControllerRegistry.putText(tag, "breakdown", controller.breakdown);
        ControllerRegistry.putText(tag, "upsurvey", controller.upgradeSurvey);
        if (!controller.asleep.isEmpty()) tag.putString("asleep", controller.asleep);
        tag.putLong("fullrate", controller.fullRate);
        if (controller.compressMode != 0) tag.putInt("cmpmode", controller.compressMode);
        if (controller.orderTimeout != 0) tag.putInt("ordertimeout", controller.orderTimeout);
        controller.ledger.save(tag);
        controller.orders.save(tag);
        if (!controller.recipeRules.isEmpty()) {
            ControllerRegistry.putText(tag, "reciperules", controller.recipeRules.encode());
        }
        tag.put("security", controller.security.save());
        if (controller.forClients) return;
        controller.stockWatch.save(tag);
        String imported = controller.recipeRules.importedText();
        if (!imported.isEmpty()) tag.putString("rrimported", imported);
        controller.orderBook.save(tag);
        for (String key : LEGACY_KEYS) {
            if (controller.retained.contains(key)) tag.put(key, controller.retained.get(key).copy());
        }
    }

    static void load(CalculatorControllerBlockEntity controller, CompoundTag tag,
                     HolderLookup.Provider registries) {
        controller.energy = controller.newBuffer(tag.getInt("energy"));
        controller.energyStorage = new de.scc.calculator.platform.storage.SccEnergyTransferStorage(controller.energy);
        controller.ratePerTick = tag.getLong("rate");
        controller.netStored = tag.getLong("netfe");
        controller.netCapacity = tag.getLong("netmax");
        controller.nodeCount = tag.getInt("nodes");
        controller.online = !tag.contains("online") || tag.getBoolean("online");
        controller.leadAt = tag.getString("leadat");
        controller.breakdown = ControllerRegistry.getText(tag, "breakdown");
        controller.upgradeSurvey = ControllerRegistry.getText(tag, "upsurvey");
        controller.asleep = tag.getString("asleep");
        controller.fullRate = tag.contains("fullrate") ? tag.getLong("fullrate") : controller.ratePerTick;
        controller.compressMode = Math.max(0, Math.min(3, tag.getInt("cmpmode")));
        controller.orderTimeout = ControllerRegistry.clampOrderTimeout(tag.getInt("ordertimeout"));
        controller.ledger.load(tag);
        controller.orders.load(tag);
        controller.stockWatch.load(tag);
        controller.recipeRules.loadFrom(RecipeRules.decode(ControllerRegistry.getText(tag, "reciperules")));
        if (tag.contains("rrimported")) controller.recipeRules.readImported(tag.getString("rrimported"));
        controller.orderBook.load(tag);
        if (tag.contains("security")) controller.security.load(tag.getCompound("security"));
        else migrateLegacySecurity(controller.security, tag);
        if (tag.contains("pw_use")) controller.powerView = PowerLedger.View.read(tag);
        for (String existing : new ArrayList<>(controller.retained.getAllKeys())) {
            controller.retained.remove(existing);
        }
        for (String key : LEGACY_KEYS) {
            if (tag.contains(key)) controller.retained.put(key, tag.get(key).copy());
        }
    }

    /** Reads the SCC 1.6.5 controller keys when no ACL sub-tag exists yet. */
    private static void migrateLegacySecurity(SecurityTerminalAcl security, CompoundTag tag) {
        if (!tag.hasUUID("owner") && tag.getList("trusted", Tag.TAG_COMPOUND).isEmpty()) return;
        CompoundTag acl = new CompoundTag();
        acl.putBoolean("enabled", true);
        if (tag.hasUUID("owner")) {
            acl.putUUID("owner", tag.getUUID("owner"));
            acl.putString("ownerName", tag.getString("ownerName"));
        }
        acl.put("trusted", tag.getList("trusted", Tag.TAG_COMPOUND).copy());
        security.load(acl);
    }

    static CompoundTag copySettings(CalculatorControllerBlockEntity controller,
                                    HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        save(controller, tag, registries);
        tag.remove("security");
        tag.remove("orderlists");
        tag.remove("orderlistnext");
        tag.remove("stockwatch");
        tag.remove("rrimported");
        for (String key : LEGACY_KEYS) tag.remove(key);
        return tag;
    }

    static void pasteSettings(CalculatorControllerBlockEntity controller, CompoundTag tag,
                              HolderLookup.Provider registries) {
        if (tag == null) return;
        CompoundTag acl = controller.security.save();
        load(controller, tag, registries);
        controller.security.load(acl);
        controller.setChanged();
    }

    // ---- Configuration operations -------------------------------------------

    @Nullable
    static String applyConfig(CalculatorControllerBlockEntity controller, String operation) {
        if (operation == null || operation.isEmpty()) return "invalid";
        if (operation.startsWith("rule:")) return applyRule(controller, operation.substring(5));
        if (operation.startsWith("power:")) { applyPower(controller, operation.substring(6)); return null; }
        if (operation.startsWith("compress:")) { applyCompress(controller, operation.substring(9)); return null; }
        if (operation.startsWith("timeout:")) { applyOrderTimeout(controller, operation.substring(8)); return null; }
        if (operation.startsWith("recipe:")) return applyRecipeRule(controller, operation.substring(7), "");
        if (operation.startsWith("upgrade:")) return applyUpgrade(controller, operation.substring(8));
        return "invalid";
    }

    @Nullable
    static String applyRule(CalculatorControllerBlockEntity controller, String encoded) {
        String error = ControllerRegistry.hooks().applyRule(controller, encoded);
        publishRules(controller);
        return error;
    }

    static void rulePlanned(CalculatorControllerBlockEntity controller, String encoded) {
        if (controller.getLevel() == null) return;
        ControllerRegistry.hooks().rulePlanned(controller, encoded, controller.getLevel().getGameTime());
        publishRules(controller);
    }

    @Nullable
    static String applyRecipeRule(CalculatorControllerBlockEntity controller, String key, String playerName) {
        String error = ControllerRegistry.hooks().applyRecipeRule(controller, key, playerName);
        if (error == null) {
            controller.setChanged();
            controller.sync();
        }
        return error;
    }

    static int importRecipeRules(CalculatorControllerBlockEntity controller, UUID player,
                                 String data, String by) {
        int imported = ControllerRegistry.hooks().importRecipeRules(controller, player, data, by);
        if (imported >= 0) {
            controller.setChanged();
            if (imported > 0) controller.sync();
        }
        return imported;
    }

    static void applyPower(CalculatorControllerBlockEntity controller, String operation) {
        if (operation == null) return;
        switch (operation) {
            case "on" -> controller.ledger.setEnabled(true);
            case "off" -> controller.ledger.setEnabled(false);
            case "reset" -> controller.ledger.resetOrder();
            default -> {
                if (operation.startsWith("up:")) controller.ledger.move(operation.substring(3), -1);
                else if (operation.startsWith("down:")) controller.ledger.move(operation.substring(5), 1);
            }
        }
        controller.setChanged();
        controller.network().setShed(controller.ledger.shed());
        controller.sentLedger = "";
        controller.publish();
    }

    static void applyCompress(CalculatorControllerBlockEntity controller, String raw) {
        int mode;
        try { mode = Integer.parseInt(raw.trim()); } catch (NumberFormatException ignored) { return; }
        if (mode < 0 || mode > 3 || mode == controller.compressMode) return;
        controller.compressMode = mode;
        controller.setChanged();
        SccLog.info("compress", "network at " + controller.getBlockPos().toShortString()
                + ": auto-compress mode " + mode);
        controller.sync();
    }

    static void applyOrderTimeout(CalculatorControllerBlockEntity controller, String raw) {
        int seconds;
        try { seconds = ControllerRegistry.clampOrderTimeout(Integer.parseInt(raw.trim())); }
        catch (NumberFormatException ignored) { return; }
        if (seconds == controller.orderTimeout) return;
        controller.orderTimeout = seconds;
        controller.setChanged();
        SccLog.info("job", "network at " + controller.getBlockPos().toShortString()
                + ": orders give up after " + seconds + " s");
        controller.sync();
    }

    @Nullable
    private static String applyUpgrade(CalculatorControllerBlockEntity controller, String request) {
        if (request.isEmpty() || request.equals("stop")) { controller.stopUpgrade(); return null; }
        if (request.startsWith("?")) return null; // preview is read through the upgrade panel
        if (!request.startsWith("!")) return "invalid";
        String[] parts = request.substring(1).split(";", -1);
        SccTier target = SccTier.byId(parts[0]);
        if (target == null) return "invalid";
        long[] budget = parts.length > 1 && !parts[1].isEmpty()
                ? ControllerUpgradePayload.parseBudget(parts[1]) : null;
        int blocks = controller.startUpgrade(target, budget, parts.length > 2 ? parts[2] : null, null);
        return blocks <= 0 ? "nothing" : null;
    }

    private static void publishRules(CalculatorControllerBlockEntity controller) {
        controller.setChanged();
        controller.sync();
    }

    // ---- Security ------------------------------------------------------------

    static void setOwner(CalculatorControllerBlockEntity controller, @Nullable UUID id, String name) {
        if (id != null) controller.security.claim(id, name);
        controller.setChanged();
    }

    static boolean may(CalculatorControllerBlockEntity controller, @Nullable Player player,
                       SecurityTerminalAcl.Right right) {
        return !ControllerRegistry.securityEnabled() || controller.security.may(player, right);
    }

    static boolean may(CalculatorControllerBlockEntity controller, @Nullable UUID id,
                       @Nullable String name, SecurityTerminalAcl.Right right) {
        return !ControllerRegistry.securityEnabled()
                || controller.security.may(id, name, right, controller.getLevel());
    }

    static boolean mayManage(CalculatorControllerBlockEntity controller, @Nullable Player player) {
        return !ControllerRegistry.securityEnabled() || controller.security.mayManage(player);
    }

    static void trust(CalculatorControllerBlockEntity controller, UUID id, String name, int bits) {
        controller.security.addTrusted(id, name, bits);
        controller.setChanged();
        controller.sync();
    }

    static void untrust(CalculatorControllerBlockEntity controller, UUID id) {
        controller.security.removeTrusted(id);
        controller.setChanged();
        controller.sync();
    }
}
