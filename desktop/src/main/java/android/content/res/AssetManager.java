package android.content.res;

import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;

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
}
