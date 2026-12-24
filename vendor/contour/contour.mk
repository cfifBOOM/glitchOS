# Product additions for MintGlitchØS 2.0.0 (OnePlus 6T fajita).
PRODUCT_PACKAGES += \
    ContourHome \
    privapp-permissions-contourhome.xml \
    default-permissions-contourhome.xml \
    init.glitchos.rc \
    glitchos_root_ctl.sh \
    MintCut-Regular.ttf \
    MintDot-Regular.ttf \
    mint_ksud \
    glitchos_perfd \
    GlitchFrameworkOverlay \
    GlitchSystemUIOverlay
PRODUCT_PRODUCT_PROPERTIES += \
    ro.glitchos.home.version=2.0.0 \
    ro.mintglitchos.brand=MintGlitchØS \
    ro.glitchos.systemui_glitch=1

$(call inherit-product-if-exists, vendor/glitchos-prebuilts/prebuilts.mk)

# Opt in only this A/B product. The packaged reference must follow final boot signing.
PRODUCT_COPY_FILES += vendor/contour/etc/mint41-enabled:$(TARGET_COPY_OUT_PRODUCT)/etc/glitchos/mint41/enabled
