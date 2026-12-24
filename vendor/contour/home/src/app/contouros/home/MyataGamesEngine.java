package app.contouros.home;

import java.util.Random;

/**
 * Pure host-testable engine for 3 interactive games with Myata (Yae Miko slyness + Mizuki care):
 * 1) Cipher Crack (4-digit unique code Mastermind / Быки и Коровы)
 * 2) Gomoku 9x9 (5-in-a-row tactical duel against heuristic AI)
 * 3) Truth or Glitch (witty interactive riddle quiz)
 */
final class MyataGamesEngine {
    static final int BOARD_N = 9;
    static final int EMPTY = 0;
    static final int PLAYER = 1;
    static final int MYATA = 2;

    static final class CipherResult {
        final int exact;
        final int misplaced;
        final boolean won;
        final String reaction;

        CipherResult(int exact, int misplaced, boolean won, String reaction) {
            this.exact = exact;
            this.misplaced = misplaced;
            this.won = won;
            this.reaction = reaction;
        }
    }

    static final class Riddle {
        final String prompt;
        final String[] options;
        final int answerIdx;
        final String winReply;
        final String loseReply;

        Riddle(String prompt, String[] options, int answerIdx, String winReply, String loseReply) {
            this.prompt = prompt;
            this.options = options;
            this.answerIdx = answerIdx;
            this.winReply = winReply;
            this.loseReply = loseReply;
        }
    }

    static final Riddle[] RIDDLES = {
        new Riddle(
            "Ты открыл шторку справа и свайпнул вверх, чтобы закрыть её. Куда тебя перенесёт в MintGlitchØS 2.0.0?",
            new String[] {"В уведомления", "Сразу назад на экран", "В меню перезагрузки"},
            1,
            "Точно~ Видишь, даже без подсказки запомнил. Мне нравится, когда всё работает чисто.",
            "Хм, старые привычки живучие~ Теперь в MintGlitchØS свайп вверх закрывает Панель сразу, без лишних экранов."
        ),
        new Riddle(
            "Если ты скажешь мне «не ставь будильник на 7 утра, передумал» — что я сделаю?",
            new String[] {"Поставлю на 7:00 назло", "Отменю и ничего не создам", "Перезагружу телефон"},
            1,
            "Правильно! Пошутить я люблю, но будить тебя в 7 утра после отмены — это уже не забота~",
            "Ну ты чего, я же не настолько коварная~ Защита от ложных срабатываний не даст поставить отменённый будильник."
        ),
        new Riddle(
            "Я загадала число, которое при умножении на себя даёт 49, но если его перевернуть — остаётся загадкой. Что это?",
            new String[] {"7", "9", "6"},
            0,
            "Семёрка. Шустрый ум — приятно иметь дело с достойным соперником~",
            "Эх, промахнулся~ Семь на семь — сорок девять. Отдохни чуть-чуть, а потом отыграешься!"
        ),
        new Riddle(
            "Как найти телефон, если он завалился за диван и на нём нет пропущенных вызовов?",
            new String[] {"Ждать пропущенный звонок", "Сказать «Мята, ты где?»", "Купить новый телефон"},
            1,
            "Верно! Позови меня — я сразу отзовусь громким перезвоном, без всяких пропущенных~",
            "Не угадал~ Теперь я слышу «Мята, ты где?» сразу, без пропущенных звонков. Попробуй как-нибудь!"
        ),
        new Riddle(
            "Что я делаю с частотами процессора, когда ты запускаешь тяжёлую игру?",
            new String[] {"Включаю энергосбережение", "Поднимаю частоты до максимума", "Отключаю Wi-Fi"},
            1,
            "Именно! Максимум мощности в игре и тихая экономия в лёгких чатах — без урезания функций системы.",
            "Хи-хи, ну нет же! Я поднимаю частоты на максимум, чтобы игра шла плавно, а не тормозила~"
        )
    };

    private MyataGamesEngine() { }

    static String generateSecretCode(Random rng) {
        int[] digits = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9};
        for (int i = digits.length - 1; i > 0; i--) {
            int j = rng.nextInt(i + 1);
            int tmp = digits[i];
            digits[i] = digits[j];
            digits[j] = tmp;
        }
        return "" + digits[0] + digits[1] + digits[2] + digits[3];
    }

    static CipherResult evaluateGuess(String secret, String guess) {
        if (secret == null || guess == null || secret.length() != 4 || guess.length() != 4) {
            return new CipherResult(0, 0, false, "Нужны ровно 4 цифры~ Попробуй ещё раз.");
        }
        int exact = 0;
        int misplaced = 0;
        for (int i = 0; i < 4; i++) {
            char g = guess.charAt(i);
            if (g == secret.charAt(i)) {
                exact++;
            } else if (secret.indexOf(g) >= 0) {
                misplaced++;
            }
        }
        boolean won = exact == 4;
        String react;
        if (won) {
            react = "Ого… взломал мой шифр! Признаю, ты сегодня на удивление проницателен~ Возьми минутку порадоваться победе.";
        } else if (exact >= 2) {
            react = "Ммм, горячо~ " + exact + " точно на месте и " + misplaced + " не там. Ещё чуть-чуть, и раскусишь меня.";
        } else if (exact + misplaced >= 2) {
            react = "Цифры рядом, но порядок ускользает: " + exact + " точных, " + misplaced + " со сдвигом. Не торопись, подумай спокойно.";
        } else {
            react = "Холодно~ (" + exact + " / " + misplaced + "). Ничего страшного — методом исключения ты быстро сузишь круг.";
        }
        return new CipherResult(exact, misplaced, won, react);
    }

    static int checkGomokuWinner(int[][] board) {
        int[][] dirs = {{1, 0}, {0, 1}, {1, 1}, {1, -1}};
        for (int r = 0; r < BOARD_N; r++) {
            for (int c = 0; c < BOARD_N; c++) {
                int p = board[r][c];
                if (p == EMPTY) continue;
                for (int d = 0; d < dirs.length; d++) {
                    int dr = dirs[d][0], dc = dirs[d][1];
                    int count = 1;
                    for (int k = 1; k < 5; k++) {
                        int nr = r + dr * k, nc = c + dc * k;
                        if (nr < 0 || nr >= BOARD_N || nc < 0 || nc >= BOARD_N || board[nr][nc] != p) break;
                        count++;
                    }
                    if (count >= 5) return p;
                }
            }
        }
        return EMPTY;
    }

    static boolean isBoardFull(int[][] board) {
        for (int r = 0; r < BOARD_N; r++) {
            for (int c = 0; c < BOARD_N; c++) {
                if (board[r][c] == EMPTY) return false;
            }
        }
        return true;
    }

    /** Smart heuristic Gomoku AI move returning packed (row * BOARD_N + col) or -1 if full. */
    static int chooseMyataMove(int[][] board) {
        int bestScore = -1;
        int bestPos = -1;
        for (int r = 0; r < BOARD_N; r++) {
            for (int c = 0; c < BOARD_N; c++) {
                if (board[r][c] != EMPTY) continue;
                int attack = evalCell(board, r, c, MYATA);
                int defend = evalCell(board, r, c, PLAYER);
                int centerBonus = 8 - (Math.abs(r - 4) + Math.abs(c - 4));
                int score = attack * 12 + defend * 10 + centerBonus;
                if (attack >= 10000) score = 999999; // immediate win
                else if (defend >= 10000) score = 500000; // block immediate win
                if (score > bestScore) {
                    bestScore = score;
                    bestPos = r * BOARD_N + c;
                }
            }
        }
        return bestPos;
    }

    private static int evalCell(int[][] b, int r, int c, int who) {
        int[][] dirs = {{1, 0}, {0, 1}, {1, 1}, {1, -1}};
        int total = 0;
        for (int d = 0; d < dirs.length; d++) {
            int dr = dirs[d][0], dc = dirs[d][1];
            int cnt = 1;
            int open = 0;
            for (int step = 1; step <= 4; step++) {
                int nr = r + dr * step, nc = c + dc * step;
                if (nr < 0 || nr >= BOARD_N || nc < 0 || nc >= BOARD_N) break;
                if (b[nr][nc] == who) cnt++;
                else { if (b[nr][nc] == EMPTY) open++; break; }
            }
            for (int step = 1; step <= 4; step++) {
                int nr = r - dr * step, nc = c - dc * step;
                if (nr < 0 || nr >= BOARD_N || nc < 0 || nc >= BOARD_N) break;
                if (b[nr][nc] == who) cnt++;
                else { if (b[nr][nc] == EMPTY) open++; break; }
            }
            if (cnt >= 5) return 10000;
            if (cnt == 4 && open >= 1) total += (open == 2 ? 4000 : 1200);
            else if (cnt == 3 && open >= 1) total += (open == 2 ? 600 : 140);
            else if (cnt == 2 && open == 2) total += 45;
            else if (cnt == 1 && open == 2) total += 4;
        }
        return total;
    }
}
