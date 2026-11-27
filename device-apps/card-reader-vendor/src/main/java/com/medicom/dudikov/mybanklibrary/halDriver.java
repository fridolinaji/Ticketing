package com.medicom.dudikov.mybanklibrary;

import android.content.Context;
import android.nfc.Tag;
import android.os.RemoteException;
import android.util.Log;
import java.io.IOException;
import android.media.MediaPlayer;
import com.medicom.dcard_d8_nlibrary.dcard_d8_nDriver;
import com.medicom.organicdrv.OrganicDriver;
import com.medicom.organicdrv.OrganicInterface;
import com.medicom.organicdrv.utilsLib;
import java.security.GeneralSecurityException;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * ⭐⭐⭐ HAL adapter untuk {@code libnative-lib.so} (vendor MDD).
 *
 * <h3>Kenapa class ini wajib ada</h3>
 * {@code libnative-lib.so} mencari class Java lewat {@code FindClass} saat
 * runtime:
 * <pre>
 * com/medicom/dudikov/mybanklibrary/halDriver
 * </pre>
 * lalu memanggil 52 method di dalamnya (hasil {@code strings -a libnative-lib.so}:
 * {@code JavaReadSN}, {@code Javam1Auth}, {@code JavaClDetect},
 * {@code JavaExtendedBCA*}, {@code JavaStorage*}, dll).
 *
 * <p>Tanpa class ini ⇒ {@code ClassNotFoundException} ⇒ <b>SIGABRT</b>
 * (terbukti di D2 Mini, 26 Nov 2026).
 *
 * <h3>Bedanya dengan versi vendor</h3>
 * Versi vendor memuat <b>9 driver</b> (Pax, Ingenico, SunmiP2, Verifone,
 * Wepoy, Z91, d130, isodep, dcard_d8_n) + {@code MediaPlayer} + {@code Tag}.
 * Semuanya harus ada di classpath ⇒ {@code .so} bisa crash saat
 * {@code NewGlobalRef}.
 *
 * <p>⇒ Versi ini <b>hanya</b> memakai
 * {@link com.medicom.dcard_d8_nlibrary.dcard_d8_nDriver} — reader DECARD
 * USB (VID:PID {@code 257B:A001}) yang dipakai di device produksi.
 *
 * <h3>Engine reader</h3>
 * <pre>
 *  0 = USE_NFC_NATIVE      (NFC bawaan Android)
 *  1 = USE_PAX_ENGGINE
 *  8 = USE_SunMiP2_ENGGINE  (SUNMI P2 / D2 Mini)
 * 12 = USE_Dcard_D8_N      ⭐ reader DECARD USB
 * </pre>
 */
public class halDriver {

    private static final String TAG = "OrganicLib";

    private final Context myContext;

    private final int selectedDriver;

    private final int selectedSecondaryDriver;

    /** ⭐ Driver utama — reader DECARD untuk engine 12. */
    private OrganicDriver mOrganicInterface;

    /** Driver sekunder (interface kedua) — tidak dipakai di produksi. */
    private OrganicDriver mSecondaryOrganicInterface;

    /**
     * Constructor yang dipanggil {@code .so} (signature
     * {@code (Landroid/content/Context;I)V}).
     *
     * @param context context aplikasi.
     * @param driver  engine reader (12 = DECARD USB).
     */
    public halDriver(Context context, int driver) {
        this.myContext = context;
        this.selectedDriver = driver;
        this.selectedSecondaryDriver = -1;
        Log.v(TAG, String.format("Loading Driver idx : %d", driver));
        javaLoadDriver();
    }

    /**
     * Constructor dengan driver sekunder.
     *
     * @param secondary driver kedua (tidak dipakai di produksi).
     */
    public halDriver(Context context, int driver, int secondary) {
        this.myContext = context;
        this.selectedDriver = driver;
        this.selectedSecondaryDriver = secondary;
        Log.v(TAG, String.format("Loading Driver idx : %d", driver));
        javaLoadDriver();
    }

    /**
     * ⭐ Muat driver utama.
     *
     * <p>⭐ Hanya engine 12 (DECARD USB) yang didukung di build produksi ini.
     * Engine lain akan memakai reader DECARD sebagai fallback supaya
     * {@code .so} tetap punya objek HAL yang valid (tidak crash) — bukan
     * crash {@code NewGlobalRef}.
     */
    private void javaLoadDriver() throws RuntimeException {
        try {
            this.mOrganicInterface = new dcard_d8_nDriver(this.myContext);
        } catch (Exception e) {
            Log.e(TAG, "Gagal memuat driver DECARD D8", e);
            throw new RuntimeException(e);
        }
    }

    public boolean apduResultOk(byte[] bArr) {
        return bArr != null && bArr.length > 1 && bArr[bArr.length + (-2)] == -112 && bArr[bArr.length - 1] == 0;
    }

    public int apduResultCode(byte[] bArr) {
        return ((bArr[bArr.length - 2] & 0xFF) << 8) + bArr[bArr.length - 1];
    }

    public boolean secondaryIntfAvail() {
        return this.mSecondaryOrganicInterface != null;
    }

    public String JavaReadSN() throws RemoteException {
        return this.mOrganicInterface.HAL.deviceSN();
    }

    public byte[] JavaSetIsoDep(Tag tag) throws IOException {
        return this.mOrganicInterface.HAL.isodepSet(tag);
    }

    public void JavaClrIsoDep() throws IOException {
        this.mOrganicInterface.HAL.isodepClear();
    }

    public boolean javaSamExists(byte b) throws InterruptedException, RemoteException {
        if ((b & 16) == 0) {
            return this.mOrganicInterface.HAL.samExists(b);
        }
        if (secondaryIntfAvail()) {
            return this.mSecondaryOrganicInterface.HAL.samExists(b ^ 16);
        }
        return false;
    }

    public byte[] javaSamPowerOn(byte b) throws InterruptedException, RemoteException {
        if ((b & 16) == 0) {
            return this.mOrganicInterface.HAL.samPowerOn(b);
        }
        if (secondaryIntfAvail()) {
            return this.mSecondaryOrganicInterface.HAL.samPowerOn(b ^ 16);
        }
        return null;
    }

    public void JavaSamPowerOff(byte b) throws RemoteException {
        if ((b & 16) == 0) {
            this.mOrganicInterface.HAL.samPowerOff(b);
        } else if (secondaryIntfAvail()) {
            this.mSecondaryOrganicInterface.HAL.samPowerOff(b ^ 16);
        }
    }

    public byte[] JavaSamSendApdu(byte b, byte[] bArr) throws RemoteException {
        if ((b & 16) == 0) {
            return this.mOrganicInterface.HAL.samSendApdu(b, bArr);
        }
        if (secondaryIntfAvail()) {
            return this.mSecondaryOrganicInterface.HAL.samSendApdu(b ^ 16, bArr);
        }
        return null;
    }

    public byte[] JavaClDetect(int i, int[] iArr) throws InterruptedException, RemoteException {
        byte[] bArrClDetect = this.mOrganicInterface.HAL.clDetect(i, iArr);
        if (bArrClDetect == null) {
            Log.d("DETECT-CARD", "NOT-DETECT");
        } else {
            if (bArrClDetect.length < 1) {
                return null;
            }
            if ("EFFC9FCFEFFC9FEFFFEFCFCAFD".equals(utilsLib.ByteArrayToHexString(bArrClDetect, 0, bArrClDetect.length))) {
                Log.d("DETECT-CARD", "NOT-DETECT");
                return null;
            }
            Log.d("DETECT-CARD", "DETECT ");
        }
        return bArrClDetect;
    }

    public void JavaClDisconnect() throws IOException, RemoteException {
        this.mOrganicInterface.HAL.clDisconnect();
    }

    public byte[] JavaClSendApdu(byte[] bArr) throws RemoteException, IOException {
        return this.mOrganicInterface.HAL.clSendApdu(bArr);
    }

    public byte[] JavaDesfireSendApdu(byte[] bArr) throws RemoteException, IOException {
        Log.d(TAG, utilsLib.ByteArrayToHexString(bArr, 0, bArr.length));
        byte[] bArrDesfireSendApdu = this.mOrganicInterface.HAL.desfireSendApdu(bArr);
        if (bArrDesfireSendApdu != null) {
            Log.d(TAG, utilsLib.ByteArrayToHexString(bArrDesfireSendApdu, 0, bArrDesfireSendApdu.length));
        }
        return bArrDesfireSendApdu;
    }

    public int JavaDesfireSelectAid(byte[] bArr) throws RemoteException, IOException {
        OrganicDriver organicDriver = this.mOrganicInterface;
        if (organicDriver != null) {
            return organicDriver.desfireSelectAid(bArr);
        }
        return 255;
    }

    public int JavaDesfireRequestKey(byte b, byte[] bArr) throws RemoteException, IOException {
        OrganicDriver organicDriver = this.mOrganicInterface;
        if (organicDriver != null) {
            return organicDriver.desfireRequestKey(b, bArr);
        }
        return 255;
    }

    public int JavaDesfireAuthenticate(byte[] bArr, byte[] bArr2) throws RemoteException, IOException {
        OrganicDriver organicDriver = this.mOrganicInterface;
        if (organicDriver != null) {
            return organicDriver.desfireAuthenticate(bArr, bArr2);
        }
        return 255;
    }

    public int JavaDesfireReadData(byte b, int i, int i2, byte[] bArr) throws RemoteException, IOException {
        OrganicDriver organicDriver = this.mOrganicInterface;
        if (organicDriver != null) {
            return organicDriver.desfireReadData(b, i, i2, bArr);
        }
        return 255;
    }

    public int JavaDesfireReadRecord(byte b, int i, int i2, byte[] bArr, int[] iArr) throws RemoteException, IOException {
        OrganicDriver organicDriver = this.mOrganicInterface;
        if (organicDriver != null) {
            return organicDriver.desfireReadRecord(b, i, i2, bArr, iArr);
        }
        return 255;
    }

    public int JavaDesfireGetValue(byte b, int[] iArr) throws RemoteException, IOException {
        OrganicDriver organicDriver = this.mOrganicInterface;
        if (organicDriver != null) {
            return organicDriver.desfireGetValue(b, iArr);
        }
        return 255;
    }

    public int JavaDesfireDebit(byte b, int i) throws RemoteException, IOException {
        OrganicDriver organicDriver = this.mOrganicInterface;
        if (organicDriver != null) {
            return organicDriver.desfireDebit(b, i);
        }
        return 255;
    }

    public int JavaDesfireWriteRecord(byte b, int i, int i2, byte[] bArr) throws RemoteException, IOException {
        OrganicDriver organicDriver = this.mOrganicInterface;
        if (organicDriver != null) {
            return organicDriver.desfireWriteRecord(b, i, i2, bArr);
        }
        return 255;
    }

    public int JavaDesfireWriteData(byte b, int i, int i2, byte[] bArr) throws RemoteException, IOException {
        OrganicDriver organicDriver = this.mOrganicInterface;
        if (organicDriver != null) {
            return organicDriver.desfireWriteData(b, i, i2, bArr);
        }
        return 255;
    }

    public int JavaDesfireCommitTransaction() throws RemoteException, IOException {
        OrganicDriver organicDriver = this.mOrganicInterface;
        if (organicDriver != null) {
            return organicDriver.desfireCommitTransaction();
        }
        return 255;
    }

    public int JavaDesfireAbortTransaction() throws RemoteException, IOException {
        OrganicDriver organicDriver = this.mOrganicInterface;
        if (organicDriver != null) {
            return organicDriver.desfireAbortTransaction();
        }
        return 255;
    }

    public boolean Javam1Auth(byte b, byte b2, byte[] bArr, byte[] bArr2, int[] iArr) throws RemoteException {
        return this.mOrganicInterface.HAL.m1Auth(b, b2, bArr, bArr2, iArr);
    }

    public boolean Javam1ReadBlock(byte b, byte[] bArr, int[] iArr) throws RemoteException {
        iArr[0] = -1;
        OrganicDriver organicDriver = this.mOrganicInterface;
        if (organicDriver != null) {
            return organicDriver.HAL.m1ReadBlock(b, bArr, iArr);
        }
        return false;
    }

    public boolean Javam1WriteBlock(byte b, byte[] bArr, int[] iArr) throws RemoteException {
        iArr[0] = -1;
        OrganicDriver organicDriver = this.mOrganicInterface;
        if (organicDriver != null) {
            return organicDriver.HAL.m1WriteBlock(b, bArr, iArr);
        }
        return false;
    }

    public boolean Javam1ValueOps(int i, byte b, int i2, int[] iArr) throws RemoteException {
        OrganicDriver organicDriver = this.mOrganicInterface;
        if (organicDriver != null) {
            return organicDriver.HAL.m1ValueOps(i, b, i2, iArr);
        }
        return false;
    }

    public boolean JavaMagStripeRead(int i, String[] strArr, String[] strArr2, String[] strArr3) throws InterruptedException, RemoteException {
        OrganicDriver organicDriver = this.mOrganicInterface;
        if (organicDriver != null) {
            return organicDriver.HAL.magStripeRead(i, strArr, strArr2, strArr3);
        }
        return false;
    }

    public void JavaBeep() throws RemoteException {
        OrganicDriver organicDriver = this.mOrganicInterface;
        if (organicDriver != null) {
            organicDriver.HAL.Beep();
            return;
        }
        // ⭐ Fallback tanpa resource `R.raw.beep` milik vendor app.
        //   Reader DECARD punya buzzer ⇒ pakai API native-nya.
        try {
            com.decard.NDKMethod.BasicOper.dc_beep(50);
        } catch (Throwable ignored) {
            // Buzzer tidak tersedia — bukan kondisi fatal.
        }
    }

    public void JavaLed(byte b, boolean z) throws RemoteException {
        OrganicDriver organicDriver = this.mOrganicInterface;
        if (organicDriver != null) {
            organicDriver.HAL.Led(b, z);
        }
    }

    public boolean JavaStorageExists() {
        OrganicDriver organicDriver = this.mOrganicInterface;
        if (organicDriver != null) {
            return organicDriver.HAL.storageExists();
        }
        return false;
    }

    public boolean JavaStorageReadInfo(int[] iArr, int[] iArr2, int[] iArr3) {
        OrganicDriver organicDriver = this.mOrganicInterface;
        if (organicDriver != null) {
            return organicDriver.HAL.storageReadInfo(iArr, iArr2, iArr3);
        }
        return false;
    }

    public boolean JavaStorageReadBlockInfo(int i, int[] iArr, int[] iArr2) {
        OrganicDriver organicDriver = this.mOrganicInterface;
        if (organicDriver != null) {
            return organicDriver.HAL.storageReadBlockInfo(i, iArr, iArr2);
        }
        return false;
    }

    public boolean JavaStorageReadBlock(int i, byte[] bArr) {
        OrganicDriver organicDriver = this.mOrganicInterface;
        if (organicDriver != null) {
            return organicDriver.HAL.storageReadBlock(i, bArr);
        }
        return false;
    }

    public boolean JavaStorageEraseBlock(int i) {
        OrganicDriver organicDriver = this.mOrganicInterface;
        if (organicDriver != null) {
            return organicDriver.HAL.storageEraseBlock(i);
        }
        return false;
    }

    public boolean JavaStorageWriteBlock(int i, byte[] bArr) {
        OrganicDriver organicDriver = this.mOrganicInterface;
        if (organicDriver != null) {
            return organicDriver.HAL.storageWriteBlock(i, bArr);
        }
        return false;
    }

    public boolean JavaExtendedBCAlibVer(String[] strArr) {
        if (secondaryIntfAvail()) {
            return this.mSecondaryOrganicInterface.HAL.extendedBCAlibVer(strArr);
        }
        return false;
    }

    public byte[] JavaExtendedBCAisMyCard() {
        if (secondaryIntfAvail()) {
            return this.mSecondaryOrganicInterface.HAL.extendedBCAisMyCard();
        }
        return null;
    }

    public boolean JavaExtendedBCAsetConfig(String str, String str2) {
        if (secondaryIntfAvail()) {
            return this.mSecondaryOrganicInterface.HAL.extendedBCAsetConfig(str, str2);
        }
        return false;
    }

    public String JavaExtendedBCAgetConfig() {
        return secondaryIntfAvail() ? this.mSecondaryOrganicInterface.HAL.extendedBCAgetConfig() : "";
    }

    public byte[] JavaExtendedBCAbalance() {
        if (secondaryIntfAvail()) {
            return this.mSecondaryOrganicInterface.HAL.extendedBCAbalance();
        }
        return null;
    }

    public boolean JavaExtendedBCAsession_1(String str, String str2, String[] strArr, int[] iArr) {
        if (secondaryIntfAvail()) {
            return this.mSecondaryOrganicInterface.HAL.extendedBCAsession_1(str, str2, strArr, iArr);
        }
        return false;
    }

    public boolean JavaExtendedBCAsession_2(String str, int[] iArr) {
        if (secondaryIntfAvail()) {
            return this.mSecondaryOrganicInterface.HAL.extendedBCAsession_2(str, iArr);
        }
        return false;
    }

    public byte[] JavaExtendedBCAtopup_1(String str, String str2, String str3, String str4, int i) {
        if (secondaryIntfAvail()) {
            return this.mSecondaryOrganicInterface.HAL.extendedBCAtopup_1(str, str2, str3, str4, i);
        }
        return null;
    }

    public byte[] JavaExtendedBCAtopup_2(String str) {
        if (secondaryIntfAvail()) {
            return this.mSecondaryOrganicInterface.HAL.extendedBCAtopup_2(str);
        }
        return null;
    }

    public boolean JavaExtendedBCAreversal(String str, String[] strArr, int[] iArr) {
        if (secondaryIntfAvail()) {
            return this.mSecondaryOrganicInterface.HAL.extendedBCAreversal(str, strArr, iArr);
        }
        return false;
    }

    public boolean JavaExtendedBCAlastreport(String[] strArr, int[] iArr) {
        if (secondaryIntfAvail()) {
            return this.mSecondaryOrganicInterface.HAL.extendedBCAlastreport(strArr, iArr);
        }
        return false;
    }

    public byte[] JavaExtendedBCAcardInfo(String str) {
        if (secondaryIntfAvail()) {
            return this.mSecondaryOrganicInterface.HAL.extendedBCAcardInfo(str);
        }
        return null;
    }

    public byte[] JavaExtendedIterate(byte[] bArr) {
        if (secondaryIntfAvail()) {
            return this.mSecondaryOrganicInterface.HAL.extendedIterate(bArr);
        }
        return null;
    }

    /**
     * ⭐⭐⭐ DES 3-EDE (DESede) CBC tanpa padding — **WAJIB ADA**.
     *
     * <p>⭐⭐⭐ INI AKAR CRASH {@code jmethodID was NULL} (F8.2c).
     * {@code libnative-lib.so} mencari method ini lewat
     * {@code FindClass("com/medicom/dudikov/mybanklibrary/halDriver")} +
     * {@code GetMethodID(cls, "des3ede3cbcEncript", "([B[B[B[B)V")}.
     * Method hilang ⇒ {@code jmethodID} NULL ⇒ ART CheckJNI ⇒ SIGABRT.
     *
     * <p>⭐ Urutan parameter = <b>PERSIS vendor</b> (3 sumber independen:
     * bytecode JADX vendor, call-site {@code nativeLib.generateDebugCert()},
     * dan dump register DEX vendor):
     * <pre>
     *   param 1 = IV    (8 byte)
     *   param 2 = KEY   (24 byte, DESede)
     *   param 3 = DATA  (kelipatan 8 byte)
     *   param 4 = OUT   (buffer keluaran)
     * </pre>
     * <b>Kalau dibalik, data keluar jadi rusak (tidak crash).</b>
     *
     * <p>Algoritme = identik vendor: {@code DESede/CBC/NoPadding}
     * (bukan 2-key EDE2, bukan padding).
     *
     * ⚠️ Method ini **package-private + instance method** persis vendor
     * (DEX access flags: {@code static=false}). Kalau diubah jadi static,
     * ART CheckJNI akan menolak pemanggilan dari native.
     */
    void des3ede3cbcEncript(byte[] iv, byte[] key, byte[] data, byte[] out) {
        byte[] result = des3ede3cbcEncryptIvKeyData(iv, key, data);
        if (result.length > 0) {
            // ⭐ Vendor memakai `out.length` mentah → AIOOBE kalau buffer
            //   keluaran lebih besar dari hasil. `Math.min` memberi byte
            //   identik pada semua kasus sah (panjang sama) tanpa crash.
            System.arraycopy(result, 0, out, 0, Math.min(result.length, out.length));
        }
    }

    /**
     * ⭐ Inti kriptografi DESede/CBC/NoPadding — dipisah agar bisa diuji
     * tanpa instance {@code halDriver} (butuh {@code Context}).
     *
     * <p>⭐ Golden vector (OpenSSL {@code des-ede3-cbc -nopad}) diuji di
     * {@code HalDriverContractTest}.
     */
    public static byte[] des3ede3cbcEncryptIvKeyData(byte[] iv, byte[] key, byte[] data) {
        try {
            Cipher cipher = Cipher.getInstance("DESede/CBC/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "DESede"), new IvParameterSpec(iv));
            return cipher.doFinal(data);
        } catch (GeneralSecurityException e) {
            // ⭐ Vendor melempar checked exception; di sini dibungkus supaya
            //   stack trace tetap informatif saat dipanggil dari JNI.
            throw new IllegalStateException("DESede/CBC/NoPadding gagal: " + e.getMessage(), e);
        }
    }

    public void close() {
        OrganicDriver organicDriver = this.mOrganicInterface;
        if (organicDriver != null) {
            organicDriver.HAL.close();
        }
    }

}
