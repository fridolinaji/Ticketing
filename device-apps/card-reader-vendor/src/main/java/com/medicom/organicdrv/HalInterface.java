package com.medicom.organicdrv;

import android.content.Context;
import android.nfc.Tag;
import android.os.RemoteException;
import java.io.IOException;

public interface HalInterface {
    public static final int m1ValueOpsAdd = 0;
    public static final int m1ValueOpsDec = 1;

    void Beep() throws RemoteException;

    void Led(byte b, boolean z) throws RemoteException;

    byte[] clDetect(int i, int[] iArr) throws InterruptedException, RemoteException;

    void clDisconnect() throws IOException, RemoteException;

    byte[] clSendApdu(byte[] bArr) throws RemoteException, IOException;

    void close();

    byte[] desfireSendApdu(byte[] bArr) throws RemoteException, IOException;

    String deviceSN() throws RemoteException;

    byte[] extendedBCAbalance();

    byte[] extendedBCAcardInfo(String str);

    String extendedBCAgetConfig();

    byte[] extendedBCAisMyCard();

    boolean extendedBCAlastreport(String[] strArr, int[] iArr);

    boolean extendedBCAlibVer(String[] strArr);

    boolean extendedBCAreversal(String str, String[] strArr, int[] iArr);

    boolean extendedBCAsession_1(String str, String str2, String[] strArr, int[] iArr);

    boolean extendedBCAsession_2(String str, int[] iArr);

    boolean extendedBCAsetConfig(String str, String str2);

    byte[] extendedBCAtopup_1(String str, String str2, String str3, String str4, int i);

    byte[] extendedBCAtopup_2(String str);

    byte[] extendedIterate(byte[] bArr);

    void initializeDriver(Context context) throws Exception;

    void isodepClear() throws IOException;

    byte[] isodepSet(Tag tag) throws IOException;

    boolean m1Auth(byte b, byte b2, byte[] bArr, byte[] bArr2, int[] iArr) throws RemoteException;

    boolean m1ReadBlock(byte b, byte[] bArr, int[] iArr) throws RemoteException;

    boolean m1ValueOps(int i, byte b, int i2, int[] iArr) throws RemoteException;

    boolean m1WriteBlock(byte b, byte[] bArr, int[] iArr) throws RemoteException;

    boolean magStripeRead(int i, String[] strArr, String[] strArr2, String[] strArr3) throws InterruptedException, RemoteException;

    boolean samExists(int i) throws InterruptedException, RemoteException;

    void samPowerOff(int i) throws RemoteException;

    byte[] samPowerOn(int i) throws InterruptedException, RemoteException;

    byte[] samSendApdu(int i, byte[] bArr) throws RemoteException;

    boolean storageEraseBlock(int i);

    boolean storageExists();

    boolean storageReadBlock(int i, byte[] bArr);

    boolean storageReadBlockInfo(int i, int[] iArr, int[] iArr2);

    boolean storageReadInfo(int[] iArr, int[] iArr2, int[] iArr3);

    boolean storageWriteBlock(int i, byte[] bArr);
}
