package com.example.chess;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Một ván cờ. black == null nghĩa là đấu với bot (người chơi cầm trắng). */
public final class Game {
    public final Board board = new Board();
    public final UUID white, black;
    public final String whiteName, blackName;
    public final Bot bot;
    public Board.Move last;
    public String result;
    /** điểm của trắng khi kết thúc: 1, 0.5, 0 */
    public double score = 0.5;
    public long whiteMs, blackMs;
    public final boolean timed;
    public Puzzle puzzle;
    public int puzzleIndex, movesLeft, plies;
    public boolean settled;
    public record Bet(boolean onWhite, int amount) {}
    public final Map<UUID, Bet> bets = new HashMap<>();
    private final Map<String, Integer> seen = new HashMap<>();

    public Game(UUID white, String whiteName, UUID black, String blackName, Bot bot, int minutes) {
        this.timed = minutes > 0;
        this.whiteMs = this.blackMs = minutes * 60_000L;
        this.white = white;
        this.whiteName = whiteName;
        this.black = black;
        this.blackName = blackName;
        this.bot = bot;
        seen.put(board.key(), 1);
    }

    public boolean isTurn(UUID id) {
        return result == null && id.equals(board.whiteTurn ? white : black);
    }

    public void finish(String text, double whiteScore) {
        result = text;
        score = whiteScore;
    }

    /** Trừ thời gian của bên đang đi; hết giờ thì thua. */
    public void tick(long elapsed) {
        if (result != null || !timed) return;
        if (board.whiteTurn) whiteMs -= elapsed;
        else blackMs -= elapsed;
        if (whiteMs <= 0) finish("Hết giờ! " + blackName + " thắng", 0);
        else if (blackMs <= 0) finish("Hết giờ! " + whiteName + " thắng", 1);
    }

    public static String time(long ms) {
        long s = Math.max(0, (ms + 999) / 1000);
        return String.format("%d:%02d", s / 60, s % 60);
    }

    public String clock() {
        return timed ? "Trắng " + time(whiteMs) + " | Đen " + time(blackMs) : "Không giới hạn giờ";
    }

    public void play(Board.Move move) {
        String mover = board.whiteTurn ? whiteName : blackName;
        boolean whiteMoved = board.whiteTurn;
        board.apply(move);
        plies++;
        last = move;
        List<Board.Move> replies = board.legalMoves();
        int times = seen.merge(board.key(), 1, Integer::sum);
        if (replies.isEmpty() && board.inCheck(board.whiteTurn)) score = whiteMoved ? 1 : 0;
        if (replies.isEmpty()) result = board.inCheck(board.whiteTurn) ? "Chiếu hết! " + mover + " thắng" : "Hòa: hết nước đi";
        else if (board.halfMoves >= 100) result = "Hòa: luật 50 nước";
        else if (times >= 3) result = "Hòa: lặp lại 3 lần";
        else if (board.insufficientMaterial()) result = "Hòa: không đủ quân chiếu hết";
    }
}
