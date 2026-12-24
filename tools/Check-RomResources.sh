#!/bin/bash
# Sourced by Build-Rom.sh. Standalone probes only check Linux, never call back into Windows.
set -euo pipefail
glitch_probe=build
if [[ ${BASH_SOURCE[0]} == "$0" ]]; then
    case "${1:-}" in
        --probe) glitch_probe=start ;;
        --running) glitch_probe=running ;;
        '') ;;
        *) exit 2 ;;
    esac
fi

# An existing Qwen session monitors real workers only. A competing preflight must not stop it.
if [[ $glitch_probe != running ]]; then
    exec {glitch_build_fd}>>"$HOME/.glitchos-fajita-build.lock"
    if ! flock -n "$glitch_build_fd"; then
        echo 'Build deferred: another build holds the Linux lock.' >&2
        exit 75
    fi
fi
command -v pgrep >/dev/null
glitch_idle() {
    local rc=0
    pgrep "$@" >/dev/null || rc=$?
    case $rc in
        0) echo 'Build deferred: local inference or compilation already active.' >&2; exit 75 ;;
        1) ;;
        *) echo "Cannot verify Linux workers ($rc)." >&2; exit 1 ;;
    esac
}
glitch_idle -x 'llama-server|llama-cli|llama-bench|llama-run|soong_ui|soong_build|ninja|ckati|clang|clang\+\+|rustc'
glitch_idle -f '^([^ ]*/)?ollama[[:space:]]+runner([[:space:]]|$)'
if [[ $glitch_probe != build ]]; then exit 0; fi

# A native WSL launch also checks the Windows reservation. The Windows wrapper owns it already.
if [[ -f /mnt/g/glitchOS/tools/qwen-local/Compute-Guard.ps1 && $(< /proc/sys/kernel/osrelease) == *[Mm]icrosoft* ]]; then
    check_windows="Set-StrictMode -Version Latest; \$ErrorActionPreference='Stop'; . 'G:\glitchOS\tools\qwen-local\Compute-Guard.ps1'; "
    if [[ ${GLITCHOS_WINDOWS_LOCKED:-} != 1 ]]; then
        check_windows+='try { $lease=Enter-GlitchCompute } catch { Write-Output $_.Exception.Message; exit 75 }; $lease.Dispose(); '
    fi
    /mnt/c/Windows/System32/WindowsPowerShell/v1.0/powershell.exe -NoLogo -NoProfile -NonInteractive \
        -WindowStyle Hidden -ExecutionPolicy RemoteSigned -Command "${check_windows}Assert-FajitaModelIdle" </dev/null
fi
echo "ROM preflight passed: no detected model or competing build."
