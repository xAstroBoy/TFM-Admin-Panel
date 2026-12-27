package tfmadminpanel;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import org.jspecify.annotations.Nullable;
import tfmadminpanel.ItemBinds.Bind;
import tfmadminpanel.compat.LoaderPlatform;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** The item binds saved on this computer, in config/tfmadminpanel/item_binds.json. */
final class BindStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /** Binds of every item of a type, or only of those with a name. */
    static final class Entry {
        String item = "";
        @Nullable String name;
        /** Empty if binds that would otherwise apply were removed. */
        List<Bind> binds = new ArrayList<>();

        /** Saved since binds could be for one item. Name and type entries without this are converted. */
        boolean chosen;
        /** Moved to one item. Ignored, but left in the file in case the item loses its id. */
        boolean converted;

        boolean isFor(String item, @Nullable String name) {
            return this.item.equals(item) && Objects.equals(this.name, name);
        }
    }

    private static @Nullable List<Entry> entries;

    private BindStore() {
    }

    private static Path file() {
        return LoaderPlatform.configDir().resolve(TfmAdminPanel.MODID).resolve("item_binds.json");
    }

    /** The binds saved for exactly this item and name, or null if there's no entry. */
    static @Nullable List<Bind> get(String item, @Nullable String name) {
        for (Entry entry : entries()) if (!entry.converted && entry.isFor(item, name)) return entry.binds;
        return null;
    }

    /** Sets the binds of an item and name; null removes the entry. Needs {@link #save} afterwards. */
    static void put(String item, @Nullable String name, @Nullable List<Bind> binds) {
        List<Entry> all = entries();
        all.removeIf(entry -> !entry.converted && entry.isFor(item, name));
        if (binds == null) return;
        Entry entry = new Entry();
        entry.item = item;
        entry.name = name;
        entry.chosen = true;
        for (Bind bind : binds) entry.binds.add(bind.copy());
        all.add(entry);
    }

    /** The entry for exactly this item and name, if it's from before binds could be for one item. */
    static @Nullable Entry old(String item, @Nullable String name) {
        for (Entry entry : entries()) {
            if (!entry.chosen && !entry.converted && !entry.binds.isEmpty() && entry.isFor(item, name)) return entry;
        }
        return null;
    }

    static List<Entry> snapshot() {
        return new ArrayList<>(entries());
    }

    static void restore(List<Entry> snapshot) {
        entries = new ArrayList<>(snapshot);
    }

    private static List<Entry> entries() {
        if (entries != null) return entries;
        List<Entry> loaded = new ArrayList<>();
        Path path = file();
        if (Files.isRegularFile(path)) {
            try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                List<Entry> saved = GSON.fromJson(reader, new TypeToken<ArrayList<Entry>>() {
                }.getType());
                if (saved != null) {
                    for (Entry entry : saved) {
                        if (entry == null || entry.item == null || entry.binds == null) continue;
                        // Through a tag and back, which checks every value.
                        entry.binds.removeIf(bind -> bind == null || bind.trigger == null || bind.sneak == null);
                        entry.binds.replaceAll(Bind::copy);
                        loaded.add(entry);
                    }
                }
            } catch (IOException | RuntimeException e) {
                TfmAdminPanel.LOGGER.warn("Could not load item_binds.json, keeping it as item_binds.broken.json", e);
                loaded.clear();
                keepBroken(path);
            }
        }
        entries = loaded;
        return loaded;
    }

    private static void keepBroken(Path path) {
        try {
            Files.copy(path, path.resolveSibling("item_binds.broken.json"), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            TfmAdminPanel.LOGGER.warn("Could not copy item_binds.json", e);
        }
    }

    static boolean save() {
        Path path = file();
        Path temp = path.resolveSibling("item_binds.json.tmp");
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(temp, GSON.toJson(entries()), StandardCharsets.UTF_8);
            Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            TfmAdminPanel.LOGGER.warn("Could not save item_binds.json", e);
            return false;
        }
    }
}
