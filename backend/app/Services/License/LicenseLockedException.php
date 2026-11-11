<?php

namespace App\Services\License;

use RuntimeException;

/** Dilempar ketika lisensi LOCKED/EXPIRED dan operasi tulis ditolak. */
class LicenseLockedException extends RuntimeException
{
    public function __construct(public readonly LicenseStatus $status, string $message = 'Lisensi terkunci')
    {
        parent::__construct($message);
    }
}
