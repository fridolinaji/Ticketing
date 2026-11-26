package com.decard.driver.utils;

import java.util.Arrays;

public class c {
    private final short ag = 1024;
    private byte[] ah;
    private int ai;
    private int aj;

    public c(int i) {
        this.ah = new byte[i];
    }

    private void c(int i) {
        int length = this.ah.length;
        int i2 = this.aj;
        if (length - i2 < i) {
            int i3 = this.ai;
            int iW = w();
            this.aj = iW;
            this.ai = 0;
            byte[] bArr = this.ah;
            if (bArr.length - iW >= i) {
                System.arraycopy(bArr, i3, bArr, 0, i2 - i3);
                return;
            }
            byte[] bArr2 = new byte[bArr.length + 1024];
            System.arraycopy(bArr, i3, bArr2, 0, i2 - i3);
            this.ah = bArr2;
        }
    }

    public void a(byte[] bArr, int i, int i2) {
        c(i2);
        System.arraycopy(bArr, i, this.ah, this.aj, i2);
        this.aj += i2;
    }

    public void c(byte[] bArr) {
        a(bArr, 0, bArr.length);
    }

    public void clear() {
        this.aj = 0;
        this.ai = 0;
        Arrays.fill(this.ah, (byte) 0);
    }

    public int d(byte[] bArr) {
        int length = bArr.length;
        System.arraycopy(this.ah, this.ai, bArr, 0, length);
        this.ai += length;
        return length;
    }

    public int w() {
        return this.aj - this.ai;
    }
}
