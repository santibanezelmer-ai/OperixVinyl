#!/bin/bash
# Compila y corre las pruebas de Calc/Importers/Zip en la Mac.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
SRC="$HERE/../Calculadora3D"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

# .3mf de prueba: dos placas laminadas
mkdir -p "$TMP/sliced/Metadata" "$TMP/sliced/3D" "$TMP/raw/3D"
cat > "$TMP/sliced/Metadata/slice_info.config" <<'EOF'
<?xml version="1.0" encoding="UTF-8"?>
<config>
  <plate>
    <metadata key="index" value="1"/>
    <metadata key="prediction" value="3661"/>
    <metadata key="weight" value="20.50"/>
    <filament id="1" tray_info_idx="GFA00" type="PLA" color="#FFFFFF" used_m="6.5" used_g="20.50" />
  </plate>
  <plate>
    <metadata key="index" value="2"/>
    <metadata key="prediction" value="1800"/>
    <metadata key="weight" value="9.10"/>
    <filament id="2" type="TPU" color="#000000" used_m="2.9" used_g="9.10" />
  </plate>
</config>
EOF
echo '{"printer_model":"Bambu Lab A1"}' > "$TMP/sliced/Metadata/project_settings.config"
echo '<model/>' > "$TMP/sliced/3D/3dmodel.model"
echo 'x' > "$TMP/raw/3D/3dmodel.model"
(cd "$TMP/sliced" && zip -qr "$TMP/sliced.3mf" .)
(cd "$TMP/raw" && zip -qr "$TMP/raw.3mf" .)

swiftc -O -o "$TMP/tests" "$SRC/Calc.swift" "$SRC/Zip.swift" "$SRC/Importers.swift" "$SRC/Quote.swift" "$HERE/main.swift"
"$TMP/tests" "$TMP/sliced.3mf" "$TMP/raw.3mf"
