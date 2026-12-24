#!/system/bin/sh
# Fixed init service actions, never a command string supplied by the caller.
set -u
CMD="${1:-status}"
STATE=/data/misc/glitchos-root
STATUS_FILE="$STATE/root_status"
MODE_FILE="$STATE/root_mode"
LEGACY_MODE=/data/misc/glitchos/root_mode
KSUN_APK="/product/etc/glitchos/KernelSU-Next.apk"
MAGISK_APK="/product/etc/glitchos/Magisk.apk"
KSU_PARAM="/sys/module/kernelsu/parameters/enabled"
KSUD=/product/bin/ksud
USER_HELPER=/data/adb/ksud

write_status() {
    printf '%s\n' "$1" > "${STATUS_FILE}.tmp" &&
        chmod 0644 "${STATUS_FILE}.tmp" &&
        mv -f "${STATUS_FILE}.tmp" "$STATUS_FILE"
}

fail() {
    write_status "$1"
    exit 1
}

set_runtime() {
    printf '%s\n' "$1" > "$KSU_PARAM" && [ "$(cat "$KSU_PARAM")" = "$1" ]
}

save_mode() {
    printf '%s\n' "$1" > "${MODE_FILE}.tmp" &&
        chmod 0600 "${MODE_FILE}.tmp" &&
        mv -f "${MODE_FILE}.tmp" "$MODE_FILE"
}

read_mode() {
    file=$MODE_FILE
    if [ ! -e "$file" ] && [ ! -L "$file" ]; then file=$LEGACY_MODE; fi
    [ -f "$file" ] && [ ! -L "$file" ] || return 1
    case "$(stat -c '%u:%a:%h:%s' "$file")" in
        0:600:1:4|0:644:1:4) expected=ksu ;;
        0:600:1:5|0:644:1:5) expected=none ;;
        0:600:1:7|0:644:1:7) expected=magisk ;;
        *) return 1 ;;
    esac
    [ "$(cat "$file")" = "$expected" ] && printf '%s' "$expected"
}

drop_ksud() {
    rm -f "$USER_HELPER" && [ ! -e "$USER_HELPER" ] && [ ! -L "$USER_HELPER" ]
}

disable_ksu() {
    set_runtime N || fail ERR_KSU_SWITCH
    drop_ksud || fail ERR_KSUD_CLEANUP
}

start_ksu() {
    [ -f "$KSUN_APK" ] && [ -x "$KSUD" ] || fail ERR_NO_KSU_PAYLOAD
    # The kernel still validates the manager APK signature and the su allowlist.
    pm enable --user 0 com.rifsxd.ksunext >/dev/null 2>&1 ||
        pm install -r --user 0 "$KSUN_APK" >/dev/null 2>&1 || fail ERR_KSU_MANAGER
    pm disable-user --user 0 com.topjohnwu.magisk >/dev/null 2>&1 || true
    if ! (set -C; cat "$KSUD" > "$USER_HELPER") ||
            ! chmod 0755 "$USER_HELPER" || ! cmp -s "$KSUD" "$USER_HELPER"; then
        drop_ksud
        fail ERR_KSU_COPY
    fi
    if ! set_runtime Y || ! "$KSUD" post-fs-data 8>&- >/dev/null 2>&1 ||
            ! "$KSUD" boot-completed 8>&- >/dev/null 2>&1 ||
            [ "$(cat "$KSU_PARAM")" != Y ]; then
        disable_ksu
        fail ERR_KSU_BOOT
    fi
}

case "$CMD" in
    ksu|magisk|none)
        caller="${2:-}"
        case "$caller" in 1[0-9][0-9][0-9][0-9]) ;; *) exit 1 ;; esac
        identity=$(/system/bin/cmd package list packages --user 0 -s --uid "$caller" 2>/dev/null) || exit 1
        [ "$identity" = "package:app.contouros.home uid:$caller" ] || exit 1
        ;;
    boot_sync|screencap) ;;
    *) exit 1 ;;
esac
if [ "$CMD" != screencap ]; then
    umask 077
    exec 8>"$STATE/switch.lock"
    flock -x 8 || exit 1
fi

JOB=$STATE/mint_job
case "$CMD" in
  screencap)
    # perfd has verified the sender against the owner of the O_PATH descriptor.
    # Check the exact installed system package for the foreground user as well.
    exec 3>&1
    output=/proc/self/fd/3
    [ -f "$output" ] || exit 1
    owner=$(/system/bin/stat -Lc %u "$output") || exit 1
    case "$owner" in ''|*[!0-9]*|0) exit 1 ;; esac
    identity=$(/system/bin/cmd package list packages --user current -s --uid "$owner" 2>/dev/null) || exit 1
    [ "$identity" = "package:app.contouros.home uid:$owner" ] || exit 1
    # Only a non-sensitive acknowledgement may be written while the name exists.
    [ "$(/system/bin/stat -Lc %h "$output")" = 1 ] || exit 1
    # Open the writable descriptor before unlink. After READY, never reopen the
    # receiver by name. O_APPEND follows the new end after the app clears READY.
    exec 4>>"$output"
    printf 'MINT_UI_READY' >&4 || exit 1
    tries=0
    while [ "$(/system/bin/stat -Lc %h "$output")" != 0 ]; do
        [ "$tries" -lt 20 ] || exit 1
        tries=$((tries + 1))
        sleep 0.05
    done
    # Timeout cleanup can also unlink a file. Only the reader clears READY.
    [ "$(/system/bin/stat -Lc %s "$output")" = 0 ] || exit 1
    # FileWriter opens the pipe, not the deleted inode. Keep the success marker
    # on the producer side so even a successful cat cannot bless a failed dump.
    {
        /system/bin/timeout -k 0.25 4 /system/bin/uiautomator dump /proc/self/fd/1 2>/dev/null &&
            printf '\nMINT_UI_DONE\n'
    } 3>&- 4>&- | /system/bin/cat >&4 || exit 1
    exec 4>&-
    ;;

  ksu|none|magisk)
    [ ! -e "$JOB" ] && [ ! -L "$JOB" ] || fail ERR_RECOVERY_PENDING
    previous=$(read_mode) || fail ERR_ROOT_STATE
    # Prepare a question only. No pending state or changes to the running kernel.
    case "$previous:$CMD" in
      magisk:magisk) write_status OK_MAGISK_ACTIVE; exit ;;
      magisk:ksu) write_status ASK_RESTORE_K; exit ;;
      magisk:none) write_status ASK_RESTORE_N; exit ;;
      *:magisk) [ -f "$MAGISK_APK" ] || fail ERR_NO_MAGISK_PAYLOAD
                write_status ASK_INSTALL_M; exit ;;
    esac
    MODE=$CMD
    ;;

  boot_sync)
    disable_ksu
    MODE=$(read_mode) || MODE=none
    if [ -e "$JOB" ] || [ -L "$JOB" ]; then
        [ -f "$JOB" ] && [ ! -L "$JOB" ] &&
            [ "$(stat -c '%u:%g:%a:%h:%s' "$JOB")" = 0:0:600:1:4 ] || fail ERR_RECOVERY_UNCONFIRMED
        case "$(cat "$JOB")" in
            OK:M) MODE=magisk ;;
            OK:K) MODE=ksu ;;
            OK:N) MODE=none ;;
            # A failed transition does not grant KSU. Preserve the old preference.
            FAIL) rm -f "$JOB" || fail ERR_ROOT_STATE
                  fail ERR_RECOVERY_FAILED ;;
            *) fail ERR_RECOVERY_UNCONFIRMED ;;
        esac
        save_mode "$MODE" && rm -f "$JOB" || fail ERR_ROOT_STATE
    fi
    ;;
esac

disable_ksu
case "$MODE" in
    ksu)
        save_mode none || fail ERR_ROOT_STATE
        start_ksu
        save_mode ksu || { disable_ksu; fail ERR_ROOT_STATE; }
        write_status OK_KSU_ACTIVE
        ;;
    none)
        save_mode none || fail ERR_ROOT_STATE
        pm disable-user --user 0 com.rifsxd.ksunext >/dev/null 2>&1 || true
        pm disable-user --user 0 com.topjohnwu.magisk >/dev/null 2>&1 || true
        write_status OK_NONE_ACTIVE
        ;;
    magisk)
        save_mode magisk || fail ERR_ROOT_STATE
        pm disable-user --user 0 com.rifsxd.ksunext >/dev/null 2>&1 || true
        pm enable --user 0 com.topjohnwu.magisk >/dev/null 2>&1 ||
            pm install -r --user 0 "$MAGISK_APK" >/dev/null 2>&1 || fail ERR_MAGISK_MANAGER
        write_status OK_MAGISK_ACTIVE
        ;;
    *) fail ERR_ROOT_STATE ;;
esac
