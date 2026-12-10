package com.example.douyingetting;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

final class BackupChanges {
    static JSONObject snapshot(Map<String, File> records, List<File> favorites, byte[] favoriteMetadata) throws Exception {
        JSONObject recordVersions = new JSONObject();
        JSONObject favoriteVersions = new JSONObject();
        JSONObject groups = new JSONObject();
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (Map.Entry<String, File> record : records.entrySet()) {
            File manifest = new File(record.getValue(), "manifest.json");
            recordVersions.put(record.getKey(), Base64.getEncoder().encodeToString(digest.digest(Files.readAllBytes(manifest.toPath()))));
        }
        if (favoriteMetadata != null) {
            JSONObject metadata = new JSONObject(new String(favoriteMetadata, StandardCharsets.UTF_8));
            JSONObject assignments = metadata.getJSONObject("assignments");
            JSONObject sources = metadata.getJSONObject("sources");
            JSONObject pins = metadata.optJSONObject("privatePins");
            JSONArray names = metadata.getJSONArray("groups");
            for (int i = 0; i < names.length(); i++) {
                String name = names.getString(i);
                String protection = pins == null ? "" : pins.optString(name);
                groups.put(name, new JSONArray().put(i)
                        .put(Base64.getEncoder().encodeToString(digest.digest(protection.getBytes(StandardCharsets.UTF_8)))).toString());
            }
            for (File file : favorites) {
                String filename = file.getName();
                int extension = filename.lastIndexOf('.');
                String hash = extension < 0 ? filename : filename.substring(0, extension);
                favoriteVersions.put(filename, new JSONArray().put(assignments.optString(hash))
                        .put(file.length()).put(sources.optString(hash)).toString());
            }
        }
        return new JSONObject().put("time", System.currentTimeMillis()).put("records", recordVersions)
                .put("favorites", favoriteVersions).put("groups", groups);
    }

    final long previousTime;
    final Count records;
    final Count favorites;
    final Set<String> changedGroups = new TreeSet<>();

    BackupChanges(JSONObject current, JSONObject previous) throws JSONException {
        previousTime = previous.optLong("time");
        records = new Count(table(current, "records"), table(previous, "records"));
        JSONObject oldFavorites = table(previous, "favorites"), newFavorites = table(current, "favorites");
        favorites = new Count(newFavorites, oldFavorites);
        JSONObject oldGroups = table(previous, "groups"), newGroups = table(current, "groups");
        for (String name : keys(oldGroups, newGroups))
            if (!oldGroups.optString(name).equals(newGroups.optString(name))) changedGroups.add(name);
        for (String name : keys(oldFavorites, newFavorites)) {
            String before = oldFavorites.optString(name), after = newFavorites.optString(name);
            if (before.equals(after)) continue;
            if (!before.isEmpty()) changedGroups.add(new JSONArray(before).getString(0));
            if (!after.isEmpty()) changedGroups.add(new JSONArray(after).getString(0));
        }
    }

    private static JSONObject table(JSONObject object, String key) {
        JSONObject table = object.optJSONObject(key);
        return table == null ? new JSONObject() : table;
    }

    private static Set<String> keys(JSONObject first, JSONObject second) {
        Set<String> keys = new HashSet<>();
        for (Iterator<String> it = first.keys(); it.hasNext();) keys.add(it.next());
        for (Iterator<String> it = second.keys(); it.hasNext();) keys.add(it.next());
        return keys;
    }

    static final class Count {
        final int total;
        int added;
        int changed;
        int removed;

        Count(JSONObject current, JSONObject previous) {
            total = current.length();
            for (String name : keys(current, previous)) {
                if (!previous.has(name)) added++;
                else if (!current.has(name)) removed++;
                else if (!previous.optString(name).equals(current.optString(name))) changed++;
            }
        }
    }
}
