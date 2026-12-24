package app.contouros.home;

import java.util.Random;

public final class MyataGamesEngineTest {
    public static void main(String[] args) {
        String code = MyataGamesEngine.generateSecretCode(new Random(42L));
        if (code.length() != 4) throw new AssertionError("Code must be 4 digits");
        MyataGamesEngine.CipherResult win = MyataGamesEngine.evaluateGuess(code, code);
        if (!win.won || win.exact != 4 || win.misplaced != 0)
            throw new AssertionError("Exact code must win");
        MyataGamesEngine.CipherResult partial = MyataGamesEngine.evaluateGuess("1234", "1490");
        if (partial.won || partial.exact != 1 || partial.misplaced != 1)
            throw new AssertionError("Expected 1 exact, 1 misplaced");

        int[][] board = new int[MyataGamesEngine.BOARD_N][MyataGamesEngine.BOARD_N];
        for (int c = 0; c < 4; c++) board[4][c] = MyataGamesEngine.PLAYER;
        int move = MyataGamesEngine.chooseMyataMove(board);
        if (move != 4 * MyataGamesEngine.BOARD_N + 4)
            throw new AssertionError("AI must block player 4-in-a-row at (4,4), got " + move);
        board[4][4] = MyataGamesEngine.PLAYER;
        if (MyataGamesEngine.checkGomokuWinner(board) != MyataGamesEngine.PLAYER)
            throw new AssertionError("5-in-a-row must win");
        System.out.println("PASS: MyataGamesEngine cipher + gomoku AI");
    }
}
