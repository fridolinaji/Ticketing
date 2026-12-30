#!/system/bin/sh
# =============================================================================
#  gate-barrier-test.sh  —  TES PALANG + READER YANG MENENTUKAN (run di device)
#
#  Meniru persis apa yang dilakukan aplikasi vendor DECARD, lalu mencatat
#  RESPONS MENTAH apa pun yang balik dari board — tidak ada parsing, tidak ada
#  strict-match, tidak ada auto-retry.
#
#  KENAPA ADA SKRIP INI:
#    · Peta path (dari DEX vendor co.id.mdd.gatep18q):
#        /dev/ttyS2         = PALANG   (GATE_INTERFACE_PORT, default)
#        /dev/dc_spi32765.0 = READER   (BasicOper.dc_open("COM", ...))
#        /dev/ttyHSL1       = FIRMWARE (FirmwareUpgrade.StartUpgrade)
#    · Channel palang = PENGATURAN OPERATOR (GATE_INTERFACE_OUT / Spinner
#      spGateOutputChannel) ⇒ bisa 1, 2, atau 3 ⇒ WAJIB disweep.
#    · Perintah vendor: *OUT<ch>ON# , *OUT<ch>OFF# , *TRIG<ch>#
#    · Aksinya asynchronous (tidak menunggu respons).
#
#  Jalankan:  adb shell sh /sdcard/gate-barrier-test.sh
#  Hasil   :  /sdcard/gate-barrier-diag.txt   (kirim / tarik file ini)
# =============================================================================

OUT=/sdcard/gate-barrier-diag.txt
PORTS="/dev/ttyS0 /dev/ttyS1 /dev/ttyS2 /dev/ttyS3 /dev/ttyHSL0 /dev/ttyHSL1 /dev/ttyHSL2 /dev/ttyUSB0"
BAUD=9600
WORK=/tmp/gbt

say() {
    echo "$1"
    echo "$1" >> "$OUT" 2>/dev/null
}

mkdir -p "$WORK" 2>/dev/null
: > "$OUT" 2>/dev/null

say "=============================================================="
say " gate-barrier-test.sh — $(date)"
say "=============================================================="

say ""
say "[0] Liberasi port dari aplikasi (supaya tidak 'resource busy')"
am force-stop id.mdd.ticketing.gate
am force-stop co.id.mdd.gatep18q
sleep 2
say "  aplikasi dihentikan"

say ""
say "[1] Device node yang ada"
for p in /dev/ttyS* /dev/ttyHSL* /dev/ttyUSB* /dev/dc_spi* /dev/dc_*; do
    [ -e "$p" ] && say "  $p"
done

say ""
say "[2] Status USB host controller (pembacaan reader USB butuh bus host hidup)"
say "  sys.usb.state      = $(getprop sys.usb.state)"
say "  sys.usb.config     = $(getprop sys.usb.config)"
say "  sys.usb.ffs.state  = $(getprop sys.usb.ffs.state)"
for c in /sys/class/android_usb/android0/state /sys/class/android_usb/android0/enable; do
    if [ -e "$c" ]; then say "  $c = $(cat $c 2>/dev/null)"; fi
done

say ""
say "[3] Node READER on-board (/dev/dc_spi*) — uji apa adanya + bukan TTY"
for p in /dev/dc_spi*; do
    [ -e "$p" ] || continue
    say "  -- $p"
    ls -l "$p" 2>/dev/null | sed 's/^/     ls : /'
    say "     stty : $(stty -F "$p" 2>&1 | head -1)"
    say "     (ENOTTY di sini = node ada tapi BUKAN tty ⇒ harus lewat"
    say "      BasicOper.dc_open(\"COM\", null, \"$p\", 115200))"
done

say ""
say "[4] Pindai port mana yang MERESPON (baud 9600, channel 1)"
RESPOND=''
for P in $PORTS; do
    [ -e "$P" ] || continue
    say ""
    say "--------------------------------------------------------------"
    say " PORTA: $P   (baud $BAUD, channel 1)"
    say "--------------------------------------------------------------"

    stty -F "$P" $BAUD raw -echo -echoe -echok 2>/dev/null
    say "  stty: $(stty -F "$P" 2>/dev/null | head -1)"

    TMP=$WORK/resp
    : > "$TMP"
    cat "$P" > "$TMP" 2>/dev/null &
    RD=$!
    sleep 1

    for CMD in '*OUT1ON#' '*OUT1OFF#' '*TRIG1#'; do
        say "  >> kirim $CMD"
        printf '%s' "$CMD" > "$P" 2>/dev/null
        sleep 1.2
    done

    sleep 2
    kill "$RD" 2>/dev/null

    if [ -s "$TMP" ]; then
        say "  << RAW RESPON (hexdump):"
        od -c "$TMP" 2>/dev/null | head -12 | sed 's/^/     /'
        say "  << RAW RESPON (teks):"
        cat "$TMP" 2>/dev/null | sed 's/^/     /'
        RESPOND="$RESPOND $P"
    else
        say "  << TIDAK ADA respons dari board di port ini"
    fi
    rm -f "$TMP"
done

say ""
say "[5] SWEEP channel 1..3 x baud pada port yang merespons"
say "    (channel palang = preference operator GATE_INTERFACE_OUT)"
if [ -z "$RESPOND" ]; then
    say "  Tidak ada port yang merespons ⇒ sweep dilewati."
    say "  ⇒ Palang kemungkinan besar di port yang TIDAK bisa dibuka user shell,"
    say "    atau mode COM/board — perlu eksekusi di dalam aplikasi."
else
    for P in $RESPOND; do
        for B in 9600 115200 19200; do
            for CH in 1 2 3; do
                say ""
                say "  --- $P  baud $B  channel $CH ---"
                stty -F "$P" $B raw -echo -echoe -echok 2>/dev/null
                TMP=$WORK/resp2
                : > "$TMP"
                cat "$P" > "$TMP" 2>/dev/null &
                RD=$!
                sleep 1
                CMD="*OUT${CH}OFF#"
                say "  >> kirim $CMD"
                printf '%s' "$CMD" > "$P" 2>/dev/null
                sleep 1.2
                kill "$RD" 2>/dev/null
                if [ -s "$TMP" ]; then
                    say "  << RAW: $(cat "$TMP" 2>/dev/null | tr -d '\r\n' | head -c 80)"
                else
                    say "  << (tidak ada respons)"
                fi
                rm -f "$TMP"
            done
        done
    done
fi

say ""
say "[6] Statistik driver serial SESUDAH tes (rx/tx byte)"
cat /proc/tty/driver/serial 2>/dev/null | while read line; do
    say "  $line"
done

say ""
say "=============================================================="
say " SELESAI. File: $OUT"
say "=============================================================="
exit 0
