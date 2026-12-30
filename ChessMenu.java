package com.example.chess;

import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Giao diện hoàn toàn phía server: client thấy một rương 9x6 + túi đồ (tổng 90 ô),
 * nhưng mọi ô đều là ô ảo nên đồ thật của người chơi không bị đụng tới.
 */
public final class ChessMenu extends AbstractContainerMenu {
    private static final int SIZE = 90;
    private static final String[] WHITE = {"", "iron_nugget", "iron_horse_armor", "bone", "quartz_block", "diamond", "nether_star"};
    private static final String[] BLACK = {"", "coal", "leather_horse_armor", "blaze_rod", "blackstone", "netherite_ingot", "wither_skeleton_skull"};
    private static final String[] NAMES = {"", "Tốt", "Mã", "Tượng", "Xe", "Hậu", "Vua"};

    private final SimpleContainer view = new SimpleContainer(SIZE);
    private final ServerPlayer player;
    private int selected = -1;
    private int promo = Board.QUEEN;
    private boolean confirmResign;
    private boolean choosingOpponent;
    private static final int[] TIMES = {0, 3, 5, 10};
    private int time = 0;
    /** khác null khi đang xem trận của người khác */
    private Game watching;
    private List<ServerPlayer> opponents = List.of();

    public ChessMenu(int id, ServerPlayer player) {
        this(id, player, null);
    }

    public ChessMenu(int id, ServerPlayer player, Game watching) {
        super(MenuType.GENERIC_9x6, id);
        this.watching = watching;
        this.player = player;
        for (int i = 0; i < SIZE; i++) addSlot(new Slot(view, i, 0, 0));
        render();
    }

    private static ItemStack icon(String item, String name) {
        ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(item)));
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return stack;
    }

    private void put(int slot, String item, String name) {
        view.setItem(slot, icon(item, name));
    }

    private Game current() {
        return watching != null ? watching : ChessMod.game(player);
    }

    public Game watching() {
        return watching;
    }

    public void render() {
        view.clearContent();
        Game game = current();
        if (game != null) renderGame(game);
        else if (choosingOpponent) renderOpponents();
        else renderModes();
        broadcastChanges();
    }

    private void renderModes() {
        String[] items = {"wooden_sword", "stone_sword", "iron_sword", "netherite_sword"};
        int[] slots = {19, 21, 23, 25};
        for (Bot bot : Bot.values())
            put(slots[bot.ordinal()], items[bot.ordinal()], "Đấu bot " + bot.label + " (Elo ~" + bot.elo + ")");
        put(40, "player_head", "Duel với người chơi");
        put(4, "clock", "Thời gian: " + (TIMES[time] == 0 ? "không giới hạn" : TIMES[time] + " phút") + " (bấm để đổi)");
        put(38, "book", "Câu đố chiếu hết");
        put(42, "gold_ingot", "Bảng xếp hạng Elo");
    }

    private void renderOpponents() {
        opponents = player.level().getServer().getPlayerList().getPlayers().stream()
                .filter(p -> p != player).limit(45).toList();
        for (int i = 0; i < opponents.size(); i++)
            put(i, "player_head", "Thách đấu " + opponents.get(i).getScoreboardName());
        put(49, "arrow", opponents.isEmpty() ? "Chưa có ai khác online - quay lại" : "Quay lại");
    }

    private boolean playsBlack() {
        Game game = current();
        return game != null && player.getUUID().equals(game.black);
    }

    private void renderGame(Game game) {
        List<Board.Move> moves = selected >= 0 && game.isTurn(player.getUUID()) ? game.board.legalMoves() : List.of();
        for (int row = 0; row < 8; row++) {
            for (int col = 0; col < 8; col++) {
                int s = playsBlack() ? 63 - (row * 8 + col) : row * 8 + col;
                int slot = row * 9 + col;
                int piece = game.board.sq[s];
                String coord = "" + (char) ('a' + s % 8) + (8 - s / 8);
                boolean target = moves.stream().anyMatch(m -> m.from() == selected && m.to() == s);
                boolean wasLast = game.last != null && (game.last.from() == s || game.last.to() == s);
                if (piece != 0) {
                    int t = Math.abs(piece);
                    String mark = s == selected ? "▶ " : target ? "✖ ĂN " : "";
                    put(slot, (piece > 0 ? WHITE : BLACK)[t],
                            mark + NAMES[t] + (piece > 0 ? " trắng " : " đen ") + coord);
                    if (s == selected || target)
                        view.getItem(slot).set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
                } else {
                    String color = target ? "lime" : wasLast ? "yellow" : (s / 8 + s % 8) % 2 == 0 ? "white" : "gray";
                    put(slot, color + "_stained_glass_pane", coord);
                }
            }
        }
        String turn = game.result != null ? game.result
                : (game.board.whiteTurn ? "Lượt Trắng: " + game.whiteName : "Lượt Đen: " + game.blackName)
                + (game.board.inCheck(game.board.whiteTurn) ? " (CHIẾU!)" : "");
        put(8, "clock", turn);
        if (game.puzzle != null)
            put(35, "book", "Chiếu hết trong " + game.movesLeft + " nước");
        else
            put(35, "compass", game.clock());
        put(17, "paper", game.whiteName + " (trắng) vs " + game.blackName + " (đen)");
        put(26, WHITE[promo], "Phong cấp thành: " + NAMES[promo] + " (bấm để đổi)");
        if (watching != null) {
            put(26, "diamond", "Cược: /chess bet " + game.whiteName + " <số kim cương>");
            put(53, "barrier", "Thoát xem");
            return;
        }
        put(53, "barrier", game.puzzle != null ? (game.result != null ? "Câu tiếp theo" : "Bỏ câu đố")
                : game.result != null ? "Ván mới" : confirmResign ? "Bấm lần nữa để ĐẦU HÀNG" : "Đầu hàng");
    }

    @Override
    public void clicked(int slot, int button, ContainerInput input, Player who) {
        // Không gọi super: không ai lấy được vật phẩm ra khỏi bàn cờ
        if (input == ContainerInput.PICKUP && slot >= 0 && slot < SIZE) handle(slot);
        if (player.containerMenu == this) {
            render();
            sendAllDataToRemote();
        }
    }

    private void handle(int slot) {
        if (watching != null) {
            if (slot == 53) player.closeContainer();
            return;
        }
        Game game = ChessMod.game(player);
        if (game == null) {
            if (choosingOpponent) {
                if (slot == 49) choosingOpponent = false;
                else if (slot < opponents.size()) {
                    ChessMod.challenge(player, opponents.get(slot), TIMES[time]);
                    player.closeContainer();
                }
            } else if (slot == 4) {
                time = (time + 1) % TIMES.length;
            } else if (slot == 38) {
                ChessMod.startPuzzle(player);
            } else if (slot == 42) {
                ChessMod.showTop(player);
                player.closeContainer();
            } else if (slot == 40) {
                choosingOpponent = true;
            } else {
                int[] slots = {19, 21, 23, 25};
                for (Bot bot : Bot.values())
                    if (slots[bot.ordinal()] == slot) ChessMod.startBot(player, bot, TIMES[time]);
            }
            return;
        }
        if (slot == 53) {
            if (game.puzzle != null) {
                boolean done = game.result != null;
                ChessMod.leave(player);
                if (done) ChessMod.startPuzzle(player);
            } else if (game.result != null) ChessMod.leave(player);
            else if (confirmResign) ChessMod.resign(player);
            selected = -1;
            confirmResign = game.result == null && !confirmResign;
            return;
        }
        confirmResign = false;
        if (slot == 26) {
            promo = promo == Board.KNIGHT ? Board.QUEEN : promo - 1;
            return;
        }
        int row = slot / 9, col = slot % 9;
        if (col > 7 || row > 7 || !game.isTurn(player.getUUID())) return;
        int s = playsBlack() ? 63 - (row * 8 + col) : row * 8 + col;
        for (Board.Move m : game.board.legalMoves()) {
            if (m.from() == selected && m.to() == s && (m.promo() == 0 || m.promo() == promo)) {
                selected = -1;
                ChessMod.move(player.level().getServer(), game, m);
                return;
            }
        }
        boolean own = game.board.sq[s] != 0 && (game.board.sq[s] > 0) == game.board.whiteTurn;
        selected = own ? s : -1;
    }

    @Override
    public void removed(Player who) {
        super.removed(who);
        // Xóa "quân cờ ma" mà client đã vẽ lên túi đồ
        player.inventoryMenu.sendAllDataToRemote();
    }

    @Override
    public ItemStack quickMoveStack(Player who, int slot) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player who) {
        return true;
    }
}
