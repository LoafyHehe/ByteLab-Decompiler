package android.net;

import java.io.File;
import java.net.URI;

public class Uri {
    private final String raw;
    private final String decodedPath;

    private Uri(String raw, String decodedPath) {
        this.raw = raw;
        this.decodedPath = decodedPath;
    }

    public static Uri fromFile(File file) {
        return new Uri(file.toURI().toString(), file.getAbsolutePath());
    }

    public static Uri parse(String uriString) {
        if (uriString == null) return new Uri("", null);
        try {
            if (uriString.startsWith("file:")) {
                File f = new File(new URI(uriString));
                return new Uri(uriString, f.getAbsolutePath());
            }
        } catch (Throwable ignored) {
        }
        return new Uri(uriString, uriString);
    }

    public String getPath() {
        return decodedPath;
    }

    @Override
    public String toString() {
        return raw;
    }
}
