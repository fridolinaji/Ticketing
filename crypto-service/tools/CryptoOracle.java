import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * ⭐ Oracle Java untuk validasi silang implementasi PHP.
 *
 * Menyalin PERSIS algoritma dari `id.mdd.mifare_mdd_lib.services.ApiUtils`
 * (APK loket existing):
 *
 *   initDeriveKey():
 *     key1str = hex(AES_CBC_PKCS5(mk.encoded, mc))          // IV = 16 byte NOL
 *     key2B16 = hex(AES_CBC_PKCS5(key1str.getBytes(), wk)[0..15])
 *     dk      = new SecretKeySpec(key2B16.getBytes(UTF_8), "AES")
 *
 *   encryptRequest(str):
 *     bytes  = str.getBytes(UTF_8)
 *     cipher = AES/CBC/PKCS5Padding, IV = 16 byte NOL, key = dk
 *     return Base64.encodeToString(cipher.doFinal(bytes), Base64.DEFAULT)
 *
 * Jalankan:
 *   java CryptoOracle <mkHex32> <mcHex32> <wkHex32> <plaintext>
 *
 * Keluaran (satu baris per item, dipisah "|"):
 *   dkHex | ciphertextHex | base64Default | base64Plain
 */
public final class CryptoOracle {

    public static void main(String[] args) throws Exception {
        if (args.length < 4) {
            System.err.println("Usage: CryptoOracle <mkHex32> <mcHex32> <wkHex32> <plaintext>");
            System.exit(2);
        }

        String mk = args[0];
        String mc = args[1];
        String wk = args[2];
        String plaintext = args[3];

        // ── initDeriveKey() ────────────────────────────────────────────
        byte[] encoded = mk.getBytes(StandardCharsets.UTF_8);
        byte[] stage1 = encryptData(encoded, new SecretKeySpec(mc.getBytes(StandardCharsets.UTF_8), "AES"));
        String key1str = toHex(stage1);
        byte[] key1bytes = key1str.getBytes(StandardCharsets.UTF_8);
        byte[] stage2 = encryptData(key1bytes, new SecretKeySpec(wk.getBytes(StandardCharsets.UTF_8), "AES"));
        byte[] key2b16 = new byte[16];
        System.arraycopy(stage2, 0, key2b16, 0, 16);
        String key2str = toHex(key2b16);
        byte[] dkBytes = key2str.getBytes(StandardCharsets.UTF_8);

        SecretKeySpec dk = new SecretKeySpec(dkBytes, "AES");

        // ── encryptRequest() ───────────────────────────────────────────
        byte[] ct = encryptData(plaintext.getBytes(StandardCharsets.UTF_8), dk);
        String b64Default = Base64.getEncoder().encodeToString(ct);
        // Android Base64.DEFAULT: 76 char per baris + newline di akhir
        StringBuilder b64Android = new StringBuilder();
        for (int i = 0; i < b64Default.length(); i += 76) {
            b64Android.append(b64Default, i, Math.min(i + 76, b64Default.length())).append('\n');
        }
        String b64Plain = Base64.getEncoder().encodeToString(ct);

        System.out.println(key2str + "|" + toHex(ct) + "|" + b64Android.toString().trim() + "|" + b64Plain);
    }

    private static byte[] encryptData(byte[] data, SecretKeySpec secretKey) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        byte[] iv = new byte[16]; // ⭐ IV = 16 byte NOL
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, new IvParameterSpec(iv));
        return cipher.doFinal(data);
    }

    private static String toHex(byte[] data) {
        StringBuilder sb = new StringBuilder(data.length * 2);
        for (byte b : data) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }
}
