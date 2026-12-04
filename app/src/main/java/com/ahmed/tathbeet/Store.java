package com.ahmed.tathbeet;

import android.content.Context;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** كل بيانات التطبيق في ملف JSON واحد داخل التخزين الخاص بالتطبيق (أوفلاين). */
final class Store {
    private static final String NAME = "data.json";

    private Store() {}

    static synchronized String read(Context c) {
        try {
            File f = new File(c.getFilesDir(), NAME);
            if (!f.exists()) return "";
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    static synchronized void write(Context c, String json) {
        try {
            File dir = c.getFilesDir();
            File tmp = new File(dir, NAME + ".tmp");
            Files.write(tmp.toPath(), json.getBytes(StandardCharsets.UTF_8));
            File f = new File(dir, NAME);
            if (!tmp.renameTo(f)) {
                Files.write(f.toPath(), json.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
        }
    }
}
