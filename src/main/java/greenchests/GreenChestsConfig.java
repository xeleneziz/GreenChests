package greenchests;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;

public class GreenChestsConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("greenchests.json");

    /** Главный переключатель: подсветка сундуков через стены. */
    public static boolean enabled = true;

    private static class Data { boolean enabled = true; }

    public static void load() {
        try {
            if (Files.exists(FILE)) {
                try (Reader r = Files.newBufferedReader(FILE)) {
                    Data d = GSON.fromJson(r, Data.class);
                    if (d != null) enabled = d.enabled;
                }
            }
        } catch (Exception e) {
            System.err.println("[GreenChests] Не удалось прочитать конфиг: " + e);
        }
    }

    public static void save() {
        try (Writer w = Files.newBufferedWriter(FILE)) {
            Data d = new Data();
            d.enabled = enabled;
            GSON.toJson(d, w);
        } catch (Exception e) {
            System.err.println("[GreenChests] Не удалось сохранить конфиг: " + e);
        }
    }
}
