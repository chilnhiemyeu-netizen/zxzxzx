package com.example.chess;

import java.util.List;
import java.util.Random;

/** Câu đố: trắng đi trước và chiếu hết trong n nước. */
public record Puzzle(String fen, int mateIn) {
    public static final List<Puzzle> ALL = List.of(
            new Puzzle("6k1/5ppp/8/8/8/8/8/R5K1", 1),
            new Puzzle("r1bqkb1r/pppp1ppp/2n2n2/4p2Q/2B1P3/8/PPPP1PPP/RNB1K1NR", 1),
            new Puzzle("6rk/6pp/8/6N1/8/8/8/6K1", 1),
            new Puzzle("7k/8/8/8/8/8/R7/1R4K1", 2),
            new Puzzle("3r2k1/5ppp/8/8/8/8/4QPPP/4R1K1", 2),
            new Puzzle("r6k/6pp/7N/8/8/1Q6/8/6K1", 2),
            new Puzzle("r5rk/5p1p/5R2/4B3/8/8/7P/7K", 3));

    /** Bên đang đi có chiếu hết được trong n nước không. */
    public static boolean canMate(Board b, int n) {
        for (Board.Move m : b.legalMoves()) {
            Board next = b.copy();
            next.apply(m);
            if (mated(next, n - 1)) return true;
        }
        return false;
    }

    /** Bên đang đi (phòng thủ) chắc chắn bị chiếu hết, đối phương còn n nước. */
    public static boolean mated(Board b, int n) {
        List<Board.Move> replies = b.legalMoves();
        if (replies.isEmpty()) return b.inCheck(b.whiteTurn);
        if (n <= 0) return false;
        for (Board.Move r : replies) {
            Board next = b.copy();
            next.apply(r);
            if (!canMate(next, n)) return false;
        }
        return true;
    }

    /** Nước chống đỡ lâu nhất. */
    public static Board.Move defence(Board b, int n, Random random) {
        List<Board.Move> replies = b.legalMoves();
        for (Board.Move r : replies) {
            Board next = b.copy();
            next.apply(r);
            if (!canMate(next, n - 1)) return r;
        }
        return replies.get(random.nextInt(replies.size()));
    }
}
