package com.example.chess;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;

public final class ChessMod implements ModInitializer {
    private static final Map<UUID, Game> GAMES = new HashMap<>();
    private record Challenge(UUID from, int minutes, long expires) {}
    /** người được mời -> lời mời */
    private static final Map<UUID, Challenge> CHALLENGES = new HashMap<>();

    private static Store store;
    private static long lastTick;
    private static int tickCount;

    @Override
    public void onInitialize() {
        store = new Store(FabricLoader.getInstance().getConfigDir().resolve("chessmod.properties"));
        ServerTickEvents.END_SERVER_TICK.register(ChessMod::tick);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            int owed = store.takeOwed(handler.getPlayer().getUUID());
            if (owed > 0) give(handler.getPlayer(), owed);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            for (Game g : GAMES.values()) {
                g.settled = true; // tắt server không tính thua
                if (g.result == null) refund(server, g);
            }
        });
        CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> dispatcher.register(
                Commands.literal("chess")
                        .executes(ctx -> open(ctx.getSource().getPlayerOrException()))
                        .then(Commands.literal("duel")
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(ctx -> challenge(ctx.getSource().getPlayerOrException(),
                                                EntityArgument.getPlayer(ctx, "player"), 0))
                                        .then(Commands.argument("minutes", IntegerArgumentType.integer(1, 60))
                                                .executes(ctx -> challenge(ctx.getSource().getPlayerOrException(),
                                                        EntityArgument.getPlayer(ctx, "player"),
                                                        IntegerArgumentType.getInteger(ctx, "minutes"))))))
                        .then(Commands.literal("spectate")
                                .then(Commands.argument("player", EntityArgument.player())
                                        .executes(ctx -> spectate(ctx.getSource().getPlayerOrException(),
                                                EntityArgument.getPlayer(ctx, "player")))))
                        .then(Commands.literal("bet")
                                .then(Commands.argument("player", EntityArgument.player())
                                        .then(Commands.argument("amount", IntegerArgumentType.integer(1, 640))
                                                .executes(ctx -> bet(ctx.getSource().getPlayerOrException(),
                                                        EntityArgument.getPlayer(ctx, "player"),
                                                        IntegerArgumentType.getInteger(ctx, "amount"))))))
                        .then(Commands.literal("top")
                                .executes(ctx -> showTop(ctx.getSource().getPlayerOrException())))
                        .then(Commands.literal("puzzle")
                                .executes(ctx -> {
                                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                                    if (busy(p)) tell(p, "Hãy kết thúc ván đang chơi trước.");
                                    else {
                                        startPuzzle(p);
                                        open(p);
                                    }
                                    return 1;
                                }))
                        .then(Commands.literal("accept")
                                .executes(ctx -> accept(ctx.getSource().getPlayerOrException())))
                        .then(Commands.literal("deny")
                                .executes(ctx -> {
                                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                                    CHALLENGES.remove(p.getUUID());
                                    tell(p, "Đã từ chối lời mời.");
                                    return 1;
                                }))));

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayer p = handler.getPlayer();
            CHALLENGES.remove(p.getUUID());
            CHALLENGES.values().removeIf(c -> c.from().equals(p.getUUID()));
            resign(p);
            leave(p);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            GAMES.clear();
            CHALLENGES.clear();
        });
    }

    static Game game(ServerPlayer p) {
        return GAMES.get(p.getUUID());
    }

    private static void tell(ServerPlayer p, String text) {
        p.sendSystemMessage(Component.literal("[Cờ vua] " + text));
    }

    private static int open(ServerPlayer p) {
        p.openMenu(new SimpleMenuProvider((id, inv, who) -> new ChessMenu(id, p), Component.literal("Cờ Vua")));
        return 1;
    }

    static int challenge(ServerPlayer from, ServerPlayer to, int minutes) {
        if (from == to) {
            tell(from, "Bạn không thể tự thách đấu.");
            return 0;
        }
        if (busy(from) || busy(to)) {
            tell(from, "Một trong hai người đang có ván cờ.");
            return 0;
        }
        CHALLENGES.put(to.getUUID(), new Challenge(from.getUUID(), minutes, System.currentTimeMillis() + 60_000));
        tell(from, "Đã mời " + to.getScoreboardName() + " (hết hạn sau 60 giây).");
        to.sendSystemMessage(Component.literal("[Cờ vua] " + from.getScoreboardName() + " thách đấu bạn (" + (minutes == 0 ? "không giới hạn giờ" : minutes + " phút") + ")! ")
                .append(Component.literal("[ĐỒNG Ý] ").withStyle(s -> s.withClickEvent(new ClickEvent.RunCommand("/chess accept"))))
                .append(Component.literal("[TỪ CHỐI]").withStyle(s -> s.withClickEvent(new ClickEvent.RunCommand("/chess deny")))));
        return 1;
    }

    private static boolean busy(ServerPlayer p) {
        Game g = game(p);
        return g != null && g.result == null;
    }

    private static int accept(ServerPlayer to) {
        Challenge c = CHALLENGES.remove(to.getUUID());
        ServerPlayer from = c == null ? null : to.level().getServer().getPlayerList().getPlayer(c.from());
        if (from == null || System.currentTimeMillis() > c.expires() || busy(from) || busy(to)) {
            tell(to, "Không có lời mời hợp lệ.");
            return 0;
        }
        Game g = new Game(from.getUUID(), from.getScoreboardName(), to.getUUID(), to.getScoreboardName(), null, c.minutes());
        GAMES.put(from.getUUID(), g);
        GAMES.put(to.getUUID(), g);
        open(from);
        open(to);
        return 1;
    }

    static void startBot(ServerPlayer p, Bot bot, int minutes) {
        GAMES.put(p.getUUID(), new Game(p.getUUID(), p.getScoreboardName(), null, "Bot " + bot.label, bot, minutes));
    }

    static void leave(ServerPlayer p) {
        GAMES.remove(p.getUUID());
    }

    static void resign(ServerPlayer p) {
        Game g = game(p);
        if (g == null || g.result != null) return;
        if (g.puzzle != null) return;
        g.finish(p.getScoreboardName() + " đầu hàng", p.getUUID().equals(g.white) ? 0 : 1);
        update(p.level().getServer(), g);
    }

    static void move(MinecraftServer server, Game g, Board.Move m) {
        if (g.puzzle != null) {
            puzzleMove(server, g, m);
            return;
        }
        g.play(m);
        update(server, g);
        if (g.bot == null || g.result != null) return;
        Board snapshot = g.board.copy();
        // Bot tính ở luồng phụ để server không bị lag
        CompletableFuture.supplyAsync(() -> g.bot.choose(snapshot, new Random()))
                .whenComplete((reply, error) -> server.execute(() -> {
                    if (error != null || GAMES.get(g.white) != g || g.result != null) return;
                    g.play(reply);
                    update(server, g);
                }));
    }

    private static void update(MinecraftServer server, Game g) {
        settle(server, g);
        for (ServerPlayer p : server.getPlayerList().getPlayers())
            if (p.containerMenu instanceof ChessMenu menu && menu.watching() == g) menu.render();
        for (UUID id : new UUID[]{g.white, g.black}) {
            if (id == null || GAMES.get(id) != g) continue;
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null) continue;
            if (p.containerMenu instanceof ChessMenu menu) menu.render();
            else if (g.result == null && g.isTurn(id)) tell(p, "Đến lượt bạn, gõ /chess để mở bàn cờ.");
            if (g.result != null) tell(p, g.result);
        }
    }

    private static void tick(MinecraftServer server) {
        long now = System.currentTimeMillis();
        long elapsed = lastTick == 0 ? 0 : Math.min(now - lastTick, 1000);
        lastTick = now;
        boolean second = ++tickCount % 20 == 0;
        for (Game g : GAMES.values().stream().distinct().toList()) {
            if (!g.timed || g.result != null) continue;
            g.tick(elapsed);
            if (g.result != null) update(server, g);
            else if (second) {
                for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                    boolean plays = GAMES.get(p.getUUID()) == g;
                    boolean watches = p.containerMenu instanceof ChessMenu menu && menu.watching() == g;
                    if (!plays && !watches) continue;
                    p.connection.send(new ClientboundSetActionBarTextPacket(Component.literal(g.clock())));
                    if (p.containerMenu instanceof ChessMenu menu) menu.render();
                }
            }
        }
    }

    static int showTop(ServerPlayer p) {
        tell(p, "Bảng xếp hạng (chỉ tính duel):");
        int i = 1;
        for (Store.Rank r : store.top())
            tell(p, i++ + ". " + r.name() + " - " + r.elo() + " Elo (" + r.wins() + " thắng, "
                    + r.losses() + " thua, " + r.draws() + " hòa)");
        if (i == 1) tell(p, "Chưa có trận nào.");
        return 1;
    }

    private static int spectate(ServerPlayer p, ServerPlayer target) {
        Game g = game(target);
        if (g == null || g.puzzle != null || g.result != null || busy(p)) {
            tell(p, "Không xem được: người đó không có trận, hoặc bạn đang chơi.");
            return 0;
        }
        p.openMenu(new SimpleMenuProvider((id, inv, who) -> new ChessMenu(id, p, g), Component.literal("Xem trận")));
        return 1;
    }

    private static int bet(ServerPlayer p, ServerPlayer target, int amount) {
        Game g = game(target);
        if (g == null || g.black == null || g.result != null) {
            tell(p, "Người đó không có trận duel đang diễn ra.");
            return 0;
        }
        if (p.getUUID().equals(g.white) || p.getUUID().equals(g.black)) {
            tell(p, "Người chơi không được cược trận của mình.");
            return 0;
        }
        if (g.plies >= 10) {
            tell(p, "Đã đóng cược (sau 10 nửa nước).");
            return 0;
        }
        if (g.bets.containsKey(p.getUUID())) {
            tell(p, "Bạn đã cược trận này rồi.");
            return 0;
        }
        var inv = p.getInventory();
        int have = 0;
        for (int i = 0; i < inv.getContainerSize(); i++)
            if (inv.getItem(i).is(Items.DIAMOND)) have += inv.getItem(i).getCount();
        if (have < amount) {
            tell(p, "Không đủ kim cương.");
            return 0;
        }
        int left = amount;
        for (int i = 0; i < inv.getContainerSize() && left > 0; i++) {
            ItemStack stack = inv.getItem(i);
            if (!stack.is(Items.DIAMOND)) continue;
            int take = Math.min(left, stack.getCount());
            stack.shrink(take);
            left -= take;
        }
        g.bets.put(p.getUUID(), new Game.Bet(target.getUUID().equals(g.white), amount));
        tell(p, "Đã cược " + amount + " kim cương cho " + target.getScoreboardName() + ".");
        return 1;
    }

    private static void give(ServerPlayer p, int diamonds) {
        tell(p, "Bạn nhận " + diamonds + " kim cương.");
        while (diamonds > 0) {
            ItemStack stack = new ItemStack(Items.DIAMOND, Math.min(64, diamonds));
            diamonds -= stack.getCount();
            p.getInventory().add(stack);
            if (!stack.isEmpty()) p.drop(stack, false);
        }
    }

    private static void pay(MinecraftServer server, UUID id, int diamonds) {
        ServerPlayer p = server.getPlayerList().getPlayer(id);
        if (p != null && !p.hasDisconnected()) give(p, diamonds);
        else store.owe(id, diamonds);
    }

    private static void refund(MinecraftServer server, Game g) {
        g.bets.forEach((id, b) -> store.owe(id, b.amount()));
        g.bets.clear();
    }

    /** Ghi Elo và chia tiền cược, chỉ một lần mỗi trận. */
    private static void settle(MinecraftServer server, Game g) {
        if (g.result == null || g.settled || g.black == null) return;
        g.settled = true;
        store.record(g.white, g.whiteName, g.black, g.blackName, g.score);
        boolean whiteWon = g.score == 1;
        int win = 0, lose = 0;
        for (Game.Bet b : g.bets.values()) {
            if (b.onWhite() == whiteWon) win += b.amount();
            else lose += b.amount();
        }
        for (var e : g.bets.entrySet()) {
            Game.Bet b = e.getValue();
            // Hòa hoặc không ai đoán đúng: hoàn tiền
            if (g.score == 0.5 || win == 0) pay(server, e.getKey(), b.amount());
            else if (b.onWhite() == whiteWon) pay(server, e.getKey(), b.amount() + lose * b.amount() / win);
        }
        g.bets.clear();
    }

    static void startPuzzle(ServerPlayer p) {
        int index = 0;
        while (index < Puzzle.ALL.size() - 1 && store.solved(p.getUUID(), index)) index++;
        // Đã giải hết thì chọn ngẫu nhiên, không thưởng thêm
        if (store.solved(p.getUUID(), index)) index = new Random().nextInt(Puzzle.ALL.size());
        GAMES.put(p.getUUID(), puzzleGame(p, index));
    }

    private static Game puzzleGame(ServerPlayer p, int index) {
        Puzzle puzzle = Puzzle.ALL.get(index);
        Game g = new Game(p.getUUID(), p.getScoreboardName(), null, "Câu đố " + (index + 1), null, 0);
        Board start = Board.fromFen(puzzle.fen());
        System.arraycopy(start.sq, 0, g.board.sq, 0, 64);
        g.board.castle = 0;
        g.puzzle = puzzle;
        g.puzzleIndex = index;
        g.movesLeft = puzzle.mateIn();
        return g;
    }

    private static void puzzleMove(MinecraftServer server, Game g, Board.Move m) {
        ServerPlayer p = server.getPlayerList().getPlayer(g.white);
        if (p == null) return;
        Board next = g.board.copy();
        next.apply(m);
        if (!Puzzle.mated(next, g.movesLeft - 1)) {
            tell(p, "Sai rồi, thử lại từ đầu!");
            GAMES.put(g.white, puzzleGame(p, g.puzzleIndex));
            return;
        }
        g.play(m);
        g.movesLeft--;
        if (g.result != null) {
            g.finish("Giải đúng!", 1);
            if (!store.solved(g.white, g.puzzleIndex)) {
                store.setSolved(g.white, g.puzzleIndex);
                give(p, g.puzzle.mateIn());
            }
        } else {
            g.play(Puzzle.defence(g.board, g.movesLeft, new Random()));
        }
    }
}
