package com.medicom.dcard_d8_nlibrary;

import android.content.Context;
import android.nfc.Tag;
import android.os.RemoteException;
import android.util.Log;
import com.decard.NDKMethod.BasicOper;
import com.medicom.organicdrv.HalInterface;
import com.medicom.organicdrv.OrganicDriver;
import com.medicom.organicdrv.utilsLib;
import java.io.IOException;

public class dcard_d8_nDriver extends OrganicDriver {
    private final String TAG = "D8-N Driver";
    private boolean isConnectService = false;

    public dcard_d8_nDriver(Context context) throws Exception {
        bindHAL(new HalInterface() {
            private final int LANG_CHINESE = 0;
            private final int LANG_ENGLISH = 1;
            private final int CARD_TYPE_A = 0;
            private final int CARD_TYPE_B = 1;
            private final int CARD_MODE_IDLE = 0;
            private final int CARD_MODE_ALL = 1;

            @Override
            public byte[] extendedBCAbalance() {
                return new byte[0];
            }

            @Override
            public byte[] extendedBCAcardInfo(String str) {
                return new byte[0];
            }

            @Override
            public String extendedBCAgetConfig() {
                return null;
            }

            @Override
            public byte[] extendedBCAisMyCard() {
                return new byte[0];
            }

            @Override
            public boolean extendedBCAlastreport(String[] strArr, int[] iArr) {
                return false;
            }

            @Override
            public boolean extendedBCAlibVer(String[] strArr) {
                return false;
            }

            @Override
            public boolean extendedBCAreversal(String str, String[] strArr, int[] iArr) {
                return false;
            }

            @Override
            public boolean extendedBCAsession_1(String str, String str2, String[] strArr, int[] iArr) {
                return false;
            }

            @Override
            public boolean extendedBCAsession_2(String str, int[] iArr) {
                return false;
            }

            @Override
            public boolean extendedBCAsetConfig(String str, String str2) {
                return false;
            }

            @Override
            public byte[] extendedBCAtopup_1(String str, String str2, String str3, String str4, int i) {
                return new byte[0];
            }

            @Override
            public byte[] extendedBCAtopup_2(String str) {
                return new byte[0];
            }

            @Override
            public byte[] extendedIterate(byte[] bArr) {
                return new byte[0];
            }

            @Override
            public void isodepClear() throws IOException {
            }

            @Override
            public byte[] isodepSet(Tag tag) throws IOException {
                return null;
            }

            @Override
            public boolean magStripeRead(int i, String[] strArr, String[] strArr2, String[] strArr3) throws InterruptedException, RemoteException {
                return false;
            }

            @Override
            public boolean samExists(int i) throws InterruptedException, RemoteException {
                return true;
            }

            @Override
            public boolean storageEraseBlock(int i) {
                return false;
            }

            @Override
            public boolean storageExists() {
                return false;
            }

            @Override
            public boolean storageReadBlock(int i, byte[] bArr) {
                return false;
            }

            @Override
            public boolean storageReadBlockInfo(int i, int[] iArr, int[] iArr2) {
                return false;
            }

            @Override
            public boolean storageReadInfo(int[] iArr, int[] iArr2, int[] iArr3) {
                return false;
            }

            @Override
            public boolean storageWriteBlock(int i, byte[] bArr) {
                return false;
            }

            private boolean selectSamSlot(int i) {
                int i2 = 2;
                if (i != 0) {
                    if (i == 1) {
                        i2 = 3;
                    } else if (i != 2) {
                        i2 = i != 15 ? 0 : 1;
                    } else {
                        i2 = 4;
                    }
                }
                return BasicOper.dc_setcpu(i2).startsWith("0000");
            }

            @Override
            public void initializeDriver(Context context2) throws Exception {
                BasicOper.dc_setLanguageEnv(1);
                if (BasicOper.dc_open("AUSB", context2, "", 0) > 0) {
                    dcard_d8_nDriver.this.isConnectService = true;
                }
            }

            @Override
            public String deviceSN() throws RemoteException {
                String strDc_getver = BasicOper.dc_getver();
                return strDc_getver.startsWith("0000") ? strDc_getver.substring(4) : "";
            }

            @Override
            public byte[] samPowerOn(int i) throws InterruptedException, RemoteException {
                if (selectSamSlot(i)) {
                    return utilsLib.HexStringToByteArray(BasicOper.dc_cpureset_hex().substring(5));
                }
                return null;
            }

            @Override
            public void samPowerOff(int i) throws RemoteException {
                BasicOper.dc_cpudown();
            }

            @Override
            public byte[] samSendApdu(int i, byte[] bArr) throws RemoteException {
                String strDc_cpuapduInt_hex = BasicOper.dc_cpuapduInt_hex(utilsLib.ByteArrayToHexString(bArr, 0, bArr.length));
                if (strDc_cpuapduInt_hex.startsWith("0000")) {
                    return utilsLib.HexStringToByteArray(strDc_cpuapduInt_hex.substring(5));
                }
                return null;
            }

            @Override
            public byte[] clDetect(int i, int[] iArr) throws InterruptedException, RemoteException {
                if (BasicOper.dc_reset().startsWith("0000") && BasicOper.dc_config_card(0).startsWith("0000")) {
                    String strDc_card_n_hex = BasicOper.dc_card_n_hex(1);
                    Log.d("D8Driver", "CLDetect:" + strDc_card_n_hex);
                    String[] strArrSplit = strDc_card_n_hex.split("\\|");
                    if (strArrSplit[0].startsWith("0000") && strArrSplit.length > 1) {
                        String str = strArrSplit[1];
                        if (str.length() % 2 == 0) {
                            return utilsLib.HexStringToByteArray(str);
                        }
                        return utilsLib.HexStringToByteArray("0" + str);
                    }
                }
                return null;
            }

            @Override
            public void clDisconnect() throws IOException, RemoteException {
                BasicOper.dc_halt();
            }

            @Override
            public byte[] clSendApdu(byte[] bArr) throws RemoteException, IOException {
                String strDc_procommandInt_hex = BasicOper.dc_procommandInt_hex(utilsLib.ByteArrayToHexString(bArr, 0, bArr.length), 7);
                if (strDc_procommandInt_hex.startsWith("0000")) {
                    return utilsLib.HexStringToByteArray(strDc_procommandInt_hex.substring(5));
                }
                return null;
            }

            @Override
            public byte[] desfireSendApdu(byte[] bArr) throws RemoteException, IOException {
                return clSendApdu(bArr);
            }

            @Override
            public boolean m1Auth(byte b, byte b2, byte[] bArr, byte[] bArr2, int[] iArr) throws RemoteException {
                int i = b2 == 65 ? 0 : 4;
                int i2 = b >> 2;
                // ⭐ INSTRUMEN DIAGNOSTIK (9 Des 2026, Sesi C Tahap 7).
                // Native memanggil balik ke Java lewat `mifareAuthJNI` -> method
                // ini. Kita catat SEKTOR + sidik jari kunci (SHA-256 6 hex),
                // **tidak pernah** nilai kunci mentah.
                android.util.Log.i("dcard_d8_nDriver",
                        "TRACE m1Auth keyTypeByte=" + b2 + " block=" + b + " sector=" + i2
                                + " keyLen=" + (bArr == null ? -1 : bArr.length)
                                + " keyFp=" + keyFingerprint(bArr));
                // ⭐⭐⭐ DEFENSIF (4 Des 2026, Sesi C Tahap 2B).
                //
                // Bukti: saat native memanggil m1Auth tanpa kartu / tanpa
                // kunci yang ter-derive, ia mengirim byte[] dengan `length`
                // kacau (0x08000008). `utilsLib.ByteArrayToHexString` lalu
                // melempar ArrayIndexOutOfBoundsException, dan karena
                // exception itu masih "pending" ketika native memanggil
                // GetIntArrayElements, ART membatalkan proses (SIGABRT).
                //
                // Kunci sektor MIFARE = 6 byte. Kalau bukan 6 byte ⇒ tolak
                // (return false), JANGAN sampai crash proses.
                if (bArr == null || bArr.length != 6) {
                    android.util.Log.w("dcard_d8_nDriver", "m1Auth ditolak: kunci bukan 6 byte");
                    return false;
                }
                // ⭐⭐⭐ PENANGGAP KUNCI SEKTOR TURUNAN (Sesi C Tahap 2H, 5 Des 2026).
                //
                // Native `libnative-lib.so` mengirim kunci sektor 6 byte ke
                // sini setiap kali mau auth. Selama ini byte itu langsung
                // dibuang. Sekarang kita simpan DI MEMORI SAJA supaya probe
                // bisa memakai kunci yang sama untuk auth sektor la
                // (tanpa memalsukan key dari statis).
                //
                // ⚠️ Nilai kunci TIDAK dicetak, tidak disimpan ke disk.
                //    Hanya aktif kalau probe mengaktifkan penangkapan.
                id.mdd.ticketing.cardreadervendor.VendorAuthKeyCapture.INSTANCE.record(b, i, bArr);
                return BasicOper.dc_load_key_hex(i, i2, utilsLib.ByteArrayToHexString(bArr)).startsWith("0000") && BasicOper.dc_authentication(i, i2).startsWith("0000");
            }

            @Override
            public boolean m1ReadBlock(byte b, byte[] bArr, int[] iArr) throws RemoteException {
                android.util.Log.i("dcard_d8_nDriver", "TRACE m1ReadBlock block=" + b);
                String strDc_read_hex = BasicOper.dc_read_hex(b);
                if (!strDc_read_hex.startsWith("0000")) {
                    return false;
                }
                System.arraycopy(utilsLib.HexStringToByteArray(strDc_read_hex.substring(5)), 0, bArr, 0, bArr.length);
                return true;
            }

            @Override
            public boolean m1WriteBlock(byte b, byte[] bArr, int[] iArr) throws RemoteException {
                android.util.Log.i("dcard_d8_nDriver", "TRACE m1WriteBlock block=" + b);
                // ⭐ DEFENSIF — lihat catatan pada m1Auth (bukan 16 byte ⇒ tolak).
                if (bArr == null || bArr.length != 16) {
                    android.util.Log.w("dcard_d8_nDriver", "m1WriteBlock ditolak: data bukan 16 byte");
                    return false;
                }
                return BasicOper.dc_write_hex(b, utilsLib.ByteArrayToHexString(bArr)).startsWith("0000");
            }

            @Override
            public boolean m1ValueOps(int i, byte b, int i2, int[] iArr) throws RemoteException {
                android.util.Log.i("dcard_d8_nDriver",
                        "TRACE m1ValueOps op=" + (i == 0 ? "increment" : "decrement") + " block=" + b + " amount=" + i2);
                String strDc_decrement;
                if (i == 0) {
                    strDc_decrement = BasicOper.dc_increment(b, i2);
                } else {
                    strDc_decrement = BasicOper.dc_decrement(b, i2);
                }
                return strDc_decrement.startsWith("0000");
            }

            @Override
            public void Beep() throws RemoteException {
                BasicOper.dc_beep(50);
            }

            @Override
            public void Led(byte b, boolean z) throws RemoteException {
                BasicOper.dc_ctlled(b, z ? 1 : 0);
            }

            @Override
            public void close() {
                BasicOper.dc_exit();
            }
        });
        this.HAL.initializeDriver(context);
    }

    /**
     * ⭐ Sidik jari non-reversible kunci 6 byte (SHA-256, 6 hex pertama).
     *
     * Dipakai untuk diagnosa trace native **tanpa** pernah mencetak kunci.
     */
    private static String keyFingerprint(byte[] key) {
        if (key == null) {
            return "null";
        }
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(key);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 3; i++) {
                sb.append(String.format("%02X", digest[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return "err";
        }
    }
}
