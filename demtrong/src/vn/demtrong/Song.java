package vn.demtrong;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Một bài đã lưu: điệu, tempo và thứ tự các đoạn. */
final class Song {
    static final int MAX_BARS = 99;

    String name;
    String style;
    int bpm;
    final List<Engine.Part> parts = new ArrayList<>();

    static Song create(String name, Style style) {
        Song s = new Song();
        s.name = name;
        s.style = style.name;
        s.bpm = style.bpm;
        int[][] shape = {{Engine.INTRO, 4}, {Engine.VERSE, 16}, {Engine.CHORUS, 8}, {Engine.VERSE, 16}, {Engine.CHORUS, 8}};
        for (int[] p : shape) s.parts.add(new Engine.Part(p[0], p[1]));
        return s;
    }

    /** Mọi thứ app ghi nhớ giữa các lần mở. */
    static final class Store {
        boolean songMode;
        String style;
        int bpm;
        int current;
        final List<Song> songs = new ArrayList<>();
        private final SharedPreferences prefs;

        Store(Context c, Style first) {
            prefs = c.getSharedPreferences("demtrong", Context.MODE_PRIVATE);
            style = first.name;
            bpm = first.bpm;
            try {
                JSONObject o = new JSONObject(prefs.getString("state", "{}"));
                songMode = o.optBoolean("songMode");
                style = o.optString("style", style);
                bpm = o.optInt("bpm", bpm);
                current = o.optInt("current");
                JSONArray list = o.optJSONArray("songs");
                for (int i = 0; list != null && i < list.length(); i++) {
                    JSONObject j = list.getJSONObject(i);
                    Song s = new Song();
                    s.name = j.getString("name");
                    s.style = j.getString("style");
                    s.bpm = j.getInt("bpm");
                    JSONArray parts = j.getJSONArray("parts");
                    for (int k = 0; k + 1 < parts.length(); k += 2) {
                        int section = Math.max(0, Math.min(2, parts.getInt(k)));
                        int bars = Math.max(1, Math.min(MAX_BARS, parts.getInt(k + 1)));
                        s.parts.add(new Engine.Part(section, bars));
                    }
                    if (!s.parts.isEmpty()) songs.add(s);
                }
            } catch (JSONException e) {
                android.util.Log.w("DemTrong", "Không đọc được dữ liệu đã lưu", e);
            }
            if (songs.isEmpty()) songs.add(create("Bài 1", first));
            current = Math.max(0, Math.min(songs.size() - 1, current));
        }

        Song song() {
            return songs.get(current);
        }

        void save() {
            try {
                JSONArray list = new JSONArray();
                for (Song s : songs) {
                    JSONArray parts = new JSONArray();
                    for (Engine.Part p : s.parts) parts.put(p.section).put(p.bars);
                    list.put(new JSONObject().put("name", s.name).put("style", s.style).put("bpm", s.bpm).put("parts", parts));
                }
                prefs.edit().putString("state", new JSONObject().put("songMode", songMode).put("style", style)
                        .put("bpm", bpm).put("current", current).put("songs", list).toString()).apply();
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
        }
    }
}
