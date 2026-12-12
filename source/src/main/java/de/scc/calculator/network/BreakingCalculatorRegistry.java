package de.scc.calculator.network;

import de.scc.calculator.platform.registry.PlatformRegistry;
import de.scc.calculator.platform.registry.SccHolder;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;

/**
 * Registration of the six Breaking Calculator tiers, their shared block
 * entity and the menu. Call {@link #init()} from mod initialization and
 * register {@code BreakingCalculatorScreens} on the client.
 */
public final class BreakingCalculatorRegistry {
    public static final EnumMap<SccTier, SccHolder<BreakingCalculatorBlock>> BREAKING = new EnumMap<>(SccTier.class);

    static {
        for (SccTier tier : SccTier.values()) {
            String suffix = tier == SccTier.BASIC ? "" : "_" + tier.id();
            BreakingGrade grade = BreakingGrade.of(tier);
            BREAKING.put(tier, PlatformRegistry.registerBlockWithItem("breaking_calculator" + suffix,
                    () -> new BreakingCalculatorBlock(BreakingCalculatorBlock.deviceProperties(), grade),
                    new Item.Properties()));
        }
    }

    public static final SccHolder<BlockEntityType<BreakingCalculatorBlockEntity>> BREAKING_BE =
            PlatformRegistry.registerBlockEntity("breaking_calculator", BreakingCalculatorBlockEntity::new,
                    BREAKING.values().stream().map(holder -> (Block) holder.get()).toArray(Block[]::new));

    public static final SccHolder<ExtendedScreenHandlerType<BreakingCalculatorMenu, BlockPos>> BREAKING_MENU =
            PlatformRegistry.registerBlockMenu("breaking_calculator", BreakingCalculatorMenu::new);

    private static boolean initialized;

    private BreakingCalculatorRegistry() { }

    public static void init() {
        if (initialized) return;
        initialized = true;
    }

    public static List<SccHolder<? extends Block>> allBlocks() {
        return new ArrayList<>(BREAKING.values());
    }

    public static BreakingCalculatorBlock block(SccTier tier) {
        SccHolder<BreakingCalculatorBlock> holder = BREAKING.get(tier == null ? SccTier.BASIC : tier);
        return holder == null ? null : holder.get();
    }
}
