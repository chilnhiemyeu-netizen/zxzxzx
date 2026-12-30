package com.example.chess;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

/** Lưu Elo, câu đố đã giải và kim cương còn nợ vào một file trong config. */
public final class Store {
    public record Rank(String name, int elo, int wins, int losses, int draws) {}

    private final Properties data = new Properties();
    private final Path file;

    public Store(Path file) {
        this.file = file;
        if (!Files.exists(file)) return;
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            data.load(in);
        } catch (IOException e) {
            // Dừng lại thay vì ghi đè làm mất bảng xếp hạng
            throw new IllegalStateException("Không đọc được " + file, e);
        }
    }

    private void save() {
        try (Writer out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            data.store(out, "chessmod");
        } catch (IOException e) {
            System.err.println("[chessmod] Không lưu được: " + e);
        }
    }

    public Rank rank(UUID id, String name) {
        String v = data.getProperty("elo." + id);
        if (v == null) return new Rank(name, 600, 0, 0, 0);
        String[] p = v.split(",");
        return new Rank(p[0], Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]), Integer.parseInt(p[4]));
    }

    private void set(UUID id, Rank r) {
        data.setProperty("elo." + id, r.name() + "," + r.elo() + "," + r.wins() + "," + r.losses() + "," + r.draws());
    }

    /** score của trắng: 1 thắng, 0.5 hòa, 0 thua */
    public void record(UUID white, String whiteName, UUID black, String blackName, double score) {
        Rank w = rank(white, whiteName), b = rank(black, blackName);
        double expected = 1 / (1 + Math.pow(10, (b.elo() - w.elo()) / 400.0));
        int delta = (int) Math.round(32 * (score - expected));
        set(white, new Rank(whiteName, w.elo() + delta, w.wins() + (score == 1 ? 1 : 0),
                w.losses() + (score == 0 ? 1 : 0), w.draws() + (score == 0.5 ? 1 : 0)));
        set(black, new Rank(blackName, b.elo() - delta, b.wins() + (score == 0 ? 1 : 0),
                b.losses() + (score == 1 ? 1 : 0), b.draws() + (score == 0.5 ? 1 : 0)));
        save();
    }

    public List<Rank> top() {
        List<Rank> out = new ArrayList<>();
        for (String key : data.stringPropertyNames())
            if (key.startsWith("elo.")) out.add(rank(UUID.fromString(key.substring(4)), ""));
        out.sort((a, b) -> b.elo() - a.elo());
        return out.subList(0, Math.min(10, out.size()));
    }

    public boolean solved(UUID id, int puzzle) {
        return data.containsKey("solved." + id + "." + puzzle);
    }

    public void setSolved(UUID id, int puzzle) {
        data.setProperty("solved." + id + "." + puzzle, "1");
        save();
    }

    public void owe(UUID id, int diamonds) {
        data.setProperty("owed." + id, String.valueOf(Integer.parseInt(data.getProperty("owed." + id, "0")) + diamonds));
        save();
    }

    public int takeOwed(UUID id) {
        String v = (String) data.remove("owed." + id);
        if (v == null) return 0;
        save();
        return Integer.parseInt(v);
    }
}
