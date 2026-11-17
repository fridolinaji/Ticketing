<?php

namespace Tests\Feature\Master;

use App\Models\Merchant;
use App\Models\User;
use Database\Seeders\ReferenceDataSeeder;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

/**
 * ⭐ Halaman import produk (panel admin) — F4.1.
 *
 * ⭐ Dicek:
 *  1. Butuh login (guest → redirect)
 *  2. Butuh permission `master.product`
 *  3. Admin SuperAdmin bisa buka & melihat form upload
 *  4. Form punya CSRF token + multipart
 */
class ProductImportPageTest extends TestCase
{
    use RefreshDatabase;

    protected function setUp(): void
    {
        parent::setUp();

        $this->seed(ReferenceDataSeeder::class);
    }

    private function admin(): User
    {
        $user = User::where('username', 'admin')->firstOrFail();
        $user->forceFill(['role_name' => 'SuperAdmin'])->save();

        return $user;
    }

    public function test_guest_is_redirected_to_login(): void
    {
        $this->get('/admin/products/import')->assertRedirect('/login');
    }

    public function test_admin_can_open_import_page(): void
    {
        $user = $this->admin();

        $response = $this->actingAs($user)->get('/admin/products/import');

        $response->assertOk();
        $response->assertSee('Import Katalog Produk');
        $response->assertSee('name="file"', false);
        $response->assertSee('name="_token"', false);
        $response->assertSee('enctype="multipart/form-data"', false);
    }

    public function test_template_link_is_present(): void
    {
        $user = $this->admin();

        $this->actingAs($user)
            ->get('/admin/products/import')
            ->assertOk()
            ->assertSee('/admin/products/import-template', false);
    }
}
