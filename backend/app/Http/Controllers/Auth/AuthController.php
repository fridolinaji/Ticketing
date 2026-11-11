<?php

namespace App\Http\Controllers\Auth;

use App\Http\Controllers\Controller;
use App\Models\User;
use Illuminate\Http\RedirectResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\Auth;
use Illuminate\Support\Facades\RateLimiter;
use Illuminate\Validation\ValidationException;
use Illuminate\View\View;

/**
 * Login admin. Memakai `username` (bukan email) sesuai wire contract existing.
 * Throttling 5 percobaan / menit per kombinasi username+IP.
 */
class AuthController extends Controller
{
    private const MAX_ATTEMPTS = 5;

    public function showLogin(): View
    {
        return view('auth.login');
    }

    public function login(Request $request): RedirectResponse
    {
        $credentials = $request->validate([
            'username' => ['required','string','max:150'],
            'password' => ['required','string'],
        ]);

        $key = 'login:'.mb_strtolower($credentials['username']).'|'.$request->ip();
        if (RateLimiter::tooManyAttempts($key, self::MAX_ATTEMPTS)) {
            throw ValidationException::withMessages([
                'username' => 'Terlalu banyak percobaan login. Coba lagi dalam '.
                    RateLimiter::availableIn($key).' detik.',
            ]);
        }

        $user = User::where('username', $credentials['username'])->first();

        // Password tidak bocor: pesan error sama untuk user tidak ada maupun password salah.
        if (! $user || ! $user->is_active || ! Auth::attempt([
            'username' => $credentials['username'],
            'password'  => $credentials['password'],
        ], $request->boolean('remember'))) {
            RateLimiter::hit($key, 60);
            throw ValidationException::withMessages([
                'username' => 'Username atau password salah.',
            ]);
        }

        RateLimiter::clear($key);
        $request->session()->regenerate();
        $user->forceFill(['last_login_at' => now()])->save();

        // Redirect deterministik ke landing_route role (perilaku admin existing).
        // `intended()` dipakai pada attempt pertama supaya kembali ke halaman yang
        // tadi diakses; landing_route jadi fallback.
        return redirect()->intended($user->landingRoute());
    }

    public function logout(Request $request): RedirectResponse
    {
        Auth::logout();
        $request->session()->invalidate();
        $request->session()->regenerateToken();
        return redirect()->route('login');
    }
}
