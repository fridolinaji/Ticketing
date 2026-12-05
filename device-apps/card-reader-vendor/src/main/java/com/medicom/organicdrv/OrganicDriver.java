package com.medicom.organicdrv;

import android.os.RemoteException;
import com.mdd.dolan_tablet.util.FontDefine;
import java.io.IOException;

public class OrganicDriver {
    /**
     * Mask byte jadi unsigned (0..255).
     *
     * PENTING: jangan pakai {@code kotlin.UByte.MAX_VALUE} di sini. Konstanta itu
     * bertipe {@code Byte} = -1, jadi {@code b & UByte.MAX_VALUE} = identitas dan
     * byte 0xFF tetap -1 (nilai status jadi salah).
     * Bytecode APK vendor asli memakai {@code and-int/lit16 v, v, #int 255}
     * (atau {@code const/16 v0, #255} + {@code and-int/2addr}).
     */
    private static final int UNSIGNED_BYTE_MASK = 0xFF;

    public static int CARDTYPE_DESFIRE = 1;
    public static int CARDTYPE_JAVA = 0;
    public static int CARDTYPE_MIFARE = 2;
    public static int CARDTYPE_UNKNOWN = 255;
    public static final int ERROR_CARD_TYPE = 20482;
    public static final int ERROR_MIFARE_AUTH = 20481;
    public static final int ERROR_MIFARE_LOADKEY = 20480;
    public static final int ERROR_MIFARE_READ = 20485;
    public static final int ERROR_MIFARE_WRITE = 20486;
    public static final int ERROR_NONE = 0;
    public static final int ERROR_REQUEST_DATA = 20483;
    public static final int ERROR_REQUEST_LOGOUT = 20484;
    public static final int ORGANIC_CL = 255;
    public static final int ORGANIC_EXTERNAL_MASK = 16;
    public static final int ORGANIC_IC = 15;
    public static final int ORGANIC_IC1 = 14;
    public static final int ORGANIC_IC2 = 13;
    public static final int ORGANIC_SAM1 = 0;
    public static final int ORGANIC_SAM2 = 1;
    public static final int ORGANIC_SAM3 = 2;
    public static final int ORGANIC_SAM4 = 3;
    public static final int RAEDER_ERROR_GENERAL = 4351;
    public static final int RAEDER_ERROR_TIMEOUT = 4100;
    public static final int RAEDER_ERROR_UNKNOWN = 65534;
    public static final byte key_typeA = 65;
    public static final byte key_typeB = 64;
    private final int DESFIRE_HW_TIMEOUT = 255;
    private final int DESFIRE_ADDITIONAL_FRAME = OrganicInterface.DESFIRE_ADDITIONAL_FRAME;
    private final int DESFIRE_RESULT_OK = 0;
    protected boolean support_bca_extended = false;
    public HalInterface HAL = null;

    protected void bindHAL(HalInterface halInterface) {
        this.HAL = halInterface;
    }

    private int apduResultCode(byte[] bArr) {
        // ⭐ Mask byte terakhir SENGAJA tidak di-mask: bytecode vendor asli
        //   (`and-int/lit16 v0,v0,#255` -> `shl 8` -> `add-int/2addr v0, v3`)
        //   hanya memask byte SW1. Bytecode vendor = kontrak runtime.
        return ((bArr[bArr.length - 2] & UNSIGNED_BYTE_MASK) << 8) + bArr[bArr.length - 1];
    }

    private int desfireApduResultCode(byte[] bArr) {
        return bArr[bArr.length - 1] & UNSIGNED_BYTE_MASK;
    }

    public boolean hasExtendedBCAcmd() {
        return this.support_bca_extended;
    }

    public int desfireSelectAid(byte[] bArr) throws RemoteException, IOException {
        byte[] bArrDesfireSendApdu = this.HAL.desfireSendApdu(new byte[]{FontDefine.FONT_64PX_HEIGHT_UNDERLINE, 90, 0, 0, 3, bArr[2], bArr[1], bArr[0], 0});
        if (bArrDesfireSendApdu == null) {
            return 255;
        }
        if (bArrDesfireSendApdu[bArrDesfireSendApdu.length - 2] == -111) {
            return desfireApduResultCode(bArrDesfireSendApdu);
        }
        return apduResultCode(bArrDesfireSendApdu);
    }

    public int desfireRequestKey(byte b, byte[] bArr) throws RemoteException, IOException {
        byte[] bArrDesfireSendApdu = this.HAL.desfireSendApdu(new byte[]{FontDefine.FONT_64PX_HEIGHT_UNDERLINE, 10, 0, 0, 1, b, 0});
        int i = 255;
        if (bArrDesfireSendApdu != null && (i = 255 & bArrDesfireSendApdu[bArrDesfireSendApdu.length - 1]) == 175) {
            System.arraycopy(bArrDesfireSendApdu, 0, bArr, 0, bArr.length);
        }
        return i;
    }

    public int desfireAuthenticate(byte[] bArr, byte[] bArr2) throws RemoteException, IOException {
        byte[] bArr3 = {FontDefine.FONT_64PX_HEIGHT_UNDERLINE, -81, 0, 0, 16, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
        System.arraycopy(bArr, 0, bArr3, 5, bArr.length);
        byte[] bArrDesfireSendApdu = this.HAL.desfireSendApdu(bArr3);
        if (bArrDesfireSendApdu == null) {
            return 255;
        }
        if (bArrDesfireSendApdu[bArrDesfireSendApdu.length - 2] == -111) {
            int iDesfireApduResultCode = desfireApduResultCode(bArrDesfireSendApdu);
            if (iDesfireApduResultCode != 0) {
                return iDesfireApduResultCode;
            }
            System.arraycopy(bArrDesfireSendApdu, 0, bArr2, 0, bArr2.length);
            return iDesfireApduResultCode;
        }
        return apduResultCode(bArrDesfireSendApdu);
    }

    public int desfireReadData(byte b, int i, int i2, byte[] bArr) throws RemoteException, IOException {
        byte[] bArr2 = {FontDefine.FONT_64PX_HEIGHT_UNDERLINE, -67, 0, 0, 7, b, 0, 0, 0, 0, 0, 0, 0};
        byte[] bArr3 = {FontDefine.FONT_64PX_HEIGHT_UNDERLINE, -81, 0, 0, 0};
        bArr2[6] = (byte) i;
        bArr2[7] = (byte) (i >> 8);
        bArr2[8] = (byte) (i >> 16);
        bArr2[9] = (byte) i2;
        bArr2[10] = (byte) (i2 >> 8);
        bArr2[11] = (byte) (i2 >> 16);
        byte[] bArrDesfireSendApdu = this.HAL.desfireSendApdu(bArr2);
        if (bArrDesfireSendApdu == null) {
            return 255;
        }
        if (bArrDesfireSendApdu[bArrDesfireSendApdu.length - 2] == -111) {
            int iDesfireApduResultCode = desfireApduResultCode(bArrDesfireSendApdu);
            if (iDesfireApduResultCode == 0) {
                System.arraycopy(bArrDesfireSendApdu, 0, bArr, 0, bArr.length);
                return iDesfireApduResultCode;
            }
            if (iDesfireApduResultCode != 175) {
                return iDesfireApduResultCode;
            }
            byte[] bArrDesfireSendApdu2 = this.HAL.desfireSendApdu(bArr3);
            int iDesfireApduResultCode2 = desfireApduResultCode(bArrDesfireSendApdu2);
            if (iDesfireApduResultCode2 != 0) {
                return iDesfireApduResultCode2;
            }
            System.arraycopy(bArrDesfireSendApdu2, 0, bArr, 0, bArr.length);
            return iDesfireApduResultCode2;
        }
        return apduResultCode(bArrDesfireSendApdu);
    }

    public int desfireReadRecord(byte b, int i, int i2, byte[] bArr, int[] iArr) throws RemoteException, IOException {
        int i3 = 0;
        byte[] bArr2 = {FontDefine.FONT_64PX_HEIGHT_UNDERLINE, -69, 0, 0, 7, b, 0, 0, 0, 0, 0, 0, 0};
        byte[] bArr3 = {FontDefine.FONT_64PX_HEIGHT_UNDERLINE, -81, 0, 0, 0};
        bArr2[6] = (byte) i;
        bArr2[7] = (byte) (i >> 8);
        bArr2[8] = (byte) (i >> 16);
        bArr2[9] = (byte) i2;
        bArr2[10] = (byte) (i2 >> 8);
        bArr2[11] = (byte) (i2 >> 16);
        byte[] bArrDesfireSendApdu = this.HAL.desfireSendApdu(bArr2);
        int i4 = 255;
        if (bArrDesfireSendApdu == null) {
            return 255;
        }
        if (bArrDesfireSendApdu[bArrDesfireSendApdu.length - 2] == -111) {
            int iDesfireApduResultCode = desfireApduResultCode(bArrDesfireSendApdu);
            int length = 0;
            while (true) {
                if (iDesfireApduResultCode != 175) {
                    i4 = iDesfireApduResultCode;
                    break;
                }
                System.arraycopy(bArrDesfireSendApdu, 0, bArr, length, bArrDesfireSendApdu.length - 2);
                length += bArrDesfireSendApdu.length - 2;
                bArrDesfireSendApdu = this.HAL.desfireSendApdu(bArr3);
                if (bArrDesfireSendApdu == null) {
                    break;
                }
                iDesfireApduResultCode = desfireApduResultCode(bArrDesfireSendApdu);
            }
            if (i4 == 0 && bArrDesfireSendApdu.length > 2) {
                System.arraycopy(bArrDesfireSendApdu, 0, bArr, length, bArrDesfireSendApdu.length - 2);
                length += bArrDesfireSendApdu.length - 2;
            }
            if (length > 0) {
                iArr[0] = length;
            } else {
                i3 = i4;
            }
            return i3;
        }
        return apduResultCode(bArrDesfireSendApdu);
    }

    public int desfireGetValue(byte b, int[] iArr) throws RemoteException, IOException {
        byte[] bArrDesfireSendApdu = this.HAL.desfireSendApdu(new byte[]{FontDefine.FONT_64PX_HEIGHT_UNDERLINE, 108, 0, 0, 1, b, 0});
        if (bArrDesfireSendApdu == null) {
            return 255;
        }
        if (bArrDesfireSendApdu[bArrDesfireSendApdu.length - 2] == -111) {
            int iDesfireApduResultCode = desfireApduResultCode(bArrDesfireSendApdu);
            if (iDesfireApduResultCode == 0) {
                iArr[0] = (bArrDesfireSendApdu[0] & UNSIGNED_BYTE_MASK) + ((bArrDesfireSendApdu[1] & UNSIGNED_BYTE_MASK) << 8) + ((bArrDesfireSendApdu[2] & UNSIGNED_BYTE_MASK) << 16) + ((bArrDesfireSendApdu[3] & UNSIGNED_BYTE_MASK) << 24);
            }
            return iDesfireApduResultCode;
        }
        return apduResultCode(bArrDesfireSendApdu);
    }

    public int desfireDebit(byte b, int i) throws RemoteException, IOException {
        byte[] bArr = {FontDefine.FONT_64PX_HEIGHT_UNDERLINE, -36, 0, 0, 5, b, 0, 0, 0, 0, 0};
        bArr[6] = (byte) i;
        bArr[7] = (byte) (i >> 8);
        bArr[8] = (byte) (i >> 16);
        bArr[9] = (byte) (i >> 24);
        byte[] bArrDesfireSendApdu = this.HAL.desfireSendApdu(bArr);
        if (bArrDesfireSendApdu == null) {
            return 255;
        }
        if (bArrDesfireSendApdu[bArrDesfireSendApdu.length - 2] == -111) {
            return desfireApduResultCode(bArrDesfireSendApdu);
        }
        return apduResultCode(bArrDesfireSendApdu);
    }

    public int desfireWriteRecord(byte b, int i, int i2, byte[] bArr) throws RemoteException, IOException {
        byte[] bArr2 = new byte[i2 + 13];
        System.arraycopy(new byte[]{FontDefine.FONT_64PX_HEIGHT_UNDERLINE, 59, 0, 0}, 0, bArr2, 0, 4);
        bArr2[4] = (byte) (i2 + 7);
        bArr2[5] = b;
        bArr2[6] = (byte) i;
        bArr2[7] = (byte) (i >> 8);
        bArr2[8] = (byte) (i >> 16);
        bArr2[9] = (byte) i2;
        bArr2[10] = (byte) (i2 >> 8);
        bArr2[11] = (byte) (i2 >> 16);
        System.arraycopy(bArr, 0, bArr2, 12, i2);
        byte[] bArrDesfireSendApdu = this.HAL.desfireSendApdu(bArr2);
        if (bArrDesfireSendApdu == null) {
            return 255;
        }
        if (bArrDesfireSendApdu[bArrDesfireSendApdu.length - 2] == -111) {
            return desfireApduResultCode(bArrDesfireSendApdu);
        }
        return apduResultCode(bArrDesfireSendApdu);
    }

    public int desfireWriteData(byte b, int i, int i2, byte[] bArr) throws RemoteException, IOException {
        byte[] bArr2 = new byte[i2 + 13];
        System.arraycopy(new byte[]{FontDefine.FONT_64PX_HEIGHT_UNDERLINE, 61, 0, 0}, 0, bArr2, 0, 4);
        bArr2[4] = (byte) (i2 + 7);
        bArr2[5] = b;
        bArr2[6] = (byte) i;
        bArr2[7] = (byte) (i >> 8);
        bArr2[8] = (byte) (i >> 16);
        bArr2[9] = (byte) i2;
        bArr2[10] = (byte) (i2 >> 8);
        bArr2[11] = (byte) (i2 >> 16);
        System.arraycopy(bArr, 0, bArr2, 12, i2);
        byte[] bArrDesfireSendApdu = this.HAL.desfireSendApdu(bArr2);
        if (bArrDesfireSendApdu == null) {
            return 255;
        }
        if (bArrDesfireSendApdu[bArrDesfireSendApdu.length - 2] == -111) {
            return desfireApduResultCode(bArrDesfireSendApdu);
        }
        return apduResultCode(bArrDesfireSendApdu);
    }

    public int desfireCommitTransaction() throws RemoteException, IOException {
        byte[] bArrDesfireSendApdu = this.HAL.desfireSendApdu(new byte[]{FontDefine.FONT_64PX_HEIGHT_UNDERLINE, -57, 0, 0, 0});
        if (bArrDesfireSendApdu == null) {
            return 255;
        }
        if (bArrDesfireSendApdu[bArrDesfireSendApdu.length - 2] == -111) {
            return desfireApduResultCode(bArrDesfireSendApdu);
        }
        return apduResultCode(bArrDesfireSendApdu);
    }

    public int desfireAbortTransaction() throws RemoteException, IOException {
        byte[] bArrDesfireSendApdu = this.HAL.desfireSendApdu(new byte[]{FontDefine.FONT_64PX_HEIGHT_UNDERLINE, -89, 0, 0, 0});
        if (bArrDesfireSendApdu == null) {
            return 255;
        }
        if (bArrDesfireSendApdu[bArrDesfireSendApdu.length - 2] == -111) {
            return desfireApduResultCode(bArrDesfireSendApdu);
        }
        return apduResultCode(bArrDesfireSendApdu);
    }
}
