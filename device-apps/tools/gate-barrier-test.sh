#!/system/bin/sh
# =============================================================================
#  gate-barrier-test.sh  —  TES PALANG YANG MENENTUKAN (run di device)
#
#  Meniru persis apa yang dilakukan aplikasi vendor DECARD, lalu mencatat
#  RESPONS MENTAH apa pun yang balik dari board — tidak ada parsing, tidak ada
#  strict-match, tidak ada auto-retry. Ini penting: selama ini kita hanya
#  melihat "GAGAL / timeout", tidak pernah melihat jawaban mentah board.
#
#  KENAPA ADA SKRIP INI:
#    · Vendor memakai 3 path: /dev/dc_spi32765.0 (reader), /dev/ttyHSL1,
#      dan /dev/ttyS2.  Kita hanya pernah mencoba /dev/ttyS2.
#    · Perintah vendor: *OUT<ch>ON# , *OUT<ch>OFF# , *TRIG<ch>#
#    · Aksinya asynchronous (tidak menunggu respons).
#
#  Jalankan:  adb shell sh /sdcard/gate-barrier-test.sh
#  Hasil   :  /sdcard/gate-barrier-diag.txt   (kirim / tarik file ini)
# =============================================================================

OUT=/sdcard/gate-barrier-diag.txt
PORTS="/dev/ttyS0 /dev/ttyS1 /dev/ttyS2 /dev/ttyS3 /dev/ttyHSL0 /dev/ttyHSL1 /dev/ttyHSL2 /dev/ttyUSB0"
BAUD=9600

say() {
    echo "$1"
    echo "$1" >> "$OUT" 2>/dev/null
}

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
say "[1] Daftar port serial yang ada"
for p in /dev/ttyS* /dev/ttyHSL* /dev/ttyUSB*; do
    [ -e "$p" ] && say "  $p"
done

say ""
say "[2] Statistik driver serial SEBELUM tes (rx/tx byte)"
cat /proc/tty/driver/serial 2>/dev/null | while read line; do
    say "  $line"
done

for P in $PORTS; do
    [ -e "$P" ] || continue
    say ""
    say "--------------------------------------------------------------"
    say " PORTA: $P   (baud $BAUD)"
    say "--------------------------------------------------------------"

    # siapkan port
    stty -F "$P" $BAUD raw -echo -echoe -echok 2>/dev/null
    stty -F "$P" 2>/dev/null | head -1 | sed 's/^/  stty: /'

    # reader di background supaya kita menangkap APA PUN yang dibalas board
    TMP=/tmp/br_$(echo "$P" | tr -d '/')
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
    else
        say "  << TIDAK ADA respons dari board di port ini"
    fi
    rm -f "$TMP"
done

say ""
say "[3] Statistik driver serial SESUDAH tes (rx/tx byte)"
cat /proc/tty/driver/serial 2>/dev/null | while read line; do
    say "  $line"
done

say ""
say "=============================================================="
say " SELESAI. File: $OUT"
say "=============================================================="
exit 0
