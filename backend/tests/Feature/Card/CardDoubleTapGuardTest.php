<?php

namespace Tests\Feature\Card;

use App\Support\Prepaid\TicketingCode;
use Tests\TestCase;

/**
 * ⭐ FASE 1 — kode error anti-double-scan.
 *
 * ⭐ 4116 dipilih karena 4111–4115 & 4135 sudah dipakai vendor
 *   (terverifikasi di `TicketingCode.php` 17 Des 2026).
 */
class CardDoubleTapGuardTest extends TestCase
{
    public function test_kode_double_scan_terdefinisi(): void
    {
        $this->assertSame(4116, TicketingCode::ERROR_DOUBLE_SCAN);
    }
}
