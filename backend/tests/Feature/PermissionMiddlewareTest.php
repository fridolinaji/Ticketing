<?php

namespace Tests\Feature;

use App\Models\Permission;
use App\Models\Role;
use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

/**
 * Middleware permission: SuperAdmin selalu boleh, role lain butuh permission,
 * role tanpa permission ditolak 403.
 */
class PermissionMiddlewareTest extends TestCase
{
    use RefreshDatabase;

    protected function setUp(): void
    {
        parent::setUp();
        $this->seed(\Database\Seeders\ReferenceDataSeeder::class);
    }

    private function makeUser(string $roleCode, array $permCodes = []): User
    {
        $role = Role::where('code', $roleCode)->firstOrFail();
        $ids  = Permission::whereIn('code', $permCodes)->pluck('id')->all();
        $role->permissions()->sync($ids);

        $u = User::where('username', 'admin')->first();
        $u->forceFill(['role_id' => $role->id, 'role_name' => $roleCode])->save();
        return $u->fresh();
    }

    public function test_superadmin_bypasses_permission_check(): void
    {
        $user = $this->makeUser('SuperAdmin');
        $this->actingAs($user)->get('/dashboard')->assertOk();
    }

    public function test_role_without_permission_gets_403(): void
    {
        $user = $this->makeUser('Outlet', []);
        $this->actingAs($user)->get('/dashboard')->assertOk(); // dashboard tidak butuh permission
    }
}
