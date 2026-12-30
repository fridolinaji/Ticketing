#!/bin/sh
# ⭐⭐⭐ COLLECTOR KOMPREHENSIF — Gate Decard P18Q (30 Des 2026)
#
# Mengumpulkan SEMUA informasi yang relevan untuk flow Gate:
#   identitas · network · USB · serial · app vendor · app kita · barrier ·
#   reader · DOLAN server · services init · properties · logcat
#
# Jalankan:  sh /data/local/tmp/collect-gate.sh > /sdcard/gate-collect.txt 2>&1
# Tarik:     adb pull /sdcard/gate-collect.txt
#
# ⚠️ READ-ONLY. Tidak mengubah apa pun di device.
SEP="=========================================================================="
sec() { echo ""; echo "$SEP"; echo "== $1"; echo "$SEP"; }

sec "0. WAKTU & IDENTITAS"
date
echo "uptime: $(uptime)"
echo "--- properties inti ---"
for p in ro.product.model ro.product.brand ro.product.manufacturer ro.product.device \
         ro.product.board ro.board.platform ro.hardware ro.build.version.release \
         ro.build.version.sdk ro.build.id ro.build.display.id ro.build.type \
         ro.build.characteristics ro.build.date ro.serialno ro.bootloader \
         ro.debuggable ro.secure service.adb.tcp.port persist.adb.tcp.port \
         sys.usb.config sys.usb.state persist.sys.usb.config ro.sf.lcd_density \
         ro.sys.usb.charging.only dalvik.vm.heapsize; do
  v=$(getprop "$p")
  [ -n "$v" ] && echo "  $p = $v"
done
echo "--- board / serial dari device tree ---"
cat /proc/device-tree/model 2>/dev/null; echo
echo "--- SELinux ---"
echo "  getenforce = $(getenforce 2>/dev/null)"
echo "--- root? ---"
echo "  which su  = $(which su 2>/dev/null)"
echo "  id shell  = $(id 2>/dev/null)"

sec "1. NETWORK"
echo "--- interfaces ---"
ip -o addr 2>/dev/null | sed 's/^/  /'
echo "--- routes ---"
ip route 2>/dev/null | sed 's/^/  /'
echo "--- wifi ---"
dumpsys wifi 2>/dev/null | grep -iE "mWifiInfo|SSID:|BSSID|Supplicant state|WifiInfo" | head -12 | sed 's/^/  /'
echo "--- ARP / neighbor ---"
cat /proc/net/arp 2>/dev/null | sed 's/^/  /'
echo "--- ping server DOLAN vendor (192.168.2.50:12345) ---"
ping -c 2 -W 2 192.168.2.50 2>&1 | tail -3 | sed 's/^/  /'
echo "--- port scan localhost-ish vendor ---"
for p in 12345 80 8080 1234; do
  (echo > /dev/tcp/192.168.2.50/$p) 2>/dev/null && echo "  192.168.2.50:$p TERBUKA" || echo "  192.168.2.50:$p tertutup"
done

sec "2. USB TOPOLOGY"
echo "--- devices di sysfs ---"
for d in /sys/bus/usb/devices/*/; do
  n=$(basename "$d")
  v=$(cat "$d/idVendor" 2>/dev/null); p=$(cat "$d/idProduct" 2>/dev/null)
  c=$(cat "$d/bDeviceClass" 2>/dev/null)
  [ -n "$v" ] && echo "  $n  $v:$p class=$c  mfr=$(cat "$d/manufacturer" 2>/dev/null)  prod=$(cat "$d/product" 2>/dev/null)  devnum=$(cat "$d/devnum" 2>/dev/null)"
done
echo "--- /dev/bus/usb ---"
ls -l /dev/bus/usb/*/ 2>/dev/null | sed 's/^/  /'
echo "--- gadget (device-side) ---"
for g in /sys/class/android_usb/*/; do echo "  $(basename $g): state=$(cat $g/state 2>/dev/null)"; done
echo "--- host controller ---"
for h in /sys/class/usb_host/*/; do echo "  $(basename $h): state=$(cat $h/state 2>/dev/null)"; done

sec "3. NODE SERIAL & BOARD"
echo "--- /dev/ttyS* /dev/dc_* /dev/tty* (dengan mode) ---"
ls -l /dev/ttyS* /dev/dc_* /dev/ttyUSB* /dev/ttyACM* 2>/dev/null | sed 's/^/  /'
echo "--- device tree serial aliases ---"
for n in serial0 serial1 serial2 serial3; do
  echo "  $n = $(cat /proc/device-tree/$n/path 2>/dev/null) status=$(cat /proc/device-tree/$n/status 2>/dev/null)"
done
echo "--- spi devices ---"
ls /sys/class/spi_master/ 2>/dev/null | sed 's/^/  spi_master: /'
echo "--- vendor / driver hints untuk palang ---"
grep -rl "ttyS2\|dc_spi" /vendor/etc /system/etc 2>/dev/null | head -10 | sed 's/^/  /'

sec "4. APP VENDOR (DECARD DOLAN)"
VP=co.id.mdd.gatep18q
echo "--- package ---"
pm path $VP 2>/dev/null | sed 's/^/  /'
dumpsys package $VP 2>/dev/null | grep -E "versionName|versionCode|userId=|codePath|firstInstallTime|lastUpdateTime|flags=" | head -10 | sed 's/^/  /'
echo "--- permissions ---"
dumpsys package $VP 2>/dev/null | grep -E "^\s+android\.permission|^\s+com\.|^\s+org\." | head -25 | sed 's/^/  /'
echo "--- activities / services / receivers (exposed) ---"
dumpsys package $VP 2>/dev/null | grep -iE "Activity Resolver|Service Resolver|Receiver Resolver" -A 30 | grep -iE "co\.id\.mdd" | head -20 | sed 's/^/  /'
echo "--- intent filters (package dump) ---"
dumpsys package $VP 2>/dev/null | grep -iE "action|category|data " | head -25 | sed 's/^/  /'
echo "--- proses vendor hidup? ---"
ps -A 2>/dev/null | grep -iE "gatep18q|mdd|dolan" | sed 's/^/  /'

sec "5. APP KITA"
MP=id.mdd.ticketing.gate
pm path $MP 2>/dev/null | sed 's/^/  /'
dumpsys package $MP 2>/dev/null | grep -E "versionName|versionCode|userId=|flags=" | head -6 | sed 's/^/  /'
echo "--- data dir (isi) ---"
ls -l /data/data/$MP/shared_prefs/ 2>&1 | head -10 | sed 's/^/  /'
echo "--- data dir lain ---"
ls /data/data/$MP/ 2>&1 | head -10 | sed 's/^/  /'
echo "--- proses kita ---"
ps -A 2>/dev/null | grep -i "ticketing" | sed 's/^/  /'

sec "6. SEMUA APLIKASI TERINSTALL (cari stack DOLAN/DECARD)"
pm list packages 2>/dev/null | sed 's/package://' | grep -iE "mdd|decard|dolan|gate|id\.mdd" | sed 's/^/  /'

sec "7. INIT / BOOT SERVICE (apa yang start app vendor & pegang port palang)"
for d in /vendor/etc/init /system/etc/init; do
  [ -d "$d" ] && ls "$d" 2>/dev/null | head -40 | sed "s|^|  $d/|"
done
echo "--- rc / init scripts yang menyebut gatep18q / dc_spi / ttyS2 ---"
grep -rl "gatep18q\|dc_spi\|ttyS2" /vendor/etc/init /system/etc/init /system/bin 2>/dev/null | head -10 | sed 's/^/  /'

sec "8. LOGCAT VENDOR (ringkas 60 baris terakhir)"
logcat -d -v time 2>/dev/null | grep -iE "gatep18q|decard|dc_|ttyS2|spi|Serial" | tail -60 | sed 's/^/  /'

sec "9. LOGCAT KITA (ringkas 60 baris terakhir)"
logcat -d -v time 2>/dev/null | grep -iE "GateBarrier|GateSerial|GateReader|MddNative|VendorNative|Decard|GateRepository|CardReader" | tail -60 | sed 's/^/  /'

sec "10. SELINUX DENIAL TERKAIT (100 terakhir)"
logcat -d 2>/dev/null | grep -E "avc: denied" | tail -100 | sed 's/^/  /'

sec "11. MEMORI & BATERAI"
cat /proc/meminfo 2>/dev/null | head -4 | sed 's/^/  /'
dumpsys battery 2>/dev/null | head -8 | sed 's/^/  /'

sec "12. STORAGE"
df -h /data /system 2>/dev/null | sed 's/^/  /'

sec "SELESAI"
echo "generated: $(date)"
