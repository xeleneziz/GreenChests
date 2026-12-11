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

    public static boolean chestsEnabled = true;
    public static boolean portalFramesEnabled = true;
    public static boolean spawnersEnabled = true;

    private static class Data {
        boolean chestsEnabled = true;
        boolean portalFramesEnabled = true;
        boolean spawnersEnabled = true;
        // Старый общий переключатель из конфигов версии 1.2.0.
        Boolean enabled;
    }

    public static void load() {
        try {
            if (Files.exists(FILE)) {
                try (Reader r = Files.newBufferedReader(FILE)) {
                    Data d = GSON.fromJson(r, Data.class);
                    if (d != null) {
                        chestsEnabled = d.chestsEnabled;
                        portalFramesEnabled = d.portalFramesEnabled;
                        spawnersEnabled = d.spawnersEnabled;
                        if (d.enabled != null) {
                            chestsEnabled = d.enabled;
                            portalFramesEnabled = d.enabled;
                            spawnersEnabled = d.enabled;
                        }
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("[Ambient Core] Не удалось прочитать конфиг: " + e);
        }
    }

    public static void save() {
        try (Writer w = Files.newBufferedWriter(FILE)) {
            Data d = new Data();
            d.chestsEnabled = chestsEnabled;
            d.portalFramesEnabled = portalFramesEnabled;
            d.spawnersEnabled = spawnersEnabled;
            GSON.toJson(d, w);
        } catch (Exception e) {
            System.err.println("[Ambient Core] Не удалось сохранить конфиг: " + e);
        }
    }
}
