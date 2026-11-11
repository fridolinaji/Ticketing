<?php

namespace Tests;

use Illuminate\Foundation\Testing\TestCase as BaseTestCase;

abstract class TestCase extends BaseTestCase
{
    protected function setUp(): void
    {
        parent::setUp();

        // Asset Vite belum tentu dibangun saat test -> jangan panggil @vite() di view.
        $this->withoutVite();
    }
}
