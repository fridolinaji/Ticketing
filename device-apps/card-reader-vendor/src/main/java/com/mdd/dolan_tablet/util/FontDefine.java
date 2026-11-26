package com.mdd.dolan_tablet.util;

/**
 * ⭐ Stub konstanta untuk `com.medicom.organicdrv.OrganicDriver`.
 *
 * ⭐ Class asli milik vendor app (`com.mdd.dolan_tablet`) tidak ikut
 *   di-port karena hanya berisi konstanta font untuk **perintah printer**
 *   (mode DESFIRE/thermal printer), yang TIDAK dipakai reader MIFARE USB.
 *
 * Nilai `FONT_64PX_HEIGHT_UNDERLINE` diambil dari decompile vendor.
 */
public final class FontDefine {

    private FontDefine() {
    }

    /** Konstanta font 64px height + underline (dipakai payload printer). */
    public static final byte FONT_64PX_HEIGHT_UNDERLINE = 0;
}
