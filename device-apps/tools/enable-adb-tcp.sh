#!/system/bin/sh
# =============================================================================
#  enable-adb-tcp.sh  —  FASE A: nyalakan ADB over TCP (5555) di Gate P18Q
#
#  ⭐ TUJUAN: supaya Hermes bisa masuk ke Gate lewat WiFi (ADB TCP) tanpa
#     kabel USB, untuk diagnosis reader + palang.
#
#  ⭐ YANG TIDAK DILAKUKAN script ini (penting!):
#     - TIDAK mengubah sys.usb.* / svc usb setFunctions  → itu mematikan adbd
#       dan memicu reboot berulang (terbukti di lapangan).
#     - TIDAK melakukan reboot. Reboot dilakukan terpisah nanti, hanya bila
#       perlu memulihkan BUS HOST USB INTERNAL untuk reader on-board.
#
#  CARA PAKAI (dari PC, kabel USB terpasang):
#     adb push enable-adb-tcp.sh /sdcard/enable-adb-tcp.sh
#     adb shell sh /sdcard/enable-adb-tcp.sh
#     adb connect <IP_GATE>:5555
# =============================================================================

LOG=/sdcard/adb-tcp-enable.log
PORT=5555

say() {
    echo "$1"
    echo "$1" >> "$LOG" 2>/dev/null
}

: > "$LOG" 2>/dev/null

say "=============================================================="
say " enable-adb-tcp.sh (FASE A) — $(date)"
say "=============================================================="

say ""
say "[1/4] Status awal"
say "  model          : $(getprop ro.product.model)"
say "  android        : $(getprop ro.build.version.release)"
say "  adb tcp port   : $(getprop service.adb.tcp.port)"
say "  persist tcp    : $(getprop persist.adb.tcp.port)"
say "  adbd pid       : $(pidof adbd)"

say ""
say "[2/4] Mengaktifkan ADB over TCP (port $PORT)"
# persist.* agar tetap berlaku walau adbd di-restart / device reboot
setprop persist.adb.tcp.port $PORT
setprop service.adb.tcp.port $PORT
say "  persist.adb.tcp.port = $(getprop persist.adb.tcp.port)"
say "  service.adb.tcp.port = $(getprop service.adb.tcp.port)"

say ""
say "[3/4] Restart adbd agar membaca property TCP baru"
stop adbd
sleep 2
start adbd
sleep 4

say ""
say "[4/4] Verifikasi"
say "  adbd pid       : $(pidof adbd)"
say "  tcp port       : $(getprop service.adb.tcp.port) / persist $(getprop persist.adb.tcp.port)"

say ""
say "  --- info jaringan (untuk adb connect dari PC) ---"
say "  wlan0 ip       : $(ip -f inet addr show wlan0 2>/dev/null | grep -o 'inet [0-9.]*' | cut -d' ' -f2)"
say "  dhcp.wlan0.ip  : $(getprop dhcp.wlan0.ipaddress)"

say ""
say "=============================================================="
say " FASE A SELESAI. Sekarang dari PC jalankan:"
say "     adb connect <IP_GATE>:5555"
say " Jangan reboot dulu. Reboot hanya perlu nanti untuk reader."
say "=============================================================="
exit 0
