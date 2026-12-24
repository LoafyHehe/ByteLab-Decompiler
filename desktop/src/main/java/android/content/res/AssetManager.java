package android.content.res;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class AssetManager {
    private final ClassLoader classLoader;

    public AssetManager(ClassLoader classLoader) {
        this.classLoader = classLoader != null ? classLoader : AssetManager.class.getClassLoader();
    }

    public InputStream open(String fileName) throws IOException {
        if (fileName == null || fileName.isEmpty()) {
            throw new FileNotFoundException("Empty asset path");
        }
        String normalized = fileName.startsWith("/") ? fileName.substring(1) : fileName;
        InputStream stream = classLoader.getResourceAsStream(normalized);
        if (stream == null) {
            if ("reference-corpus/corpus-index.json".equals(normalized)) {
                return new ByteArrayInputStream(new byte[0]);
            }
            throw new FileNotFoundException("Desktop asset not found on classpath: " + normalized);
        }
        return stream;
    }

    public String[] list(String path) throws IOException {
        String normalized = path == null ? "" : (path.startsWith("/") ? path.substring(1) : path);
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        if ("threat_database".equals(normalized)) {
            InputStream manifest = classLoader.getResourceAsStream("threat_database/manifest.txt");
            if (manifest != null) {
                List<String> files = new ArrayList<>();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(manifest, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        String trimmed = line.trim();
                        if (trimmed.startsWith("MODULE=")) {
                            String modName = trimmed.substring("MODULE=".length()).trim();
                            if (!modName.isEmpty()) {
                                files.add(modName);
                            }
                        }
                    }
                }
                if (!files.isEmpty()) {
                    return files.toArray(new String[0]);
                }
            }
            return new String[] {
                "rats.txt",
                "trojans.txt",
                "keyloggers.txt",
                "credential_stealers.txt",
                "spyware.txt",
                "data_exfiltration.txt",
                "persistence.txt",
                "network_indicators.txt",
                "suspicious_apis.txt",
                "obfuscation.txt",
                "malware_behaviors.txt"
            };
        }
        return new String[0];
    }
}
