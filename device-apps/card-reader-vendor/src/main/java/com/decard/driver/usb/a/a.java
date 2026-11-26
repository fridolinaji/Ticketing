package com.decard.driver.usb.a;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import com.decard.driver.utils.e;

public class a {
    private UsbManager H;
    private UsbDevice I;
    private b J;
    private final String TAG = "UsbDrive";

    private boolean b(String str) throws Throwable {
        b bVar;
        b.a aVar;
        b bVar2;
        b.a aVar2;
        if (str != null && str.length() != 0) {
            String[] strArrSplit = str.split(":");
            int i = Integer.parseInt(strArrSplit[0], 16);
            int i2 = Integer.parseInt(strArrSplit[1], 16);
            e.a("UsbDrive", "compareVidPid :  table vid =" + Integer.toHexString(i) + " pid= " + Integer.toHexString(i2));
            e.a("UsbDrive", "compareVidPid :  device vid =" + Integer.toHexString(this.I.getVendorId()) + " pid= " + Integer.toHexString(this.I.getProductId()));
            if (i == this.I.getVendorId() && i2 == this.I.getProductId()) {
                e.a("UsbDrive", "compareVidPid : OK  vid =" + Integer.toHexString(i) + " pid= " + Integer.toHexString(i2));
                if (this.J != null) {
                    String str2 = strArrSplit[2];
                    String str3 = strArrSplit[3];
                    if (str2.equalsIgnoreCase(b.a.control.name())) {
                        bVar = this.J;
                        aVar = b.a.control;
                    } else if (str2.equalsIgnoreCase(b.a.interrupt.name())) {
                        bVar = this.J;
                        aVar = b.a.interrupt;
                    } else if (str2.equalsIgnoreCase(b.a.bulk.name())) {
                        bVar = this.J;
                        aVar = b.a.bulk;
                    } else {
                        bVar = this.J;
                        aVar = b.a.none;
                    }
                    bVar.a(aVar);
                    if (str3.equalsIgnoreCase(b.a.control.name())) {
                        bVar2 = this.J;
                        aVar2 = b.a.control;
                    } else if (str2.equalsIgnoreCase(b.a.interrupt.name())) {
                        bVar2 = this.J;
                        aVar2 = b.a.interrupt;
                    } else if (str2.equalsIgnoreCase(b.a.bulk.name())) {
                        bVar2 = this.J;
                        aVar2 = b.a.bulk;
                    } else {
                        bVar2 = this.J;
                        aVar2 = b.a.none;
                    }
                    bVar2.b(aVar2);
                    int i3 = Integer.parseInt(strArrSplit[4]);
                    int i4 = Integer.parseInt(strArrSplit[5]);
                    this.J.a(i3);
                    this.J.b(i4);
                }
                return true;
            }
            e.a("UsbDrive", "compareVidPid : failed  vid =" + Integer.toHexString(this.I.getVendorId()) + " pid= " + Integer.toHexString(this.I.getProductId()));
        }
        return false;
    }

    private UsbDevice p() throws Throwable {
        e.c("--------------------->usb count =" + this.H.getDeviceList().size());
        for (UsbDevice usbDevice : this.H.getDeviceList().values()) {
            e.c("--------------------->  vid:" + String.format("%04X", Integer.valueOf(usbDevice.getVendorId())) + " Pid:" + String.format("%04X", Integer.valueOf(usbDevice.getProductId())));
            if ((usbDevice.getVendorId() == 9595 && usbDevice.getProductId() == 12305) || ((usbDevice.getVendorId() == 9595 && usbDevice.getProductId() == 12304) || ((usbDevice.getVendorId() == 9595 && usbDevice.getProductId() == 12306) || ((usbDevice.getVendorId() == 9595 && usbDevice.getProductId() == 40961) || ((usbDevice.getVendorId() == 9595 && usbDevice.getProductId() == 40963) || ((usbDevice.getVendorId() == 1137 && usbDevice.getProductId() == 28674) || ((usbDevice.getVendorId() == 1137 && usbDevice.getProductId() == 28675) || (usbDevice.getVendorId() == 1137 && usbDevice.getProductId() == 41234)))))))) {
                return usbDevice;
            }
        }
        return null;
    }

    public int a(Context context, String str) throws Throwable {
        if (this.H != null && this.I != null) {
            this.J = new b(this.H, this.I);
            return (b(str) && this.J.q()) ? 0 : -1;
        }
        this.H = (UsbManager) context.getSystemService("usb");
        UsbDevice usbDeviceP = p();
        this.I = usbDeviceP;
        if (usbDeviceP == null) {
            return -4;
        }
        if (!this.H.hasPermission(usbDeviceP)) {
            return -3;
        }
        this.J = new b(this.H, this.I);
        return (b(str) && this.J.q()) ? 0 : -2;
    }

    public byte[] a(int i, int i2) {
        byte[] bArr;
        int iB;
        b bVar = this.J;
        if (bVar != null && (iB = bVar.b(i, (bArr = new byte[i]), i2)) >= 0 && iB >= i) {
            return bArr;
        }
        return null;
    }

    public int available() {
        b bVar = this.J;
        if (bVar == null) {
            return 0;
        }
        return bVar.available();
    }

    public int b(byte[] bArr, int i) {
        b bVar = this.J;
        if (bVar != null) {
            return bVar.c(bArr, i);
        }
        return -70;
    }

    public void c(Context context) throws Throwable {
        if (this.H != null) {
            this.H = null;
        }
        if (this.I != null) {
            this.I = null;
        }
        this.H = (UsbManager) context.getSystemService("usb");
        PendingIntent broadcast = PendingIntent.getBroadcast(context, 0, new Intent("com.decard.usb"), 0);
        UsbDevice usbDeviceP = p();
        this.I = usbDeviceP;
        UsbManager usbManager = this.H;
        if (usbManager == null || usbDeviceP == null || broadcast == null || usbManager.hasPermission(usbDeviceP)) {
            return;
        }
        this.H.requestPermission(this.I, broadcast);
    }

    public void clear() {
        b bVar = this.J;
        if (bVar == null) {
            return;
        }
        bVar.clear();
    }

    public boolean o() {
        b bVar = this.J;
        boolean zR = bVar != null ? bVar.r() : true;
        this.H = null;
        this.I = null;
        this.J = null;
        return zR;
    }

    public int release() {
        b bVar = this.J;
        if (bVar == null) {
            return 0;
        }
        bVar.g();
        return 0;
    }
}
