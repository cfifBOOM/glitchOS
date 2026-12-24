#!/bin/bash
# Existing fajita checkout only. This script builds files and never flashes a device.
set -euo pipefail
project_dir=$(cd "$(dirname "$0")/.." && pwd)
tree=${GLITCHOS_ANDROID_TREE:-"$(dirname "$project_dir")/lineage"}
# Keep the Linux lock open for the entire build, including source sync.
source "$project_dir/tools/Check-RomResources.sh"
if [[ "${1:-}" == "check" ]]; then exit 0; fi
export OUT_DIR=${OUT_DIR:-"$(dirname "$tree")/out/fajita"}
export TMPDIR="$OUT_DIR/tmp"
mkdir -p "$TMPDIR"
export TARGET_PRODUCT=lineage_fajita TARGET_BUILD_VARIANT=userdebug TARGET_RELEASE=bp1a
export LINEAGE_BUILD=fajita INLINE_KERNEL_BUILDING=true
export SOONG_GOMEMLIMIT=${SOONG_GOMEMLIMIT:-10GiB} SOONG_GOGC=${SOONG_GOGC:-40}
# Match Lineage's envsetup: kernel.mk uses this separately from Soong's Clang.
export LLVM_AOSP_PREBUILTS_VERSION
LLVM_AOSP_PREBUILTS_VERSION=$(python3 "$tree/build/soong/scripts/get_clang_version.py" "$tree/build/soong/cc/config/global.go")
test -x "$tree/prebuilts/clang/host/linux-x86/$LLVM_AOSP_PREBUILTS_VERSION/bin/clang"

case "${1:-modules}" in
  ui) targets=(ContourHome Settings SystemUI TrebuchetQuickStep MintCut-Regular.ttf MintDot-Regular.ttf) ;;
  modules) targets=(recovery uncrypt SystemUI Settings Updater LineageParts LineageSetupWizard services com.android.resolv GlitchFrameworkOverlay GlitchSystemUIOverlay ContourHome libglitchos_vosk_jni libglitchos_vpn_jni libvosk privapp-permissions-contourhome.xml default-permissions-contourhome.xml init.glitchos.rc glitchos_root_ctl.sh MintDot-Regular.ttf MintCut-Regular.ttf glitchos_perfd mint_ksud Brave Jelly Phonesky GmsCore GoogleServicesFramework GoogleContactsSyncAdapter bootanimation.zip KernelSU-Next.apk Magisk.apk vosk-model-small-ru-0.22.zip AyuGram.apk ReVanced-GmsCore.apk NonRoot-RVX.apk revanced-module.zip TrebuchetQuickStep bootimage) ;;
  ota)
    version=$(python3 -c 'import sys, xml.etree.ElementTree as ET; print(ET.parse(sys.argv[1]).getroot().attrib["{http://schemas.android.com/apk/res/android}versionName"])' "$project_dir/vendor/contour/home/AndroidManifest.xml")
    export GLITCHOS_VERSION="$version"
    export TARGET_UNOFFICIAL_BUILD_ID="MintGlitchOS-$version"
    export LINEAGE_VERSION_APPEND_TIME_OF_DAY=true
    targets=(bacon)
    ;;
  *) echo "Usage: $0 [check|ui|modules|ota]" >&2; exit 2 ;;
esac

test -f "$tree/device/oneplus/fajita/lineage_fajita.mk"
test -f "$tree/vendor/lineage-priv/keys/testkey.x509.pem"
test -f "$tree/vendor/lineage-priv/keys/testkey.pk8"
git -C "$tree/build/make" apply --reverse --check "$project_dir/patches/lineage-22.2-glitchos-mint41-images.patch"
git -C "$tree/frameworks/base" apply --reverse --check "$project_dir/patches/lineage-22.2-glitchos-mint41-service.patch"
git -C "$tree/bootable/recovery" apply --reverse --check "$project_dir/patches/lineage-22.2-glitchos-mint41-recovery.patch"
git -C "$tree/build/soong" apply --reverse --check "$project_dir/patches/soong-optional-memory-limit.patch"
git -C "$tree/packages/apps/Trebuchet" apply --reverse --check "$project_dir/patches/lineage-22.2-sole-home.patch"
git -C "$tree/frameworks/base" apply --reverse --check "$project_dir/patches/lineage-22.2-glitchos-dual-shade.patch"
git -C "$tree/frameworks/base" apply --reverse --check "$project_dir/patches/lineage-22.2-glitchos-systemui-glitch.patch"
git -C "$tree/frameworks/base" apply --reverse --check "$project_dir/patches/lineage-22.2-glitchos-theme.patch"
git -C "$tree/frameworks/base" apply --reverse --check "$project_dir/patches/lineage-22.2-glitchos-control-center.patch"
git -C "$tree/frameworks/base" apply --reverse --check "$project_dir/patches/lineage-22.2-glitchos-care-grants.patch"
git -C "$tree/frameworks/base" apply --reverse --check "$project_dir/patches/lineage-22.2-glitchos-cache-guard.patch"
git -C "$tree/packages/modules/DnsResolver" apply --reverse --check "$project_dir/patches/lineage-22.2-glitchos-hosts-blocker.patch"
git -C "$tree/device/oneplus/fajita" apply --reverse --check "$project_dir/patches/lineage-22.2-glitchos-fajita-sepolicy.patch"
git -C "$tree/device/lineage/sepolicy" apply --reverse --check "$project_dir/patches/lineage-22.2-glitchos-recovery-policy.patch"
git -C "$tree/lineage-sdk" apply --reverse --check "$project_dir/patches/lineage-22.2-glitchos-rebrand-sdk.patch"
git -C "$tree/packages/apps/Updater" apply --reverse --check "$project_dir/patches/lineage-22.2-glitchos-rebrand-updater.patch"
git -C "$tree/packages/apps/Settings" apply --reverse --check "$project_dir/patches/lineage-22.2-glitchos-rebrand-settings.patch"
git -C "$tree/packages/apps/LineageParts" apply --reverse --check "$project_dir/patches/lineage-22.2-glitchos-rebrand-parts.patch"
git -C "$tree/packages/apps/SetupWizard" apply --reverse --check "$project_dir/patches/lineage-22.2-glitchos-rebrand-setupwizard.patch"
git -C "$tree/vendor/lineage" apply --reverse --check "$project_dir/patches/lineage-22.2-glitchos-vendor-rebrand-debloat.patch"
git -C "$tree/build/make" apply --reverse --check "$project_dir/patches/lineage-22.2-glitchos-aosp-debloat.patch"
git -C "$tree/bootable/recovery" apply --reverse --check "$project_dir/patches/lineage-22.2-glitchos-recovery.patch"
test -d "$tree/kernel/oneplus/sdm845/KernelSU-Next/kernel"
git -C "$tree/kernel/oneplus/sdm845" apply --reverse --check "$project_dir/patches/lineage-22.2-glitchos-kernel-ksun.patch"
git -C "$tree/kernel/oneplus/sdm845/KernelSU-Next" apply --reverse --check "$project_dir/patches/lineage-22.2-glitchos-ksun-runtime.patch"
python3 "$project_dir/tools/Configure-Home.py" --tree "$tree"
cd "$tree"
build/soong/soong_ui.bash --make-mode -j2 "${targets[@]}"
python3 "$project_dir/tools/Check-BuiltHome.py" "$tree" "$OUT_DIR"
