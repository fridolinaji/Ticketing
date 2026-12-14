<?php
// Daftar kolom yang mungkin berisi kunci/rahasia + isi tabel venue/card.
$rows = DB::select(
    "select table_name, column_name, data_type from information_schema.columns
     where table_schema = 'public' order by table_name, ordinal_position"
);
$byTable = [];
foreach ($rows as $r) {
    $byTable[$r->table_name][] = $r->column_name;
}
echo "=== TABEL & KOLOM ===\n";
foreach ($byTable as $t => $cols) {
    echo "  $t : " . implode(", ", $cols) . "\n";
}

echo "\n=== TABEL BERKATA KUNCI ===\n";
foreach ($byTable as $t => $cols) {
    $hit = array_filter($cols, fn($c) =>
        preg_match('/key|secret|master|venue|mac|working|crypto/i', $c));
    if ($hit) {
        echo "-- $t\n";
        foreach (DB::select("select * from \"$t\" limit 5") as $row) {
            $vals = [];
            foreach ((array) $row as $k => $v) {
                if (preg_match('/key|secret|master|mac|working/i', $k)) {
                    // jangan cetak nilai kunci
                    $vals[] = "$k=<len:" . strlen((string) $v) . ",sha:" . substr(hash('sha256', (string) $v), 0, 8) . ">";
                } else {
                    $vals[] = "$k=$v";
                }
            }
            echo "   " . implode(" | ", $vals) . "\n";
        }
    }
}
