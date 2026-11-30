# Product additions for the LineageOS 22.2 fajita build.
PRODUCT_PACKAGES += \
    ContourHome \
    privapp-permissions-contourhome.xml \
    default-permissions-contourhome.xml \
    init.glitchos.rc \
    GlitchFrameworkOverlay \
    GlitchSystemUIOverlay
PRODUCT_PRODUCT_PROPERTIES += \
    ro.glitchos.home.version=0.11.0 \
    ro.glitchos.systemui_glitch=1

$(call inherit-product-if-exists, vendor/glitchos-prebuilts/prebuilts.mk)
