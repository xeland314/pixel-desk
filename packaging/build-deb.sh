#!/usr/bin/env bash
# Construye los paquetes Debian, en dist/:
#   pixel-desk_<versión>_<arch>.deb        la versión completa (WebKitGTK)
#   pixel-desk-mini_<versión>_<arch>.deb   la mínima en C (solo GTK 3)
#
#   packaging/build-deb.sh                 compila con el sistema actual
#   packaging/build-deb.sh --docker        compila dentro de Debian 12 (bookworm)
#   packaging/build-deb.sh --version 0.2.0 --out /tmp/dist
#
# Con --docker los paquetes sirven para Debian 12 y posteriores y Ubuntu 24.04:
# un binario enlazado contra una glibc nueva no arranca en sistemas viejos.
# Sin --docker solo vale para la versión de Debian en la que se compila.
#
# Requisitos: web/vendor/ con three.js (npm install). Sin --docker, además
# Go ≥ 1.24, gcc, make, pkg-config, libgtk-3-dev, libwebkit2gtk-4.1-0 y dpkg-dev.
#
# Variables: VERSION, DEB_MAINTAINER ("Nombre <correo>").
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
out="$root/dist"
version="${VERSION:-}"
use_docker=0
maintainer="${DEB_MAINTAINER:-Christopher Villamarín <77252071+xeland314@users.noreply.github.com>}"
GO_IMAGE="golang:1.24-bookworm"

die() { printf '✗ %s\n' "$*" >&2; exit 1; }
say() { printf '▸ %s\n' "$*"; }

while [ $# -gt 0 ]; do
  case "$1" in
    --docker) use_docker=1 ;;
    --version) [ $# -ge 2 ] || die "--version necesita un valor"; version="$2"; shift ;;
    --out) [ $# -ge 2 ] || die "--out necesita un valor"; out="$2"; shift ;;
    -h|--help) sed -n '2,/^set -euo/p' "$0" | sed '$d; s/^# \{0,1\}//'; exit 0 ;;
    *) die "opción desconocida: $1" ;;
  esac
  shift
done

# Versión: la pedida, la etiqueta vX.Y.Z del commit actual o la de
# package.json con +git<commit> (no es una versión publicada).
if [ -z "$version" ]; then
  if tag="$(git -C "$root" describe --tags --exact-match 2>/dev/null)" && [[ "$tag" =~ ^v[0-9] ]]; then
    version="${tag#v}"
  else
    base="$(sed -n 's/^ *"version": *"\([^"]*\)".*/\1/p' "$root/package.json" | head -n1)"
    version="${base:-0.0.0}+git$(git -C "$root" rev-parse --short HEAD 2>/dev/null || echo local)"
  fi
fi
[[ "$version" =~ ^[0-9][A-Za-z0-9.+~-]*$ ]] || die "versión no válida para Debian: $version"

[ -f "$root/web/vendor/three.module.js" ] && [ -f "$root/web/vendor/three.core.js" ] \
  || die "falta three.js en web/vendor/: ejecuta npm install"
mkdir -p "$out"
out="$(cd "$out" && pwd)"

# ── Dentro de Debian 12 ──────────────────────────────────────────────────────
if [ "$use_docker" -eq 1 ]; then
  if docker info >/dev/null 2>&1; then engine=docker   # instalado y con el servicio en marcha
  elif command -v podman >/dev/null 2>&1; then engine=podman
  else die "--docker necesita docker (en marcha) o podman"; fi
  say "compilando en $GO_IMAGE ($engine)"
  "$engine" run --rm \
    -v "$root:/src:ro" -v "$out:/out" \
    -e VERSION="$version" -e DEB_MAINTAINER="$maintainer" \
    -e HOST_UID="$(id -u)" -e HOST_GID="$(id -g)" \
    "$GO_IMAGE" bash -euo pipefail -c '
      export DEBIAN_FRONTEND=noninteractive
      apt-get update -qq
      apt-get install -y -qq --no-install-recommends \
        libgtk-3-dev libwebkit2gtk-4.1-0 pkg-config dpkg-dev >/dev/null
      git config --global --add safe.directory /src
      /src/packaging/build-deb.sh --out /out
      chown -R "$HOST_UID:$HOST_GID" /out'
  exit 0
fi

# ── Compilación nativa ───────────────────────────────────────────────────────
for c in go gcc make pkg-config glib-compile-resources dpkg-deb dpkg-shlibdeps dpkg-architecture; do
  command -v "$c" >/dev/null 2>&1 || die "falta $c (o usa --docker)"
done
arch="$(dpkg --print-architecture)"

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

# Copia del árbol (archivos de git, tal como están, y three.js) para poder
# ajustar la configuración embebida sin tocar el repo.
say "preparando el código ($version, $arch)"
src="$work/src"
mkdir -p "$src"
(cd "$root" && git ls-files -z --cached --others --exclude-standard | xargs -0 cp --parents -t "$src")
mkdir -p "$src/web/vendor"
cp "$root/web/vendor/three.module.js" "$root/web/vendor/three.core.js" "$src/web/vendor/"

# Los comandos relativos al repo (./scripts/…) pasan al script instalado.
share=/usr/share/pixel-desk
sed -i -e "s#\"\\./scripts/#\"$share/scripts/#g" \
       -e '/scripts\//s#, *"cwd": *"[^"]*"##' "$src/config/apps.json"

say "compilando (go build)"
pkg="$work/pkg"
mkdir -p "$pkg/DEBIAN" "$pkg/usr/bin"
(cd "$src" && CGO_ENABLED=1 go build -trimpath -ldflags "-s -w" -o "$pkg/usr/bin/pixel-desk" .)

install -Dm0755 "$src/scripts/spotify-desk.sh" "$pkg$share/scripts/spotify-desk.sh"

say "compilando la versión mínima (make)"
mini="$work/mini"
make -s -C "$src/mini" clean
make -s -C "$src/mini" LDFLAGS=-s
install -Dm0755 "$src/mini/pixel-desk-mini" "$mini/usr/bin/pixel-desk-mini"
mkdir -p "$mini/DEBIAN" "$mini/usr/share/doc/pixel-desk-mini"

doc="$pkg/usr/share/doc/pixel-desk"
mkdir -p "$doc/examples"
for f in "$src"/config/*.json; do install -m0644 "$f" "$doc/examples/"; done
install -m0644 "$src/README.md" "$doc/README.md"
{
  cat <<'EOF'
Format: https://www.debian.org/doc/packaging-manuals/copyright-format/1.0/
Upstream-Name: pixel-desk
Source: https://github.com/xeland314/pixel-desk

Files: *
Copyright: 2026 Christopher Villamarín
License: Expat

Files: web/vendor/three.*
Copyright: 2010-2025 three.js authors
License: Expat

License: Expat
EOF
  # Texto de la licencia, en el formato de copyright (líneas vacías → " .").
  sed -n '/^Permission/,$p' "$src/LICENSE" | sed 's/^$/./; s/^/ /'
} > "$doc/copyright"
# La mínima no lleva three.js.
sed '/^Files: web\/vendor/,/^$/d' "$doc/copyright" > "$mini/usr/share/doc/pixel-desk-mini/copyright"

install -Dm0644 /dev/stdin "$pkg/usr/share/applications/pixel-desk.desktop" <<'EOF'
[Desktop Entry]
Type=Application
Name=pixel-desk
Comment=Escritorio pixel-art 2.5D
Exec=pixel-desk
Icon=preferences-desktop-wallpaper
Terminal=false
Categories=Utility;
EOF
install -Dm0644 /dev/stdin "$mini/usr/share/applications/pixel-desk-mini.desktop" <<'EOF'
[Desktop Entry]
Type=Application
Name=pixel-desk mini
Comment=La habitación del gato, versión ligera
Exec=pixel-desk-mini
Icon=preferences-desktop-wallpaper
Terminal=false
Categories=Utility;
EOF

# Dependencias reales a partir de las librerías que enlaza el binario.
say "calculando dependencias"
mkdir -p "$work/shl/debian"
printf 'Source: pixel-desk\n\nPackage: pixel-desk\nArchitecture: any\n' > "$work/shl/debian/control"
shlibs() {   # $1 = binario
  local d
  d="$(cd "$work/shl" && dpkg-shlibdeps -O "$1" 2>/dev/null | sed -n 's/^shlibs:Depends=//p')"
  [ -n "$d" ] || die "dpkg-shlibdeps no devolvió dependencias de $1"
  echo "$d"
}
depends="$(shlibs "$pkg/usr/bin/pixel-desk")"
depends_mini="$(shlibs "$mini/usr/bin/pixel-desk-mini")"

cat > "$pkg/DEBIAN/control" <<EOF
Package: pixel-desk
Version: $version
Architecture: $arch
Maintainer: $maintainer
Installed-Size: $(du -sk --exclude=DEBIAN "$pkg" | cut -f1)
Depends: $depends
Recommends: xdotool
Section: x11
Priority: optional
Homepage: https://github.com/xeland314/pixel-desk
Description: escritorio pixel-art 2.5D para X11
 Un fondo de escritorio interactivo: una habitación en pixel-art donde cada
 objeto abre una app, más un tablero kanban, un monitor del sistema, un
 calendario y un rack de servidores. Usa el WebKitGTK del sistema.
 .
 La configuración de ejemplo está en /usr/share/doc/pixel-desk/examples/:
 cópiala a ~/.config/pixel-desk/ para editarla.
EOF

cat > "$mini/DEBIAN/control" <<EOF
Package: pixel-desk-mini
Version: $version
Architecture: $arch
Maintainer: $maintainer
Installed-Size: $(du -sk --exclude=DEBIAN "$mini" | cut -f1)
Depends: $depends_mini
Recommends: librsvg2-common
Suggests: gvfs-backends
Section: x11
Priority: optional
Homepage: https://github.com/xeland314/pixel-desk
Description: escritorio pixel-art con un gato, versión ligera
 La habitación de pixel-desk como fondo de escritorio X11, con los iconos de
 la carpeta del escritorio y widgets de música y de CPU y memoria. En C con
 GTK 3, sin WebKit ni OpenGL: para equipos antiguos.
EOF

pack() {   # $1 = árbol, $2 = paquete
  find "$1" -type d -exec chmod 0755 {} +
  local deb="$out/$2_${version}_${arch}.deb"
  dpkg-deb --root-owner-group -Zxz --build "$1" "$deb" >/dev/null
  say "listo: $deb"
  dpkg-deb --field "$deb" Version Depends
}
pack "$pkg" pixel-desk
pack "$mini" pixel-desk-mini
