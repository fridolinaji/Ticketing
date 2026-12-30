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

# ⭐ Status bus host USB — dipakai untuk menilai apakah reader on-board
#   (NXP VID 0471) bisa dib Chihuahua, dan apakah restart adbd membuatnya
#   masuk mode gadget lagi (state=adb ⇒ host bus mati).
say "  --- status USB ---"
say "  sys.usb.state  : $(getprop sys.usb.state)"
say "  sys.usb.config : $(getprop sys.usb.config)"
for c in /sys/class/android_usb/android0/state /sys/class/android_usb/android0/enable; do
    if [ -e "$c" ]; then say "  $c : $(cat $c 2>/dev/null)"; fi
done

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

# ⭐ Status USB SETELAH restart adbd — kalau `sys.usb.state` kembali jadi
#   `adb`, berarti device masuk mode gadget ⇒ BUS HOST USB mati ⇒ reader
#   on-board tidak akan terlihat. Reboot adalah jalur pemulihan (TANPA
#   mengubah sys.usb.* secara manual).
say "  --- status USB (setelah restart adbd) ---"
say "  sys.usb.state  : $(getprop sys.usb.state)"
say "  sys.usb.config : $(getprop sys.usb.config)"
for c in /sys/class/android_usb/android0/state /sys/class/android_usb/android0/enable; do
    if [ -e "$c" ]; then say "  $c : $(cat $c 2>/dev/null)"; fi
done
say "  LIST USB (bus host):"
for d in /sys/bus/usb/devices/*; do
    [ -e "$d" ] || continue
    say "    $(basename $d) vid=$(cat $d/idVendor 2>/dev/null) pid=$(cat $d/idProduct 2>/dev/null)"
done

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
