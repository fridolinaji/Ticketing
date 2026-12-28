<?php

namespace Tests\Feature\Gate;

use App\Models\Terminal;
use App\Models\TerminalIoProfile;
use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

/**
 * ⭐⭐⭐ Profil I/O per terminal (28 Des 2026).
 *
 * Konfigurasi reader & palang datang dari server ⇒ perangkat berbeda
 * (USB vs board/SPI, port palang berbeda, palang networked) **tidak butuh
 * rebuild APK**.
 *
 * Yang dikunci:
 *  1. Field di luar whitelist **dibuang** (profil server tak bisa menyuntik
 *     parameter asing ke perangkat).
 *  2. Nilai numerik **di-clamp** (baud, channel, hold, timeout).
 *  3. Mode/media tak dikenal ⇒ default aman.
 *  4. Roundtrip simpan → ambil.
 *  5. Terminal tanpa profil ⇒ profil kosong (device pakai default/heuristik).
 */
class TerminalIoProfileTest extends TestCase
{
    use RefreshDatabase;

    protected function setUp(): void
    {
        parent::setUp();
        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);
    }

    public function test_field_tak_dikenal_dibuang(): void
    {
        $out = TerminalIoProfile::normalize([
            'reader' => ['mode' => 'com', 'path' => '/dev/dc_spi32765.0', 'injeksi' => 'evil'],
            'barrier' => ['media' => 'serial', 'port' => '/dev/ttyS2', 'cmd_evil' => 'rm -rf /'],
        ]);

        $this->assertArrayNotHasKey('cmd_evil', $out['barrier']);
        $this->assertArrayNotHasKey('injeksi', $out['reader']);
        $this->assertSame('/dev/dc_spi32765.0', $out['reader']['path']);
    }

    public function test_nilai_numerik_di_clamp(): void
    {
        $out = TerminalIoProfile::normalize([
            'barrier' => [
                'media' => 'serial',
                'port' => '/dev/ttyS2',
                'channel' => 99,
                'open_hold_ms' => 5,
                'timeout_ms' => 999_999,
                'baud' => 0,
            ],
        ]);

        $barrier = $out['barrier'];
        $this->assertSame(4, $barrier['channel']);          // maks 4 channel
        $this->assertSame(500, $barrier['open_hold_ms']);   // min 500 ms
        $this->assertSame(10_000, $barrier['timeout_ms']);  // maks 10 detik
        $this->assertSame(0, $barrier['baud']);             // 0 → device pakai default
    }

    public function test_mode_reader_tak_dikenal_jadi_default_aman(): void
    {
        $out = TerminalIoProfile::normalize(['reader' => ['mode' => 'rootkit']]);
        $this->assertSame('auto_usb', $out['reader']['mode']);
    }

    public function test_media_palang_tak_dikenal_jadi_serial(): void
    {
        $out = TerminalIoProfile::normalize(['barrier' => ['media' => 'bluetooth', 'port' => '/dev/ttyS2']]);
        $this->assertSame('serial', $out['barrier']['media']);
    }

    public function test_roundtrip_simpan_dan_ambil(): void
    {
        $user = User::where('username', 'admin')->firstOrFail();
        $merchantId = (int) $user->merchant_id;
        $terminal = Terminal::where('merchant_id', $merchantId)->firstOrFail();

        $profile = [
            'reader' => ['mode' => 'com', 'path' => '/dev/dc_spi32765.0', 'baud' => 115200],
            'barrier' => ['media' => 'tcp', 'host' => '192.168.2.50', 'port' => '9911', 'channel' => 2],
        ];
        TerminalIoProfile::saveForTerminal((int) $terminal->id, $merchantId, $profile, (int) $user->id);

        $again = TerminalIoProfile::forTerminal((int) $terminal->id, $merchantId);
        $this->assertSame('com', $again['reader']['mode']);
        $this->assertSame('/dev/dc_spi32765.0', $again['reader']['path']);
        $this->assertSame('tcp', $again['barrier']['media']);
        $this->assertSame('192.168.2.50', $again['barrier']['host']);
        $this->assertSame('9911', $again['barrier']['port']);
        $this->assertSame(2, $again['barrier']['channel']);
    }

    public function test_terminal_tanpa_profil_menghasilkan_profil_kosong(): void
    {
        $user = User::where('username', 'admin')->firstOrFail();
        $merchantId = (int) $user->merchant_id;
        $terminal = Terminal::where('merchant_id', $merchantId)->firstOrFail();

        $this->assertSame([], TerminalIoProfile::forTerminal((int) $terminal->id, $merchantId));
    }

    public function test_profil_tenant_lain_tidak_bocor(): void
    {
        $user = User::where('username', 'admin')->firstOrFail();
        $merchantId = (int) $user->merchant_id;
        $terminal = Terminal::where('merchant_id', $merchantId)->firstOrFail();

        TerminalIoProfile::saveForTerminal((int) $terminal->id, $merchantId, [
            'barrier' => ['media' => 'serial', 'port' => '/dev/ttyS2'],
        ]);

        // tenant lain ⇒ tidak boleh melihat profil ini
        $this->assertSame([], TerminalIoProfile::forTerminal((int) $terminal->id, $merchantId + 999));
    }
}
