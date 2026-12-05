package com.medicom.organicdrv;

public class utilsLib {
    /**
     * Mask byte jadi unsigned (0..255).
     *
     * PENTING: jangan pakai {@code kotlin.UByte.MAX_VALUE} di sini. Konstanta itu
     * bertipe {@code Byte} = -1, jadi {@code b & UByte.MAX_VALUE} = identitas dan
     * byte 0xFF tetap -1. Efeknya indeks hex jadi raksasa
     * (0x0FFFFFFF = 268435455) dan memicu ArrayIndexOutOfBoundsException.
     * Bytecode APK vendor asli memakai {@code and-int/lit16 v3, v3, #int 255}.
     */
    private static final int UNSIGNED_BYTE_MASK = 0xFF;

    public static String ByteArrayToHexString(byte[] bArr, int i, int i2) {
        char[] cArr = {'0', '1', '2', '3', '4', '5', '6', '7', '8', '9', 'A', 'B', 'C', 'D', 'E', 'F'};
        char[] cArr2 = new char[i2 * 2];
        for (int i3 = i; i3 < i + i2; i3++) {
            int i4 = bArr[i3] & UNSIGNED_BYTE_MASK;
            int i5 = (i3 - i) * 2;
            cArr2[i5] = cArr[i4 >>> 4];
            cArr2[i5 + 1] = cArr[i4 & 15];
        }
        return new String(cArr2);
    }

    public static String ByteArrayToHexString(byte[] bArr) {
        char[] cArr = {'0', '1', '2', '3', '4', '5', '6', '7', '8', '9', 'A', 'B', 'C', 'D', 'E', 'F'};
        char[] cArr2 = new char[bArr.length * 2];
        for (int i = 0; i < bArr.length; i++) {
            int i2 = bArr[i] & UNSIGNED_BYTE_MASK;
            int i3 = i * 2;
            cArr2[i3] = cArr[i2 >>> 4];
            cArr2[i3 + 1] = cArr[i2 & 15];
        }
        return new String(cArr2);
    }

    public static byte[] HexStringToByteArray(String str) {
        int length = str.length();
        byte[] bArr = new byte[length / 2];
        for (int i = 0; i < length; i += 2) {
            bArr[i / 2] = (byte) ((Character.digit(str.charAt(i), 16) << 4) + Character.digit(str.charAt(i + 1), 16));
        }
        return bArr;
    }
}
