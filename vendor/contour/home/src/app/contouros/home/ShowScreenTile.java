package app.contouros.home;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.StatusBarManager;
import android.content.ComponentName;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

/** One deliberate share. SystemUI owns placement, the lock screen and the add-tile prompt. */
public final class ShowScreenTile extends TileService {
    static void requestPlacement(Activity owner) {
        String fallback = "Добавь «Показать экран Мяте» через редактирование плиток в шторке.";
        if (Build.VERSION.SDK_INT >= 33) {
            StatusBarManager manager = owner.getSystemService(StatusBarManager.class);
            if (manager != null) {
                try {
                    manager.requestAddTileService(new ComponentName(owner, ShowScreenTile.class),
                            owner.getString(R.string.mint_screen_tile),
                            Icon.createWithResource(owner, R.drawable.ic_mint_screen),
                            owner.getMainExecutor(), result -> {
                                String text = result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED
                                        ? "Плитка добавлена."
                                        : result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED
                                        ? "Плитка уже в панели." : fallback;
                                Toast.makeText(owner, text, Toast.LENGTH_SHORT).show();
                            });
                    return;
                } catch (RuntimeException ignored) { }
            }
        }
        Toast.makeText(owner, fallback, Toast.LENGTH_LONG).show();
    }

    @Override public void onStartListening() {
        super.onStartListening();
        Tile tile = getQsTile();
        if (tile == null) return;
        tile.setLabel(getString(R.string.mint_screen_tile));
        tile.setSubtitle("Только на телефоне");
        tile.setState(Tile.STATE_INACTIVE);
        tile.updateTile();
    }

    @Override public void onClick() {
        super.onClick();
        if (isLocked()) unlockAndRun(this::confirm);
        else confirm();
    }

    private void confirm() {
        if (isLocked()) return;
        if (!ChoiceProfile.isAiEnabled(this) || !DialogModel.installed(this)) {
            Toast.makeText(this, "Нужна включённая Мята с моделью на телефоне.", Toast.LENGTH_LONG).show();
            return;
        }
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Показать экран Мяте?")
                .setMessage("Телефон сделает разовый снимок. Мята получит текст с экрана только для следующего вопроса. ПК и облако не используются.")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Показать", (d, w) -> {
                    if (!isLocked()) ScreenContextCapture.captureAndOpenMyata(this);
                }).create();
        showDialog(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setFilterTouchesWhenObscured(true);
    }
}
