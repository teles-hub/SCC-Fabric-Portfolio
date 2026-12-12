package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.network.SccTier;
import de.scc.calculator.network.ProcessingCalculatorRegistry;
import net.minecraft.ChatFormatting;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Tells players, once, that their legacy calculators were converted. The
 * original relied on NeoForge server events; the Fabric port calls
 * {@link #tick(MinecraftServer)} from the server tick and {@link #clear()} on
 * server stop.
 */
public final class LegacyNotice extends SavedData {
    private static final String NAME = "scc_legacy_notice";
    private static final int SETTLE_TICKS = 100;

    private int converted;
    private final Set<UUID> told = new HashSet<>();
    private long lastChange = Long.MIN_VALUE;

    @Nullable private static LegacyNotice cached;
    private static boolean absent;

    private LegacyNotice() { }

    private static SavedData.Factory<LegacyNotice> factory() {
        return new SavedData.Factory<>(LegacyNotice::new, LegacyNotice::load, DataFixTypes.LEVEL);
    }

    public static void count(@Nullable Level level, int amount) {
        if (level == null || level.isClientSide || amount <= 0) return;
        MinecraftServer server = level.getServer();
        if (server == null) return;
        LegacyNotice notice = server.overworld().getDataStorage().computeIfAbsent(factory(), NAME);
        cached = notice;
        absent = false;
        notice.converted += amount;
        notice.lastChange = server.getTickCount();
        notice.setDirty();
    }

    public static void tick(MinecraftServer server) {
        if (server == null || server.getTickCount() % 20 != 0) return;
        LegacyNotice notice = cached;
        if (notice == null) {
            if (absent) return;
            notice = server.overworld().getDataStorage().get(factory(), NAME);
            if (notice == null) {
                absent = true;
                return;
            }
            cached = notice;
        }
        if (notice.converted <= 0) return;
        if (server.getTickCount() - notice.lastChange < SETTLE_TICKS) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.tickCount >= 100 && notice.told.add(player.getUUID())) {
                notice.setDirty();
                tell(player, notice.converted);
                SccLog.info("migrate", "told " + player.getScoreboardName() + " about "
                        + notice.converted + " converted calculator(s)");
            }
        }
    }

    public static void clear() {
        cached = null;
        absent = false;
    }

    static void tell(ServerPlayer player, int amount) {
        MutableComponent guide = Component.translatable("scc.legacy.notice.guide")
                .withStyle(Style.EMPTY
                        .withColor(ChatFormatting.AQUA)
                        .withUnderlined(true)
                        .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,
                                "/scc guide processing modules"))
                        .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                                Component.translatable("scc.legacy.notice.guide.tip"))));
        MutableComponent message = Component.translatable("scc.legacy.notice.head")
                .withStyle(ChatFormatting.GOLD)
                .append(" ")
                .append(Component.translatable(amount == 1 ? "scc.legacy.notice.one" : "scc.legacy.notice.many",
                        amount).withStyle(ChatFormatting.YELLOW))
                .append(" ")
                .append(guide);
        player.sendSystemMessage(message);
        ItemStack icon = new ItemStack(ProcessingCalculatorRegistry.PROCESSING.get(SccTier.BASIC).get());
        SccNotices.say(player, icon, Component.translatable("scc.legacy.notice.toast", amount), true);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("converted", converted);
        ListTag list = new ListTag();
        for (UUID id : told) list.add(StringTag.valueOf(id.toString()));
        tag.put("told", list);
        return tag;
    }

    private static LegacyNotice load(CompoundTag tag, HolderLookup.Provider registries) {
        LegacyNotice notice = new LegacyNotice();
        notice.converted = tag.getInt("converted");
        for (Tag entry : tag.getList("told", Tag.TAG_STRING)) {
            try {
                notice.told.add(UUID.fromString(entry.getAsString()));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return notice;
    }
}
