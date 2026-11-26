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

    public void getUsbPermission(Object obj) throws Throwable {
        if (obj == null) {
            return;
        }
        this.drive.c((Context) obj);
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
