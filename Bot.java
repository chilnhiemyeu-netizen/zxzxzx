package com.example.chess;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Elo chỉ là mức ước lượng: chỉnh depth / randomChance nếu thấy quá mạnh hoặc yếu. */
public enum Bot {
    EASY("Easy", 200, 1, 0.70),
    MEDIUM("Medium", 450, 1, 0.35),
    HARD("Hard", 660, 2, 0.15),
    HACKER("Hacker", 1100, 3, 0.04);

    public final String label;
    public final int elo;
    private final int depth;
    private final double randomChance;

    private static final int[] VALUE = {0, 100, 320, 330, 500, 900, 0};
    private static final int MATE = 100_000;

    Bot(String label, int elo, int depth, double randomChance) {
        this.label = label;
        this.elo = elo;
        this.depth = depth;
        this.randomChance = randomChance;
    }

    public Board.Move choose(Board board, Random random) {
        List<Board.Move> moves = new ArrayList<>(board.legalMoves());
        Collections.shuffle(moves, random);
        if (random.nextDouble() < randomChance) return moves.get(random.nextInt(moves.size()));
        order(board, moves);
        Board.Move best = moves.get(0);
        int bestScore = -MATE * 2;
        for (Board.Move m : moves) {
            Board next = board.copy();
            next.apply(m);
            int score = -search(next, depth - 1, -MATE * 2, -bestScore);
            if (score > bestScore) {
                bestScore = score;
                best = m;
            }
        }
        return best;
    }

    private int search(Board b, int d, int alpha, int beta) {
        List<Board.Move> moves = b.legalMoves();
        if (moves.isEmpty()) return b.inCheck(b.whiteTurn) ? -MATE - d : 0;
        if (b.halfMoves >= 100 || b.insufficientMaterial()) return 0;
        if (d <= 0) {
            // Hard và Hacker tính tiếp các nước ăn quân để không "thí" quân ngớ ngẩn
            return depth >= 2 ? captures(b, alpha, beta, 4) : evaluate(b);
        }
        order(b, moves);
        for (Board.Move m : moves) {
            Board next = b.copy();
            next.apply(m);
            int score = -search(next, d - 1, -beta, -alpha);
            if (score >= beta) return score;
            alpha = Math.max(alpha, score);
        }
        return alpha;
    }

    private int captures(Board b, int alpha, int beta, int limit) {
        int stand = evaluate(b);
        if (stand >= beta || limit == 0) return stand;
        alpha = Math.max(alpha, stand);
        List<Board.Move> moves = b.legalMoves();
        order(b, moves);
        for (Board.Move m : moves) {
            if (b.sq[m.to()] == 0) continue;
            Board next = b.copy();
            next.apply(m);
            int score = -captures(next, -beta, -alpha, limit - 1);
            if (score >= beta) return score;
            alpha = Math.max(alpha, score);
        }
        return alpha;
    }

    private static void order(Board b, List<Board.Move> moves) {
        moves.sort((x, y) -> Integer.compare(priority(b, y), priority(b, x)));
    }

    private static int priority(Board b, Board.Move m) {
        int victim = VALUE[Math.abs(b.sq[m.to()])];
        return victim == 0 ? VALUE[m.promo()] : victim * 10 - VALUE[Math.abs(b.sq[m.from()])];
    }

    private static int evaluate(Board b) {
        int score = 0;
        for (int i = 0; i < 64; i++) {
            int p = b.sq[i];
            if (p == 0) continue;
            int type = Math.abs(p), r = i / 8, c = i % 8;
            int center = 6 - (Math.abs(2 * r - 7) + Math.abs(2 * c - 7)) / 2;
            int v = VALUE[type];
            if (type == Board.PAWN) v += (p > 0 ? 6 - r : r - 1) * 8 + center * 2;
            else if (type == Board.KNIGHT || type == Board.BISHOP) v += center * 6;
            else if (type == Board.KING) v -= center * 6;
            score += p > 0 ? v : -v;
        }
        return b.whiteTurn ? score : -score;
    }
}
