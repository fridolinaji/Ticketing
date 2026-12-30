package com.decard.driver.usb;

import android.content.Context;
import com.decard.driver.usb.a.a;
import com.decard.driver.utils.e;

public class UsbPortJManage {
    private a drive;

    public UsbPortJManage() {
        if (this.drive == null) {
            this.drive = new a();
        }
    }

    public int available() {
        a aVar = this.drive;
        if (aVar == null) {
            return 0;
        }
        return aVar.available();
    }

    public void clear() {
        a aVar = this.drive;
        if (aVar == null) {
            return;
        }
        aVar.clear();
    }

    public int close() {
        a aVar = this.drive;
        if (aVar == null) {
            return 0;
        }
        boolean zO = aVar.o();
        this.drive = null;
        return zO ? -1 : 0;
    }

    /**
     * ⚠️ SIGNATURE WAJIB PERSIS: {@code (Ljava/lang/Object;)I}
     *
     * <p>libnative (libdc_mobile_mate.so) memanggil method ini lewat JNI
     * {@code GetMethodID(..., "getUsbPermission", "(Ljava/lang/Object;)I")}.
     * JNI mencocokkan signature LENGKAP termasuk return type.
     *
     * <p>Kalau return type-nya {@code void} (V), JNI tidak menemukan method ⇒
     * {@code NoSuchMethodError: no non-static method
     * "Lcom/decard/driver/usb/UsbPortJManage;.getUsbPermission(Ljava/lang/Object;)I"}
     * ⇒ exception pending di JNI ⇒ native crash (SIGSEGV) ⇒ app crash-loop.
     *
     * <p>Referensi: com.decard.libpos (DecardProd.apk 20220919151032) punya
     * {@code public int getUsbPermission(Object)}.
     */
    public int getUsbPermission(Object obj) throws Throwable {
        if (obj == null) {
            return 0;
        }
        this.drive.c((Context) obj);
        return 0;
    }

    public int init(Object obj, String str) throws Throwable {
        int iA = this.drive.a((Context) obj, str);
        e.c("init : " + iA);
        return iA;
    }

    public byte[] read(int i, int i2) {
        a aVar = this.drive;
        if (aVar == null) {
            return null;
        }
        return aVar.a(i, i2);
    }

    public int release() {
        a aVar = this.drive;
        if (aVar == null) {
            return 0;
        }
        return aVar.release();
    }

    public int write(byte[] bArr, int i) {
        return this.drive.b(bArr, i);
    }
}
