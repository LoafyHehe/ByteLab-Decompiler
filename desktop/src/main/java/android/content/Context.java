package android.content;

import android.app.ActivityManager;
import android.content.res.AssetManager;
import java.io.File;

public class Context {
    public static final String ACTIVITY_SERVICE = "activity";

    private final File filesDir;
    private final File cacheDir;
    private final AssetManager assetManager;
    private final ContentResolver contentResolver = new ContentResolver();
    private final ActivityManager activityManager = new ActivityManager();

    public Context(File appDataRoot) {
        File root = appDataRoot != null ? appDataRoot : new File(System.getProperty("java.io.tmpdir", "."), "bytelab_desktop");
        this.filesDir = new File(root, "files");
        this.cacheDir = new File(root, "cache");
        this.filesDir.mkdirs();
        this.cacheDir.mkdirs();
        this.assetManager = new AssetManager(Context.class.getClassLoader());
    }

    public File getFilesDir() {
        return filesDir;
    }

    public File getCacheDir() {
        return cacheDir;
    }

    public AssetManager getAssets() {
        return assetManager;
    }

    public ContentResolver getContentResolver() {
        return contentResolver;
    }

    public Object getSystemService(String name) {
        if (ACTIVITY_SERVICE.equals(name)) {
            return activityManager;
        }
        return null;
    }
}
