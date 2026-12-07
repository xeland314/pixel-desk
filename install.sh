#!/usr/bin/env bash
# Instalador de pixel-desk para el usuario actual (sin root, salvo --deps).
#
#   ./install.sh                      desde un clon del repo
#   curl -fsSL https://raw.githubusercontent.com/xeland314/pixel-desk/main/install.sh | bash
#   curl -fsSL …/install.sh | bash -s -- --deps --autostart
#
# Opciones:
#   --deps         instala las dependencias del sistema (apt, dnf, pacman o zypper; usa sudo)
#   --autostart    arranca pixel-desk como fondo de escritorio al iniciar sesión
#   --uninstall    quita binario, script, lanzador y autoarranque (deja config y datos)
#   --ref REF      rama o etiqueta a descargar cuando no se ejecuta desde un clon (por defecto main)
#   -h, --help     esta ayuda
#
# Qué instala:
#   ~/.local/bin/pixel-desk                              el binario (web/ y config/ van dentro)
#   ~/.local/share/pixel-desk/scripts/spotify-desk.sh    script del tocadiscos
#   ~/.local/share/applications/pixel-desk.desktop       entrada en el menú
#   ~/.config/pixel-desk/*.json                          configuración de ejemplo (nunca sobrescribe)
#   ~/.config/autostart/pixel-desk.desktop               solo con --autostart
#
# Variables: PREFIX (por defecto ~/.local), XDG_CONFIG_HOME, XDG_DATA_HOME.
set -euo pipefail

REPO_URL="https://github.com/xeland314/pixel-desk"
THREE_VERSION="0.180.0"
THREE_SHA512="o+qycAMZrh+TsE01GqWUxUIKR1AL0S8pq7zDkYOQw8GqfX8b8VoCKYUoHbhiX5j+7hr8XsuHDVU6+gkQJQKg9w=="
GO_MIN="1.24"

PREFIX="${PREFIX:-$HOME/.local}"
BIN_DIR="$PREFIX/bin"
DATA_HOME="${XDG_DATA_HOME:-$HOME/.local/share}"
CONFIG_HOME="${XDG_CONFIG_HOME:-$HOME/.config}"
APP_DATA="$DATA_HOME/pixel-desk"
APP_CONFIG="$CONFIG_HOME/pixel-desk"
DESKTOP_FILE="$DATA_HOME/applications/pixel-desk.desktop"
AUTOSTART_FILE="$CONFIG_HOME/autostart/pixel-desk.desktop"

want_deps=0 want_autostart=0 want_uninstall=0 ref="main"

say()  { printf '\033[1;33m▸\033[0m %s\n' "$*"; }
ok()   { printf '\033[1;32m✓\033[0m %s\n' "$*"; }
die()  { printf '\033[1;31m✗\033[0m %s\n' "$*" >&2; exit 1; }
has()  { command -v "$1" >/dev/null 2>&1; }
usage() { sed -n '2,/^set -euo/p' "$0" 2>/dev/null | sed '$d; s/^# \{0,1\}//' || echo "uso: install.sh [--deps] [--autostart] [--uninstall] [--ref REF]"; }

while [ $# -gt 0 ]; do
  case "$1" in
    --deps) want_deps=1 ;;
    --autostart) want_autostart=1 ;;
    --uninstall) want_uninstall=1 ;;
    --ref) [ $# -ge 2 ] || die "--ref necesita un valor"; ref="$2"; shift ;;
    -h|--help) usage; exit 0 ;;
    *) die "opción desconocida: $1 (prueba --help)" ;;
  esac
  shift
done

[ "$(id -u)" -ne 0 ] || die "ejecútalo como tu usuario, no como root (instala en tu \$HOME)"
[ "$(uname -s)" = "Linux" ] || die "pixel-desk solo funciona en Linux (X11)"

# ── Desinstalar ──────────────────────────────────────────────────────────────
if [ "$want_uninstall" -eq 1 ]; then
  # Solo se cierra el binario instalado, no un pixel-desk lanzado desde el repo.
  for pid in $(pgrep -x pixel-desk 2>/dev/null || true); do
    [ "$(readlink "/proc/$pid/exe" 2>/dev/null)" = "$BIN_DIR/pixel-desk" ] && kill "$pid" 2>/dev/null || true
  done
  rm -f "$BIN_DIR/pixel-desk" "$DESKTOP_FILE" "$AUTOSTART_FILE" "$APP_DATA/scripts/spotify-desk.sh"
  rmdir "$APP_DATA/scripts" 2>/dev/null || true
  ok "pixel-desk desinstalado"
  say "se conservan tu configuración ($APP_CONFIG) y tus datos ($APP_DATA)"
  exit 0
fi

# ── Dependencias del sistema ─────────────────────────────────────────────────
pkg_manager() {
  for pm in apt-get dnf pacman zypper; do has "$pm" && { echo "$pm"; return; }; done
}
deps_cmd() {
  case "$1" in
    apt-get) echo "sudo apt-get install -y golang-go gcc pkg-config libgtk-3-dev libwebkit2gtk-4.1-0 git curl" ;;
    dnf)     echo "sudo dnf install -y golang gcc pkgconf-pkg-config gtk3-devel webkit2gtk4.1 git curl" ;;
    pacman)  echo "sudo pacman -S --needed --noconfirm go gcc pkgconf gtk3 webkit2gtk-4.1 git curl" ;;
    zypper)  echo "sudo zypper install -y go gcc pkg-config gtk3-devel libwebkit2gtk-4_1-0 git curl" ;;
  esac
}

pm="$(pkg_manager || true)"
if [ "$want_deps" -eq 1 ]; then
  [ -n "$pm" ] || die "no reconozco el gestor de paquetes: instala a mano Go ≥ $GO_MIN, gcc, pkg-config, GTK 3 (dev) y WebKitGTK 4.1"
  cmd="$(deps_cmd "$pm")"
  say "instalando dependencias: $cmd"
  [ "$pm" = "apt-get" ] && sudo apt-get update
  $cmd
fi

missing=()
has go || missing+=("go ≥ $GO_MIN")
has gcc || has cc || missing+=("gcc")
has pkg-config || missing+=("pkg-config")
if has pkg-config && ! pkg-config --exists gtk+-3.0; then missing+=("GTK 3 (paquete de desarrollo)"); fi
# Se guarda la salida antes de buscar: con pipefail, grep -q cortaría la
# tubería y ldconfig moriría por SIGPIPE (falso «falta WebKitGTK»).
libs="$(ldconfig -p 2>/dev/null || /sbin/ldconfig -p 2>/dev/null || true)"
if ! grep -q 'libwebkit2gtk-4\.1\.so\.0' <<<"$libs"; then
  missing+=("WebKitGTK 4.1 (libwebkit2gtk-4.1.so.0)")
fi
if [ ${#missing[@]} -gt 0 ]; then
  printf '\033[1;31m✗\033[0m faltan dependencias:\n' >&2
  printf '    - %s\n' "${missing[@]}" >&2
  if [ -n "$pm" ]; then
    printf '  instálalas con:\n    %s\n  o vuelve a ejecutar con --deps\n' "$(deps_cmd "$pm")" >&2
  fi
  exit 1
fi

go_ver="$(go env GOVERSION 2>/dev/null | sed 's/^go//')"
if [ "$(printf '%s\n%s\n' "$GO_MIN" "$go_ver" | sort -V | head -n1)" != "$GO_MIN" ]; then
  die "tu Go es $go_ver y hace falta ≥ $GO_MIN (https://go.dev/dl/)"
fi

# ── Código fuente ────────────────────────────────────────────────────────────
tmp=""
cleanup() { if [ -n "$tmp" ]; then rm -rf "$tmp"; fi; }
trap cleanup EXIT

script_dir=""
if [ -n "${BASH_SOURCE[0]:-}" ] && [ -f "${BASH_SOURCE[0]}" ]; then
  script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
fi
if [ -n "$script_dir" ] && [ -f "$script_dir/go.mod" ] && grep -q '^module pixel-desk' "$script_dir/go.mod"; then
  src="$script_dir"
  say "compilando desde $src"
else
  tmp="$(mktemp -d)"
  src="$tmp/pixel-desk"
  say "descargando pixel-desk ($ref)"
  if has git; then
    git clone --quiet --depth 1 --branch "$ref" "$REPO_URL.git" "$src"
  else
    has curl || die "hace falta git o curl para descargar el código"
    mkdir -p "$src"
    curl -fsSL "$REPO_URL/archive/$ref.tar.gz" | tar -xz -C "$src" --strip-components=1
  fi
fi

# ── three.js → web/vendor ────────────────────────────────────────────────────
vendor="$src/web/vendor"
if [ ! -f "$vendor/three.module.js" ] || [ ! -f "$vendor/three.core.js" ]; then
  mkdir -p "$vendor"
  if has npm && [ -f "$src/package-lock.json" ]; then
    say "instalando three.js con npm"
    (cd "$src" && npm ci --no-audit --no-fund --loglevel=error)
  else
    has curl || die "hace falta npm o curl para descargar three.js"
    has openssl || die "hace falta openssl (o npm) para verificar la descarga de three.js"
    say "descargando three.js $THREE_VERSION"
    dl="$(mktemp -d)"
    curl -fsSL "https://registry.npmjs.org/three/-/three-$THREE_VERSION.tgz" -o "$dl/three.tgz"
    sum="$(openssl dgst -sha512 -binary "$dl/three.tgz" | base64 -w0)"
    [ "$sum" = "$THREE_SHA512" ] || { rm -rf "$dl"; die "la suma de three.js no coincide: descarga corrupta o alterada"; }
    tar -xzf "$dl/three.tgz" -C "$dl" package/build/three.module.js package/build/three.core.js
    cp "$dl/package/build/three.module.js" "$dl/package/build/three.core.js" "$vendor/"
    rm -rf "$dl"
  fi
fi

# ── Compilar ─────────────────────────────────────────────────────────────────
say "compilando (go build)"
mkdir -p "$BIN_DIR"
(cd "$src" && CGO_ENABLED=1 go build -trimpath -o "$BIN_DIR/pixel-desk.new" .)
mv -f "$BIN_DIR/pixel-desk.new" "$BIN_DIR/pixel-desk"
ok "binario en $BIN_DIR/pixel-desk"

# ── Script del tocadiscos y configuración de ejemplo ─────────────────────────
mkdir -p "$APP_DATA/scripts" "$APP_CONFIG"
install -m 0755 "$src/scripts/spotify-desk.sh" "$APP_DATA/scripts/spotify-desk.sh"

for f in "$src"/config/*.json; do
  name="$(basename "$f")"
  dest="$APP_CONFIG/$name"
  if [ -e "$dest" ]; then
    say "se conserva tu $dest"
    continue
  fi
  if [ "$name" = "apps.json" ]; then
    # Las rutas relativas al repo (./scripts/…) pasan al script instalado.
    sed -e "s#\"\\./scripts/#\"$APP_DATA/scripts/#g" \
        -e '/scripts\//s#, *"cwd": *"[^"]*"##' "$f" > "$dest"
  else
    cp "$f" "$dest"
  fi
  ok "config de ejemplo: $dest"
done

# ── Menú y autoarranque ──────────────────────────────────────────────────────
desktop_entry() {   # $1 = argumentos extra
  cat <<EOF
[Desktop Entry]
Type=Application
Name=pixel-desk
Comment=Escritorio pixel-art 2.5D
Exec=$BIN_DIR/pixel-desk$1
Icon=preferences-desktop-wallpaper
Terminal=false
Categories=Utility;
EOF
}
mkdir -p "$(dirname "$DESKTOP_FILE")"
desktop_entry "" > "$DESKTOP_FILE"
ok "lanzador en el menú: $DESKTOP_FILE"

if [ "$want_autostart" -eq 1 ]; then
  mkdir -p "$(dirname "$AUTOSTART_FILE")"
  { desktop_entry " -desktop"; echo "X-GNOME-Autostart-enabled=true"; } > "$AUTOSTART_FILE"
  ok "arrancará como fondo al iniciar sesión: $AUTOSTART_FILE"
fi

# ── Fin ──────────────────────────────────────────────────────────────────────
echo
ok "pixel-desk instalado"
case ":$PATH:" in
  *":$BIN_DIR:"*) ;;
  *) say "$BIN_DIR no está en tu PATH: añade  export PATH=\"$BIN_DIR:\$PATH\"  a ~/.profile" ;;
esac
echo "   pixel-desk              en una ventana"
echo "   pixel-desk -desktop     como fondo de escritorio"
echo "   configuración:          $APP_CONFIG  (apps.json, layout.json, weather.json…)"
if [ -n "$tmp" ]; then
  echo "   desinstalar:            curl -fsSL $REPO_URL/raw/main/install.sh | bash -s -- --uninstall"
else
  echo "   desinstalar:            $src/install.sh --uninstall"
fi
