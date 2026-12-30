package com.example.chess;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Luật cờ vua thuần Java. Ô 0 = a8, ô 63 = h1. Quân trắng > 0, đen < 0. */
public final class Board {
    public static final int PAWN = 1, KNIGHT = 2, BISHOP = 3, ROOK = 4, QUEEN = 5, KING = 6;

    public record Move(int from, int to, int promo) {}

    private static final int[][] KNIGHT_D = {{1,2},{2,1},{2,-1},{1,-2},{-1,-2},{-2,-1},{-2,1},{-1,2}};
    private static final int[][] DIAG = {{1,1},{1,-1},{-1,1},{-1,-1}};
    private static final int[][] LINE = {{1,0},{-1,0},{0,1},{0,-1}};
    private static final int[][] ALL = {{1,1},{1,-1},{-1,1},{-1,-1},{1,0},{-1,0},{0,1},{0,-1}};

    public final int[] sq = new int[64];
    public boolean whiteTurn = true;
    /** bit: 1 = trắng gần, 2 = trắng xa, 4 = đen gần, 8 = đen xa */
    public int castle = 15;
    public int ep = -1;
    public int halfMoves = 0;

    public Board() {
        int[] back = {ROOK, KNIGHT, BISHOP, QUEEN, KING, BISHOP, KNIGHT, ROOK};
        for (int c = 0; c < 8; c++) {
            sq[c] = -back[c];
            sq[8 + c] = -PAWN;
            sq[48 + c] = PAWN;
            sq[56 + c] = back[c];
        }
    }

    /** Nạp thế cờ từ phần đầu của chuỗi FEN, trắng đi trước, không nhập thành. */
    public static Board fromFen(String rows) {
        Board b = new Board();
        Arrays.fill(b.sq, 0);
        b.castle = 0;
        int i = 0;
        for (char ch : rows.toCharArray()) {
            if (ch == '/') continue;
            if (Character.isDigit(ch)) i += ch - '0';
            else {
                int type = "pnbrqk".indexOf(Character.toLowerCase(ch)) + 1;
                b.sq[i++] = Character.isUpperCase(ch) ? type : -type;
            }
        }
        return b;
    }

    public Board copy() {
        Board b = new Board();
        System.arraycopy(sq, 0, b.sq, 0, 64);
        b.whiteTurn = whiteTurn;
        b.castle = castle;
        b.ep = ep;
        b.halfMoves = halfMoves;
        return b;
    }

    public String key() {
        return Arrays.toString(sq) + whiteTurn + castle + "," + ep;
    }

    private static boolean inside(int r, int c) {
        return r >= 0 && r < 8 && c >= 0 && c < 8;
    }

    public boolean attacked(int s, boolean byWhite) {
        int r = s / 8, c = s % 8, sign = byWhite ? 1 : -1;
        int pr = r + (byWhite ? 1 : -1);
        for (int dc = -1; dc <= 1; dc += 2)
            if (inside(pr, c + dc) && sq[pr * 8 + c + dc] == sign * PAWN) return true;
        for (int[] d : KNIGHT_D)
            if (inside(r + d[0], c + d[1]) && sq[(r + d[0]) * 8 + c + d[1]] == sign * KNIGHT) return true;
        for (int[] d : ALL) {
            boolean diag = d[0] != 0 && d[1] != 0;
            for (int i = 1; inside(r + d[0] * i, c + d[1] * i); i++) {
                int p = sq[(r + d[0] * i) * 8 + c + d[1] * i];
                if (p == 0) continue;
                int t = p * sign;
                if (t == QUEEN || t == (diag ? BISHOP : ROOK) || (i == 1 && t == KING)) return true;
                break;
            }
        }
        return false;
    }

    public boolean inCheck(boolean white) {
        for (int i = 0; i < 64; i++)
            if (sq[i] == (white ? KING : -KING)) return attacked(i, !white);
        return false;
    }

    public List<Move> legalMoves() {
        List<Move> out = new ArrayList<>();
        for (Move m : pseudoMoves()) {
            Board b = copy();
            b.apply(m);
            if (!b.inCheck(whiteTurn)) out.add(m);
        }
        return out;
    }

    private List<Move> pseudoMoves() {
        List<Move> out = new ArrayList<>(48);
        int sign = whiteTurn ? 1 : -1;
        for (int s = 0; s < 64; s++) {
            int p = sq[s] * sign;
            if (p <= 0) continue;
            int r = s / 8, c = s % 8;
            switch (p) {
                case PAWN -> pawnMoves(out, r, c, sign);
                case KNIGHT -> slide(out, s, KNIGHT_D, 1, sign);
                case BISHOP -> slide(out, s, DIAG, 7, sign);
                case ROOK -> slide(out, s, LINE, 7, sign);
                case QUEEN -> slide(out, s, ALL, 7, sign);
                case KING -> {
                    slide(out, s, ALL, 1, sign);
                    castleMoves(out, s);
                }
                default -> {}
            }
        }
        return out;
    }

    private void slide(List<Move> out, int s, int[][] dirs, int max, int sign) {
        for (int[] d : dirs) {
            for (int i = 1; i <= max; i++) {
                int r = s / 8 + d[0] * i, c = s % 8 + d[1] * i;
                if (!inside(r, c)) break;
                int t = sq[r * 8 + c];
                if (t * sign > 0) break;
                out.add(new Move(s, r * 8 + c, 0));
                if (t != 0) break;
            }
        }
    }

    private void pawnMoves(List<Move> out, int r, int c, int sign) {
        int s = r * 8 + c, dir = -sign, nr = r + dir;
        if (nr < 0 || nr > 7) return;
        if (sq[nr * 8 + c] == 0) {
            addPawn(out, s, nr * 8 + c);
            int start = sign > 0 ? 6 : 1;
            if (r == start && sq[(r + 2 * dir) * 8 + c] == 0) out.add(new Move(s, (r + 2 * dir) * 8 + c, 0));
        }
        for (int dc = -1; dc <= 1; dc += 2) {
            if (!inside(nr, c + dc)) continue;
            int to = nr * 8 + c + dc;
            if (sq[to] * sign < 0 || to == ep) addPawn(out, s, to);
        }
    }

    private void addPawn(List<Move> out, int from, int to) {
        if (to < 8 || to >= 56) {
            for (int promo = QUEEN; promo >= KNIGHT; promo--) out.add(new Move(from, to, promo));
        } else {
            out.add(new Move(from, to, 0));
        }
    }

    private void castleMoves(List<Move> out, int s) {
        int home = whiteTurn ? 60 : 4;
        boolean enemy = !whiteTurn;
        if (s != home || attacked(home, enemy)) return;
        int shortBit = whiteTurn ? 1 : 4, longBit = whiteTurn ? 2 : 8;
        int rook = whiteTurn ? ROOK : -ROOK;
        if ((castle & shortBit) != 0 && sq[home + 3] == rook && sq[home + 1] == 0 && sq[home + 2] == 0
                && !attacked(home + 1, enemy)) out.add(new Move(home, home + 2, 0));
        if ((castle & longBit) != 0 && sq[home - 4] == rook && sq[home - 1] == 0 && sq[home - 2] == 0
                && sq[home - 3] == 0 && !attacked(home - 1, enemy)) out.add(new Move(home, home - 2, 0));
    }

    public void apply(Move m) {
        int p = sq[m.from()], captured = sq[m.to()], type = Math.abs(p);
        halfMoves = (type == PAWN || captured != 0) ? 0 : halfMoves + 1;
        if (type == PAWN && m.to() == ep) sq[m.to() + (p > 0 ? 8 : -8)] = 0;
        ep = (type == PAWN && Math.abs(m.to() - m.from()) == 16) ? (m.from() + m.to()) / 2 : -1;
        sq[m.to()] = m.promo() != 0 ? Integer.signum(p) * m.promo() : p;
        sq[m.from()] = 0;
        if (type == KING && Math.abs(m.to() - m.from()) == 2) {
            boolean shortSide = m.to() > m.from();
            int rf = shortSide ? m.from() + 3 : m.from() - 4;
            int rt = shortSide ? m.from() + 1 : m.from() - 1;
            sq[rt] = sq[rf];
            sq[rf] = 0;
        }
        for (int s : new int[]{m.from(), m.to()}) {
            switch (s) {
                case 60 -> castle &= ~3;
                case 63 -> castle &= ~1;
                case 56 -> castle &= ~2;
                case 4 -> castle &= ~12;
                case 7 -> castle &= ~4;
                case 0 -> castle &= ~8;
                default -> {}
            }
        }
        whiteTurn = !whiteTurn;
    }

    public boolean insufficientMaterial() {
        int minors = 0;
        for (int p : sq) {
            int t = Math.abs(p);
            if (t == PAWN || t == ROOK || t == QUEEN) return false;
            if (t == KNIGHT || t == BISHOP) minors++;
        }
        return minors <= 1;
    }
}
