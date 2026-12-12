package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Custom Processing Calculator: a per-calculator recipe book.
 *
 * <p>The book stores the full original {@link CustomRecipe} value: up to four
 * item outputs, eighteen item inputs (consumed or kept), two fluid inputs and,
 * through substance item keys, chemical inputs. Calculators in front of the
 * same machine share one logical book, exactly like the original: a recipe
 * written on one calculator is mirrored to its peers, and divergent books are
 * merged when a calculator detects a machine or joins a book.</p>
 *
 * <p>Durable format: the NBT layout is unchanged ({@code customRecipes} list
 * with {@code r}/{@code rev} entries), but {@code r} now holds the rich
 * {@link CustomRecipe#encode()} text ({@code outputs|inputs|fluids|...}).
 * Entries written by earlier port builds used a compact
 * {@code inputs FIELD output FIELD count FIELD batch} text; {@link #decodeDurable}
 * recognises it by the absence of {@code |} and converts it on load. The next
 * save rewrites every entry in the rich format, so the migration is one-way
 * but lossless for the fields the compact format had (batch above the
 * original limit of 64 is clamped to 64).</p>
 */
public class CustomProcessingCalculatorBlockEntity extends AdvancedProcessingCalculatorBlockEntity {
    public static final String CATEGORY_PREFIX = "custom/";
    public static final int MAX_SLOTS = 30;
    private static final char FIELD = '\u001e';
    private static final char PART = '\u001f';
    private static final String[] STORAGE_WORDS =
            new String[]{"chest", "barrel", "crate", "shulker", "drawer", "storage"};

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
        for (CustomProcessingCalculatorBlockEntity peer : bookPeers()) peer.mirror(slot, recipe);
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
        setChanged();
        if (!value && level != null && !level.isClientSide) joinBook();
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

    // ---- shared book (original bookPeers/mirror/mergeBooks) ----

    /** True when this calculator defers its book to the other calculators of the machine. */
    public boolean sharesBook() {
        if (ownBook) return false;
        ResourceLocation machine = machineLocation();
        return machine != null && !isPlainStorage(machine);
    }

    @Nullable private ResourceLocation machineLocation() {
        return machineId.isEmpty() ? null : ResourceLocation.tryParse(machineId);
    }

    /** Calculators in front of the same machine that participate in this book. */
    public List<CustomProcessingCalculatorBlockEntity> bookPeers() {
        List<CustomProcessingCalculatorBlockEntity> peers = new ArrayList<>();
        if (level == null || level.isClientSide || !patternModule() || !sharesBook()) return peers;
        SccNetworkView view = network();
        ResourceLocation machine = machineLocation();
        if (view == null || machine == null) return peers;
        for (ProcessingCalculatorBlockEntity candidate : view.processors()) {
            if (candidate == this || !(candidate instanceof CustomProcessingCalculatorBlockEntity peer)) continue;
            if (peer.patternModule() && peer.sharesBook() && machine.toString().equals(peer.machineId())) {
                peers.add(peer);
            }
        }
        return peers;
    }

    private void mirror(int slot, @Nullable CustomRecipe recipe) {
        if (slot < 0 || slot >= slots()) return;
        recipes[slot] = recipe == null ? null : CustomRecipe.decode(recipe.encode());
        revisions[slot]++;
        setChanged();
        sync();
    }

    private boolean bookEmpty() {
        for (CustomRecipe recipe : recipes) if (recipe != null) return false;
        return true;
    }

    private void joinBook() {
        if (!bookEmpty()) {
            mergeBooks();
            return;
        }
        for (CustomProcessingCalculatorBlockEntity peer : bookPeers()) {
            if (peer.bookEmpty()) continue;
            int limit = Math.min(slots(), peer.slots());
            for (int slot = 0; slot < limit; slot++) {
                CustomRecipe recipe = peer.recipes[slot];
                if (recipe != null) mirror(slot, recipe);
            }
            return;
        }
    }

    /**
     * Merges the unique recipes of this book and its peers into every book,
     * keeping the original order. Nothing is merged when the unique recipes do
     * not fit the smallest book, so no recipe is ever dropped.
     */
    private void mergeBooks() {
        List<CustomProcessingCalculatorBlockEntity> books = new ArrayList<>();
        books.add(this);
        books.addAll(bookPeers());
        if (books.size() < 2) return;
        Map<String, CustomRecipe> unique = new LinkedHashMap<>();
        int smallest = Integer.MAX_VALUE;
        for (CustomProcessingCalculatorBlockEntity book : books) {
            smallest = Math.min(smallest, book.slots());
            for (int slot = 0; slot < book.slots(); slot++) {
                CustomRecipe recipe = book.recipes[slot];
                if (recipe != null) unique.putIfAbsent(recipe.encode(), recipe);
            }
        }
        if (unique.isEmpty() || unique.size() > smallest) return;
        List<CustomRecipe> merged = new ArrayList<>(unique.values());
        for (CustomProcessingCalculatorBlockEntity book : books) {
            boolean same = true;
            for (int slot = 0; slot < book.slots(); slot++) {
                CustomRecipe wanted = slot < merged.size() ? merged.get(slot) : null;
                CustomRecipe current = book.recipes[slot];
                if (wanted == null ? current != null : current == null || !wanted.encode().equals(current.encode())) {
                    same = false;
                    break;
                }
            }
            if (same) continue;
            for (int slot = 0; slot < book.slots(); slot++) {
                book.mirror(slot, slot < merged.size() ? merged.get(slot) : null);
            }
        }
    }

    /** Original {@code isPlainStorage}: a book is not shared in front of plain storage. */
    static boolean isPlainStorage(@Nullable ResourceLocation id) {
        if (id == null) return false;
        Block block = BuiltInRegistries.BLOCK.get(id);
        if (block == null) block = Blocks.AIR;
        if (block == Blocks.CHEST || block == Blocks.TRAPPED_CHEST || block == Blocks.BARREL
                || block == Blocks.ENDER_CHEST || block.defaultBlockState().is(BlockTags.SHULKER_BOXES)) {
            return true;
        }
        String path = id.getPath();
        for (String word : STORAGE_WORDS) if (path.contains(word)) return true;
        return false;
    }

    @Override public void detect() {
        String previous = machineId;
        super.detect();
        if (level == null || level.isClientSide || machineId.isEmpty() || !patternModule()) return;
        if (machineId.equals(previous)) return;
        if (!bookEmpty()) {
            mergeBooks();
            return;
        }
        for (CustomProcessingCalculatorBlockEntity peer : bookPeers()) {
            if (peer.bookEmpty()) continue;
            int limit = Math.min(slots(), peer.slots());
            for (int slot = 0; slot < limit; slot++) {
                CustomRecipe recipe = peer.recipes[slot];
                if (recipe != null) mirror(slot, recipe);
            }
            return;
        }
    }

    // ---- durable format and migration ----

    /**
     * Rich recipe text when {@code encoded} contains the {@code |} separators of
     * {@link CustomRecipe#encode()}, otherwise the compact format written by
     * earlier port builds. Both are converted to the rich model.
     */
    @Nullable public static CustomRecipe decodeDurable(@Nullable String encoded) {
        if (encoded == null || encoded.isBlank()) return null;
        return encoded.indexOf('|') >= 0 ? CustomRecipe.decode(encoded) : legacy(encoded);
    }

    @Nullable private static CustomRecipe legacy(String encoded) {
        try {
            String[] fields = encoded.split(String.valueOf(FIELD), -1);
            if (fields.length < 4) return null;
            List<CustomRecipe.In> inputs = new ArrayList<>();
            if (!fields[0].isEmpty()) {
                String[] parts = fields[0].split(String.valueOf(PART), -1);
                for (int index = 0; index + 1 < parts.length; index += 2) {
                    StackKey key = StackKey.decode(parts[index + 1]);
                    int count = Integer.parseInt(parts[index]);
                    if (key == null || count < 1) return null;
                    inputs.add(new CustomRecipe.In(key, Math.min(CustomRecipe.MAX_COUNT, count), true));
                }
            }
            StackKey output = StackKey.decode(fields[1]);
            if (output == null) return null;
            int outputCount = Math.max(1, Math.min(CustomRecipe.MAX_COUNT, Integer.parseInt(fields[2])));
            int batch = Math.max(0, Math.min(CustomRecipe.Options.MAX_BATCH, Integer.parseInt(fields[3])));
            CustomRecipe.Options options = batch == 0 ? CustomRecipe.Options.NONE
                    : new CustomRecipe.Options(List.of(), List.of(), 0, false, 0, 0, 0, 0, 0,
                            batch, 0, 0, "", null);
            CustomRecipe recipe = new CustomRecipe(List.of(new CustomRecipe.Out(output, outputCount)),
                    inputs, List.of(), false, options);
            return recipe.usable() ? recipe : null;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (uuid != null || patternModule()) tag.putUUID("customId", uuid());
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
            if (entry.contains("r")) recipes[slot] = decodeDurable(entry.getString("r"));
            revisions[slot] = entry.getInt("rev");
        }
    }
}
