<?php

namespace Tests\Feature;

use Tests\TestCase;

/** Root harus mengarahkan ke dashboard (atau ke login bila belum login). */
class ExampleTest extends TestCase
{
    public function test_root_redirects_to_dashboard_or_login(): void
    {
        $this->get('/')->assertRedirect('/dashboard');
        $this->get('/dashboard')->assertRedirect('/login');
    }

    public function test_health_endpoint_is_ok(): void
    {
        $this->getJson('/api/health')->assertOk()->assertJson(['status' => 'ok']);
    }
}
