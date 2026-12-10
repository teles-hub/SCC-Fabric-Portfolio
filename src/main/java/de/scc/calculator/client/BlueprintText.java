package de.scc.calculator.client;

import de.scc.calculator.compat.blueprint.BlueprintMaterials;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parser de listas de materiais em texto livre (coladas da área de transferência
 * ou lidas de .txt/.csv): aceita linhas "nome quantidade", "quantidade x nome",
 * tabelas separadas por tab/;/, com aspas, e cabeçalhos de tabela para localizar
 * a coluna de quantidade.
 *
 * <p>Port fiel de SCC 1.6.5. Apenas APIs vanilla são usadas; a resolução de
 * nomes percorre o registry de itens carregado, então itens de mods instalados
 * também são reconhecidos.</p>
 */
public final class BlueprintText {
    private static final Pattern ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private static final Pattern LEAD = Pattern.compile("^(\\d[\\d,._' ]*)\\s*[x×*]?\\s+(.+)$");
    private static final Pattern LEAD_X = Pattern.compile("^(\\d+)[x×*](.+)$");
    private static final Pattern TRAIL = Pattern.compile("^(.+?)\\s*[x×*:=,;\\t-]?\\s*(\\d[\\d,._']*)$");

    private BlueprintText() {
    }

    public static BlueprintMaterials.Result parse(String text, String fallbackName) {
        BlueprintMaterials.Builder builder = new BlueprintMaterials.Builder();
        BlueprintText.Names names = new BlueprintText.Names();
        int countColumn = -1;

        for (String rawLine : text.split("\\R")) {
            String line = rawLine.strip();
            if (!line.isEmpty() && !line.startsWith("+") && !line.matches("[-=_ ]+")) {
                List<String> cells = cells(line);
                if (cells.size() >= 2) {
                    if (!cells.get(0).equalsIgnoreCase("item") && !cells.get(0).equalsIgnoreCase("name")) {
                        long amount = -1L;
                        String name = cells.get(0);
                        if (countColumn > 0 && countColumn < cells.size()) {
                            amount = number(cells.get(countColumn));
                        } else {
                            long first = number(cells.get(0));
                            long second = number(cells.get(1));
                            if (second >= 0L) {
                                amount = second;
                            } else if (first >= 0L) {
                                amount = first;
                                name = cells.get(1);
                            }
                        }

                        if (amount >= 0L && amount != 0L) {
                            add(builder, names, name, amount, line);
                        }
                    } else {
                        countColumn = indexOf(cells, "missing");
                        if (countColumn < 0) {
                            countColumn = indexOf(cells, "total");
                        }

                        if (countColumn < 0) {
                            countColumn = indexOf(cells, "count");
                        }

                        if (countColumn < 0) {
                            countColumn = indexOf(cells, "amount");
                        }
                    }
                } else {
                    Matcher matcher = LEAD_X.matcher(line);
                    if (!matcher.matches()) {
                        matcher = LEAD.matcher(line);
                    }

                    if (matcher.matches()) {
                        add(builder, names, matcher.group(2), number(matcher.group(1)), line);
                    } else {
                        matcher = TRAIL.matcher(line);
                        if (matcher.matches()) {
                            add(builder, names, matcher.group(1), number(matcher.group(2)), line);
                        } else if (resolveName(names, line) != null) {
                            add(builder, names, line, 1L, line);
                        }
                    }
                }
            }
        }

        return builder.build(fallbackName);
    }

    private static void add(
            BlueprintMaterials.Builder builder, BlueprintText.Names names, String name, long amount, String line) {
        if (amount > 0L) {
            Item item = resolveName(names, name);
            if (item == null) {
                builder.unknown(name.strip());
            } else {
                builder.item(item, amount);
            }
        }
    }

    private static List<String> cells(String line) {
        ArrayList<String> cells = new ArrayList<>();
        if (line.startsWith("|")) {
            for (String cell : line.split("\\|")) {
                String value = cell.strip();
                if (!value.isEmpty()) {
                    cells.add(value);
                }
            }

            return cells;
        } else {
            int separator = line.indexOf(9) >= 0 ? 9 : (line.indexOf(59) >= 0 ? 59 : 44);
            if (line.indexOf(separator) < 0) {
                return cells;
            }

            StringBuilder cell = new StringBuilder();
            boolean quoted = false;

            for (int index = 0; index < line.length(); index++) {
                char current = line.charAt(index);
                if (current == '"') {
                    if (quoted && index + 1 < line.length() && line.charAt(index + 1) == '"') {
                        cell.append('"');
                        index++;
                    } else {
                        quoted = !quoted;
                    }
                } else if (current == separator && !quoted) {
                    cells.add(cell.toString().strip());
                    cell.setLength(0);
                } else {
                    cell.append(current);
                }
            }

            cells.add(cell.toString().strip());
            cells.removeIf(String::isEmpty);
            return cells;
        }
    }

    private static int indexOf(List<String> cells, String value) {
        for (int index = 0; index < cells.size(); index++) {
            if (cells.get(index).equalsIgnoreCase(value)) {
                return index;
            }
        }

        return -1;
    }

    static long number(String text) {
        String value = text.strip();
        int end = 0;

        while (end < value.length()
                && (Character.isDigit(value.charAt(end)) || ",._' ".indexOf(value.charAt(end)) >= 0)) {
            end++;
        }

        String digits = value.substring(0, end).replaceAll("[^0-9]", "");
        if (!digits.isEmpty() && digits.length() <= 12) {
            String rest = value.substring(end).strip();
            return !rest.isEmpty() && !rest.startsWith("(") ? -1L : Long.parseLong(digits);
        } else {
            return -1L;
        }
    }

    @Nullable
    private static Item resolveName(BlueprintText.Names names, String text) {
        String name = text.strip();
        if (name.length() >= 2 && name.startsWith("\"") && name.endsWith("\"")) {
            name = name.substring(1, name.length() - 1).strip();
        }

        if (name.isEmpty()) {
            return null;
        }

        String normalized = name.toLowerCase(Locale.ROOT);
        if (ID.matcher(normalized).matches()) {
            ResourceLocation id = ResourceLocation.tryParse(normalized);
            if (id != null && BuiltInRegistries.ITEM.containsKey(id)) {
                Item item = BuiltInRegistries.ITEM.get(id);
                return item == Items.AIR ? null : item;
            }
        }

        return names.find(normalized);
    }

    private static final class Names {
        private Map<String, Item> byName;
        private Map<String, Item> byPath;

        @Nullable
        Item find(String name) {
            if (this.byName == null) {
                this.build();
            }

            Item item = this.byName.get(name);
            if (item == null) {
                item = this.byPath.get(name.replace(' ', '_'));
            }

            return item;
        }

        private void build() {
            this.byName = new HashMap<>();
            this.byPath = new HashMap<>();

            for (Item item : BuiltInRegistries.ITEM) {
                if (item != Items.AIR) {
                    ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
                    boolean vanilla = "minecraft".equals(id.getNamespace());

                    String description;
                    try {
                        description = item.getDescription().getString().toLowerCase(Locale.ROOT).strip();
                    } catch (Throwable failure) {
                        description = "";
                    }

                    if (!description.isEmpty() && (vanilla || !this.byName.containsKey(description))) {
                        this.byName.put(description, item);
                    }

                    if (vanilla || !this.byPath.containsKey(id.getPath())) {
                        this.byPath.put(id.getPath(), item);
                    }
                }
            }
        }
    }
}
