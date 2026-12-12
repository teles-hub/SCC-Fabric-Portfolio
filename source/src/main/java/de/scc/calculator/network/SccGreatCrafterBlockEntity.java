package de.scc.calculator.network;

import de.scc.calculator.registry.SccBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Great Crafter core entity. Extends the normal Calculation Crafter machine so
 * the durable scheduler keeps using the same ledger and processor; formation
 * only changes the advertised capacity.
 */
public final class SccGreatCrafterBlockEntity extends SccCalculationCrafterBlockEntity {
    private boolean complete;
    private int missingDecks;
    private int missingPillars;
    private boolean blocked;
    @Nullable private BlockPos firstMissing;
    private boolean firstPillar;
    private transient boolean firstTick = true;

    public SccGreatCrafterBlockEntity(BlockPos pos, BlockState state) {
        super(SccBlockEntities.GREAT_CRAFTER.get(), pos, state);
    }

    public int size() {
        return getBlockState().getBlock() instanceof SccGreatCrafterBlock great ? great.multiblockSize() : 3;
    }

    @Override public SccTier tier() {
        return getBlockState().getBlock() instanceof SccGreatCrafterBlock great ? great.tier() : SccTier.BASIC;
    }

    public int units() { return SccMultiblock.units(size()); }

    public boolean complete() { return complete; }
    public int missingDecks() { return missingDecks; }
    public int missingPillars() { return missingPillars; }
    public boolean blocked() { return blocked; }
    @Nullable public BlockPos firstMissing() { return firstMissing; }
    public boolean firstPillar() { return firstPillar; }

    public int unitCapacity() { return Math.max(1, tier().parallelJobs); }
    public int fullCapacity() { return unitCapacity() * units(); }

    @Override public int capacity() {
        return complete ? fullCapacity() : 0;
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, SccGreatCrafterBlockEntity crafter) {
        if ((level.getGameTime() + pos.asLong()) % 10L == 0L || crafter.firstTick) {
            crafter.firstTick = false;
            crafter.look(level, pos, state);
        }
        SccCalculationCrafterBlockEntity.serverTick(level, pos, state, crafter);
    }

    private void look(Level level, BlockPos pos, BlockState state) {
        if (!(state.getBlock() instanceof SccGreatCrafterBlock core)) return;
        SccMultiblock.Survey survey = SccMultiblock.survey(level, pos, core);
        if (survey == null) return;

        boolean formed = survey.complete();
        boolean changed = formed != complete
                || survey.decks() != missingDecks
                || survey.pillars() != missingPillars
                || survey.blocked() != blocked
                || !Objects.equals(survey.first(), firstMissing);
        boolean formationChanged = formed != complete;
        complete = formed;
        missingDecks = survey.decks();
        missingPillars = survey.pillars();
        blocked = survey.blocked();
        firstMissing = survey.first();
        firstPillar = survey.firstPillar();

        boolean stateFormed = state.hasProperty(SccMultiblock.FORMED) && state.getValue(SccMultiblock.FORMED);
        if (formationChanged || formed != stateFormed) {
            SccMultiblock.applyFormed(level, pos, core, formed);
            SccNetworkCache.invalidate(level);
            if (formationChanged) {
                level.playSound(null, pos,
                        formed ? SoundEvents.BEACON_ACTIVATE : SoundEvents.BEACON_DEACTIVATE,
                        SoundSource.BLOCKS, 0.8F, 1.3F);
            }
        } else if (formed && level.getGameTime() % 40L == 0L) {
            SccMultiblock.applyFormed(level, pos, core, true);
        }
        if (changed) setChanged();
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putBoolean("gcComplete", complete);
        tag.putInt("gcDecks", missingDecks);
        tag.putInt("gcPillars", missingPillars);
        tag.putBoolean("gcBlocked", blocked);
        if (firstMissing != null) {
            tag.putLong("gcFirst", firstMissing.asLong());
            tag.putBoolean("gcFirstPillar", firstPillar);
        }
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        complete = tag.getBoolean("gcComplete");
        missingDecks = tag.getInt("gcDecks");
        missingPillars = tag.getInt("gcPillars");
        blocked = tag.getBoolean("gcBlocked");
        firstMissing = tag.contains("gcFirst") ? BlockPos.of(tag.getLong("gcFirst")) : null;
        firstPillar = tag.getBoolean("gcFirstPillar");
    }
}
