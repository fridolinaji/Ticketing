package com.decard.driver.usb.a;

import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import com.decard.driver.utils.HexDump;
import com.decard.driver.utils.c;
import com.decard.driver.utils.e;
import java.util.Arrays;

public class b {
    private UsbManager H;
    private UsbDevice I;
    private UsbDeviceConnection K;
    private UsbInterface L;
    private UsbEndpoint M;
    private UsbEndpoint N;
    private UsbEndpoint O;
    private UsbEndpoint P;
    private int Q;
    private int R;
    private a S = a.none;
    private a T = a.none;
    private c U = new c(4096);

    public enum a {
        bulk,
        interrupt,
        control,
        none
    }

    public b(UsbManager usbManager, UsbDevice usbDevice) {
        this.H = usbManager;
        this.I = usbDevice;
    }

    private boolean s() {
        UsbInterface usbInterfaceU = u();
        this.L = usbInterfaceU;
        if (usbInterfaceU == null || !t()) {
            return false;
        }
        v();
        return true;
    }

    private boolean t() {
        UsbDeviceConnection usbDeviceConnection = this.K;
        if (usbDeviceConnection != null) {
            UsbInterface usbInterface = this.L;
            if (usbInterface != null) {
                usbDeviceConnection.releaseInterface(usbInterface);
                this.L = null;
            }
            this.K.close();
            this.K = null;
            this.I = null;
            this.M = null;
            this.N = null;
            this.O = null;
            this.P = null;
        }
        UsbDevice usbDevice = this.I;
        if (usbDevice == null || this.L == null) {
            this.L = null;
        } else {
            UsbDeviceConnection usbDeviceConnectionOpenDevice = this.H.openDevice(usbDevice);
            this.K = usbDeviceConnectionOpenDevice;
            if (usbDeviceConnectionOpenDevice == null) {
                return false;
            }
            if (usbDeviceConnectionOpenDevice.claimInterface(this.L, true)) {
                return true;
            }
            this.L = null;
            this.K.close();
            this.K = null;
        }
        this.I = null;
        this.M = null;
        this.N = null;
        this.O = null;
        this.P = null;
        return false;
    }

    private UsbInterface u() {
        int interfaceCount = this.I.getInterfaceCount();
        e.c("getInterfaceCount = " + interfaceCount);
        UsbInterface usbInterface = null;
        for (int i = 0; i < interfaceCount; i++) {
            UsbInterface usbInterface2 = this.I.getInterface(i);
            e.c(" class = " + usbInterface2.getInterfaceClass() + " subclass = " + usbInterface2.getInterfaceSubclass() + " protocol = " + usbInterface2.getInterfaceProtocol());
            if ((this.I.getVendorId() == 9595 && this.I.getProductId() == 40961) || (this.I.getVendorId() == 9595 && this.I.getProductId() == 40963)) {
                if (usbInterface2.getInterfaceClass() == 11 && usbInterface2.getInterfaceSubclass() == 0 && usbInterface2.getInterfaceProtocol() == 0) {
                    usbInterface = usbInterface2;
                }
            } else if ((usbInterface2.getInterfaceClass() == 3 && usbInterface2.getInterfaceSubclass() == 0 && usbInterface2.getInterfaceProtocol() == 0) || ((usbInterface2.getInterfaceClass() == 3 && usbInterface2.getInterfaceSubclass() == 1 && usbInterface2.getInterfaceProtocol() == 1) || (usbInterface2.getInterfaceClass() == 3 && usbInterface2.getInterfaceSubclass() == 0 && usbInterface2.getInterfaceProtocol() == 1))) {
                usbInterface = usbInterface2;
            }
        }
        return usbInterface;
    }

    private void v() {
        if (this.K == null || this.L == null) {
            return;
        }
        for (int i = 0; i < this.L.getEndpointCount(); i++) {
            UsbEndpoint endpoint = this.L.getEndpoint(i);
            if (endpoint.getType() == 3) {
                if (endpoint.getDirection() == 0) {
                    this.M = endpoint;
                }
                if (endpoint.getDirection() == 128) {
                    this.N = endpoint;
                }
            } else if (endpoint.getType() == 2) {
                if (endpoint.getDirection() == 0) {
                    this.O = endpoint;
                }
                if (endpoint.getDirection() == 128) {
                    this.P = endpoint;
                }
            }
        }
    }

    public void a(int i) {
        this.Q = i;
    }

    public void a(a aVar) {
        this.S = aVar;
    }

    public int available() {
        return this.U.w();
    }

    public int b(int i, byte[] bArr, int i2) {
        int iBulkTransfer;
        StringBuilder sb;
        if (i > available()) {
            int iAvailable = i - available();
            int i3 = this.Q;
            int i4 = iAvailable / i3;
            if (iAvailable % i3 != 0) {
                i4++;
            }
            int i5 = i4;
            byte[] bArr2 = new byte[i3];
            for (int i6 = 0; i6 < i5; i6++) {
                Arrays.fill(bArr2, (byte) 0);
                if (this.S == a.control) {
                    iBulkTransfer = this.K.controlTransfer(161, 1, 768, 0, bArr2, this.Q, i2);
                    sb = new StringBuilder("usbReceive control : len = ");
                } else if (this.S == a.interrupt) {
                    iBulkTransfer = this.K.bulkTransfer(this.N, bArr2, this.Q, i2);
                    sb = new StringBuilder("usbReceive interrupt : len =  ");
                } else {
                    if (this.S != a.bulk) {
                        e.c("usbReceive : usbOutEndPointType error ");
                        return -1;
                    }
                    iBulkTransfer = this.K.bulkTransfer(this.P, bArr2, this.Q, i2);
                    sb = new StringBuilder("usbReceive interrupt : len =  ");
                }
                e.c(sb.append(iBulkTransfer).append(" -> ").append(HexDump.toHexString(bArr2)).toString());
                if (iBulkTransfer < 0) {
                    return iBulkTransfer;
                }
                this.U.c(bArr2);
            }
        }
        this.U.d(bArr);
        return i;
    }

    public void b(int i) {
        this.R = i;
    }

    public void b(a aVar) {
        this.T = aVar;
    }

    public int c(byte[] bArr, int i) {
        int i2;
        int length = bArr.length;
        int i3 = this.R;
        int i4 = length / i3;
        int i5 = length % i3;
        if (i5 != 0) {
            i4++;
        }
        int i6 = i4;
        int i7 = 0;
        if (this.T == a.control) {
            int i8 = 0;
            int i9 = 0;
            while (i8 < i6) {
                int i10 = this.R;
                byte[] bArr2 = new byte[i10];
                int i11 = i8 + 1;
                System.arraycopy(bArr, i10 * i8, bArr2, i7, i11 * i10 > length ? i5 : i10);
                e.c("usbSend control : len = " + this.R + " -> " + HexDump.toHexString(bArr2));
                int iControlTransfer = this.K.controlTransfer(33, 9, 768, 0, bArr2, i10, i);
                if (iControlTransfer < 0) {
                    return -1;
                }
                i9 += iControlTransfer;
                i8 = i11;
                i7 = 0;
            }
            return i9;
        }
        if (this.T == a.interrupt) {
            i2 = 0;
            int i12 = 0;
            while (i12 < i6) {
                int i13 = this.R;
                byte[] bArr3 = new byte[i13];
                int i14 = i13 * i12;
                i12++;
                System.arraycopy(bArr, i14, bArr3, 0, i12 * i13 > length ? i5 : i13);
                e.c("usbSend interrupt : len = " + this.R + " -> " + HexDump.toHexString(bArr3));
                int iBulkTransfer = this.K.bulkTransfer(this.M, bArr3, i13, i);
                if (iBulkTransfer < 0) {
                    return -1;
                }
                i2 += iBulkTransfer;
            }
        } else {
            if (this.T != a.bulk) {
                e.c("usbSend : usbOutEndPointType error");
                return -1;
            }
            if (i5 != 0) {
                i6--;
            }
            i2 = 0;
            for (int i15 = 0; i15 < i6; i15++) {
                int i16 = this.R;
                byte[] bArr4 = new byte[i16];
                System.arraycopy(bArr, i16 * i15, bArr4, 0, i16);
                e.c("usbSend interrupt : len = " + this.R + " -> " + HexDump.toHexString(bArr4));
                int iBulkTransfer2 = this.K.bulkTransfer(this.O, bArr4, i16, i);
                if (iBulkTransfer2 < 0) {
                    return -1;
                }
                i2 += iBulkTransfer2;
            }
            if (i5 > 0) {
                int i17 = length - i2;
                byte[] bArr5 = new byte[i17];
                System.arraycopy(bArr, i2, bArr5, 0, i17);
                e.c("usbSend interrupt : len = " + this.R + " -> " + HexDump.toHexString(bArr5));
                int iBulkTransfer3 = this.K.bulkTransfer(this.O, bArr5, i17, i);
                if (iBulkTransfer3 < 0) {
                    return -1;
                }
                return i2 + iBulkTransfer3;
            }
        }
        return i2;
    }

    public void clear() {
        this.U.clear();
    }

    public void g() {
    }

    public boolean q() {
        String str;
        UsbManager usbManager = this.H;
        if (usbManager == null) {
            str = "usbManager == null";
        } else {
            UsbDevice usbDevice = this.I;
            if (usbDevice == null) {
                str = "usbDevice == null";
            } else if (!usbManager.hasPermission(usbDevice)) {
                str = "!usbManager.hasPermission(usbDevice)";
            } else {
                if (s()) {
                    return true;
                }
                str = "!getUsbInterfaces()";
            }
        }
        e.c(str);
        return false;
    }

    public boolean r() {
        this.M = null;
        this.N = null;
        this.O = null;
        this.P = null;
        this.I = null;
        this.L = null;
        return t();
    }
}
