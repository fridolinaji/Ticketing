package com.medicom.organicdrv;

import android.content.Context;
import android.os.RemoteException;

public interface OrganicInterface {
    public static final int DESFIRE_ADDITIONAL_FRAME = 175;
    public static final int DESFIRE_HW_TIMEOUT = 255;
    public static final int DESFIRE_RESULT_OK = 0;
    public static final int ORGANIC_IC = 15;
    public static final int ORGANIC_SAM1 = 0;
    public static final int ORGANIC_SAM2 = 1;
    public static final int ORGANIC_SAM3 = 2;
    public static final byte key_typeA = 65;
    public static final byte key_typeB = 64;

    void Beep() throws RemoteException;

    void Led(byte b, boolean z) throws RemoteException;

    byte[] clDetect(int i) throws InterruptedException, RemoteException;

    void clDisconnect();

    byte[] clSendApdu(byte[] bArr) throws RemoteException;

    void close();

    int desfireAbortTransaction() throws RemoteException;

    int desfireAuthenticate(byte[] bArr, byte[] bArr2) throws RemoteException;

    int desfireCommitTransaction() throws RemoteException;

    int desfireDebit(byte b, int i) throws RemoteException;

    int desfireGetValue(byte b, int[] iArr) throws RemoteException;

    int desfireReadData(byte b, int i, int i2, byte[] bArr) throws RemoteException;

    int desfireReadRecord(byte b, int i, int i2, byte[] bArr) throws RemoteException;

    int desfireRequestKey(byte b, byte[] bArr) throws RemoteException;

    int desfireSelectAid(byte[] bArr) throws RemoteException;

    byte[] desfireSendApdu(byte[] bArr) throws RemoteException;

    int desfireWriteData(byte b, int i, int i2, byte[] bArr) throws RemoteException;

    int desfireWriteRecord(byte b, int i, int i2, byte[] bArr) throws RemoteException;

    void initializeDriver(Context context) throws Exception;

    boolean m1Auth(byte b, byte b2, byte[] bArr, byte[] bArr2, int[] iArr) throws RemoteException;

    boolean m1ReadBlock(byte b, byte[] bArr, int[] iArr) throws RemoteException;

    boolean m1WriteBlock(byte b, byte[] bArr, int[] iArr) throws RemoteException;

    boolean magStripeRead(int i, String[] strArr, String[] strArr2, String[] strArr3) throws InterruptedException, RemoteException;

    void samPowerOff(int i) throws RemoteException;

    byte[] samPowerOn(int i) throws RemoteException;

    byte[] samSendApdu(int i, byte[] bArr) throws RemoteException;
}
