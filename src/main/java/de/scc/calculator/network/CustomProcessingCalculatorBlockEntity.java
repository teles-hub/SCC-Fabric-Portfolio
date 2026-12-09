package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Custom Processing Calculator: a per-calculator recipe book.
 *
 * <p>The original book stored thirty {@code CustomRecipe} entries with
 * revisions and could be shared between calculators facing the same machine.
 * This port keeps the durable book and its identity, and bounds each recipe to
 * the plain processing shape the generic machine runner can execute: a
 * multiset of input keys producing one output stack. Complex fluid/chemical
 * recipes from the original are not representable here.</p>
 */
public class CustomProcessingCalculatorBlockEntity extends AdvancedProcessingCalculatorBlockEntity {
    public static final String CATEGORY_PREFIX = "custom/";
    public static final int MAX_SLOTS = 30;
    private static final char FIELD = '\u001e';
    private static final char PART = '\u001f';

    private final CustomRecipe[] recipes = new CustomRecipe[MAX_SLOTS];
    private final int[] revisions = new int[MAX_SLOTS];
    private UUID uuid;
    private boolean ownBook;
    private boolean alsoJei;

    public CustomProcessingCalculatorBlockEntity(BlockPos pos, BlockState state) {
        this(ProcessingCalculatorRegistry.CUSTOM_BE.get(), pos, state);
    }

    protected CustomProcessingCalculatorBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    public static int slotsFor(SccTier tier) {
        SccTier value = tier == null ? SccTier.BASIC : tier;
        return value == SccTier.SINGULARITY ? MAX_SLOTS : 3 * (value.ordinal() + 1);
    }

    public int slots() {
        return Math.min(MAX_SLOTS, slotsFor(tierFromBlock()));
    }

    public UUID uuid() {
        if (uuid == null) {
            uuid = UUID.randomUUID();
            setChanged();
        }
        return uuid;
    }

    public ResourceLocation customCategory() {
        return ResourceLocation.fromNamespaceAndPath("scc", CATEGORY_PREFIX + uuid());
    }

    @Nullable public CustomRecipe recipe(int slot) {
        return slot >= 0 && slot < MAX_SLOTS ? recipes[slot] : null;
    }

    public String recipeId(int slot) {
        int revision = slot >= 0 && slot < MAX_SLOTS ? revisions[slot] : 0;
        return "scc:custom/" + uuid() + "/" + slot + "/" + revision;
    }

    public boolean setRecipe(int slot, @Nullable CustomRecipe recipe) {
        if (slot < 0 || slot >= slots()) return false;
        recipes[slot] = recipe;
        revisions[slot]++;
        setChanged();
        sync();
        return true;
    }

    @Nullable public CustomRecipe byId(String id) {
        if (id == null || id.isBlank()) return null;
        for (int slot = 0; slot < slots(); slot++) {
            if (recipes[slot] != null && recipeId(slot).equals(id)) return recipes[slot];
        }
        return null;
    }

    public List<CustomRecipe> usableRecipes() {
        List<CustomRecipe> usable = new ArrayList<>();
        for (int slot = 0; slot < slots(); slot++) {
            CustomRecipe recipe = recipes[slot];
            if (recipe != null && recipe.usable()) usable.add(recipe);
        }
        return usable;
    }

    public boolean ownBook() { return ownBook; }

    public void setOwnBook(boolean value) {
        if (ownBook == value) return;
        ownBook = value;
        sync();
    }

    public boolean alsoJei() { return alsoJei; }

    public void setAlsoJei(boolean value) {
        if (alsoJei == value) return;
        alsoJei = value;
        sync();
    }

    /** True when only custom recipes should be accepted for this calculator. */
    public boolean customOnly() {
        // Like the original: the pattern module is what makes the book effective,
        // so without it the calculator is never in custom-only mode.
        return !alsoJei && patternModule() && !usableRecipes().isEmpty();
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (uuid != null) tag.putUUID("customId", uuid);
        ListTag list = new ListTag();
        for (int slot = 0; slot < MAX_SLOTS; slot++) {
            CompoundTag entry = new CompoundTag();
            if (recipes[slot] != null) entry.putString("r", recipes[slot].encode());
            if (revisions[slot] != 0) entry.putInt("rev", revisions[slot]);
            list.add(entry);
        }
        tag.put("customRecipes", list);
        if (ownBook) tag.putBoolean("ownBook", true);
        if (alsoJei) tag.putBoolean("alsoJei", true);
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        uuid = tag.hasUUID("customId") ? tag.getUUID("customId") : null;
        ownBook = tag.getBoolean("ownBook");
        alsoJei = tag.getBoolean("alsoJei");
        ListTag list = tag.getList("customRecipes", 10);
        for (int slot = 0; slot < MAX_SLOTS; slot++) {
            recipes[slot] = null;
            revisions[slot] = 0;
            if (slot >= list.size()) continue;
            CompoundTag entry = list.getCompound(slot);
            if (entry.contains("r")) recipes[slot] = CustomRecipe.decode(entry.getString("r"));
            revisions[slot] = entry.getInt("rev");
        }
    }

    /**
     * Durable custom recipe value. Inputs are consumed once per run; the output
     * count is the stack produced by one run.
     */
    public record CustomRecipe(List<Entry> inputs, StackKey output, int outputCount, int batch) {
        public record Entry(StackKey key, int count) {
            public Entry {
                if (key == null || count < 1 || count > 64) throw new IllegalArgumentException("Invalid custom input");
            }
        }

        public CustomRecipe {
            inputs = inputs == null ? List.of() : List.copyOf(inputs);
            outputCount = Math.max(1, Math.min(64, outputCount));
            batch = Math.max(0, Math.min(ProcessingCalculatorBlockEntity.MAX_BATCH, batch));
            if (output == null || inputs.isEmpty()) throw new IllegalArgumentException("Invalid custom recipe");
        }

        public boolean usable() {
            return output != null && !inputs.isEmpty();
        }

        public String encode() {
            StringBuilder encoded = new StringBuilder(96);
            for (int index = 0; index < inputs.size(); index++) {
                Entry entry = inputs.get(index);
                if (index > 0) encoded.append(PART);
                encoded.append(entry.count()).append(PART).append(entry.key().encode());
            }
            encoded.append(FIELD).append(output.encode()).append(FIELD)
                    .append(outputCount).append(FIELD).append(batch);
            return encoded.toString();
        }

        @Nullable public static CustomRecipe decode(@Nullable String encoded) {
            if (encoded == null || encoded.isBlank()) return null;
            try {
                String[] fields = encoded.split(String.valueOf(FIELD), -1);
                if (fields.length < 4) return null;
                List<Entry> inputs = new ArrayList<>();
                if (!fields[0].isEmpty()) {
                    String[] parts = fields[0].split(String.valueOf(PART), -1);
                    for (int index = 0; index + 1 < parts.length; index += 2) {
                        StackKey key = StackKey.decode(parts[index + 1]);
                        if (key == null) return null;
                        inputs.add(new Entry(key, Integer.parseInt(parts[index])));
                    }
                }
                StackKey output = StackKey.decode(fields[1]);
                if (output == null) return null;
                return new CustomRecipe(inputs, output, Integer.parseInt(fields[2]), Integer.parseInt(fields[3]));
            } catch (RuntimeException invalid) {
                return null;
            }
        }
    }
}
