#!/usr/bin/env bash
# Instalador de pixel-desk.
#
#   ./install.sh                      desde un clon del repo
#   curl -fsSL https://raw.githubusercontent.com/xeland314/pixel-desk/main/install.sh | bash
#   curl -fsSL …/install.sh | bash -s -- --deb --autostart
#   curl -fsSL …/install.sh | bash -s -- --mini            versión ligera en C
#   curl -fsSL …/install.sh | bash -s -- --theme-only      solo el tema de LXQt
#
# Dos formas de instalar:
#   .deb      (Debian, Ubuntu y derivadas) baja el paquete de la última Release
#             y lo instala con apt, que pone las dependencias. Pide sudo.
#   compilar  (cualquier distro) compila e instala en ~/.local, sin root.
# En Debian/Ubuntu pregunta cuál usar (por defecto el .deb; desde un clon,
# compilar). Sin terminal donde preguntar, elige ese mismo valor por defecto.
#
# Opciones:
#   --mini         la versión mínima en C (pixel-desk-mini): sin WebKit, OpenGL ni Go.
#                  Para equipos antiguos. Se combina con las demás opciones
#   --deb          instala el paquete .deb de la Release
#   --source       compila e instala en ~/.local
#   --deps         (al compilar y con el tema) instala antes las dependencias: apt, dnf, pacman o zypper; usa sudo
#   --autostart    arranca pixel-desk como fondo de escritorio al iniciar sesión
#   --theme[=dark|light]
#                  además, el tema PixelDesk para LXQt: panel, marcos de xfwm4, iconos,
#                  fuente y rofi. Guarda lo que tenías. Sin variante, según tu LXQt
#   --theme-only[=dark|light]
#                  solo el tema, sin instalar pixel-desk
#   --uninstall    quita lo instalado (paquete o compilado, las dos versiones y el tema,
#                  que vuelve al que tenías); deja config y datos. Con --mini, solo la
#                  mínima; con --theme-only, solo el tema
#   --ref REF      al compilar: rama o etiqueta a descargar (por defecto main);
#                  con el .deb: etiqueta vX.Y.Z de la Release (por defecto la última)
#   -h, --help     esta ayuda
#
# Qué deja al compilar:
#   ~/.local/bin/pixel-desk                              el binario (web/ y config/ van dentro)
#   ~/.local/share/pixel-desk/scripts/spotify-desk.sh    script del tocadiscos
#   ~/.local/share/applications/pixel-desk.desktop       entrada en el menú
# Con --mini: ~/.local/bin/pixel-desk-mini y su entrada en el menú, nada más.
# Con el .deb: /usr/bin/pixel-desk (o pixel-desk-mini) y el resto en /usr/share. En los dos casos:
#   ~/.config/pixel-desk/*.json                          configuración de ejemplo (nunca sobrescribe)
#   ~/.config/autostart/pixel-desk.desktop               solo con --autostart
# Con --theme: ~/.local/share/pixel-desk-theme (con la copia de seguridad) y los temas
# en ~/.themes, ~/.config/rofi/themes y ~/.local/share/{lxqt/themes,icons,fonts/pixel-desk}
#
# Variables: PREFIX (por defecto ~/.local), XDG_CONFIG_HOME, XDG_DATA_HOME.
set -euo pipefail

REPO="xeland314/pixel-desk"
REPO_URL="https://github.com/$REPO"
THREE_VERSION="0.180.0"
THREE_SHA512="o+qycAMZrh+TsE01GqWUxUIKR1AL0S8pq7zDkYOQw8GqfX8b8VoCKYUoHbhiX5j+7hr8XsuHDVU6+gkQJQKg9w=="
GO_MIN="1.24"
MARK="X-PixelDesk-Installer=true"   # señala los .desktop que escribe este script

PREFIX="${PREFIX:-$HOME/.local}"
BIN_DIR="$PREFIX/bin"
DATA_HOME="${XDG_DATA_HOME:-$HOME/.local/share}"
CONFIG_HOME="${XDG_CONFIG_HOME:-$HOME/.config}"
APP_DATA="$DATA_HOME/pixel-desk"
APP_CONFIG="$CONFIG_HOME/pixel-desk"
THEME_DIR="$DATA_HOME/pixel-desk-theme"   # aparte: theme.py guarda ahí la copia de seguridad
# Uno solo para las dos versiones: así nunca arrancan dos fondos a la vez.
AUTOSTART_FILE="$CONFIG_HOME/autostart/pixel-desk.desktop"

app=pixel-desk mode="" want_deps=0 want_autostart=0 want_uninstall=0 want_theme=0 theme_only=0 variant="" ref=""

say()  { printf '\033[1;33m▸\033[0m %s\n' "$*"; }
ok()   { printf '\033[1;32m✓\033[0m %s\n' "$*"; }
warn() { printf '\033[1;33m!\033[0m %s\n' "$*" >&2; }
die()  { printf '\033[1;31m✗\033[0m %s\n' "$*" >&2; exit 1; }
has()  { command -v "$1" >/dev/null 2>&1; }
usage() { sed -n '2,/^set -euo/p' "$0" 2>/dev/null | sed '$d; s/^# \{0,1\}//' || echo "uso: install.sh [--mini] [--deb|--source] [--deps] [--autostart] [--theme[=dark|light]|--theme-only[=dark|light]] [--uninstall] [--ref REF]"; }

while [ $# -gt 0 ]; do
  case "$1" in
    --mini) app=pixel-desk-mini ;;
    --deb) mode=deb ;;
    --source) mode=source ;;
    --deps) want_deps=1 ;;
    --autostart) want_autostart=1 ;;
    --theme) want_theme=1 ;;
    --theme-only) want_theme=1; theme_only=1 ;;
    --theme=dark|--theme=light) want_theme=1; variant="${1#*=}" ;;
    --theme-only=dark|--theme-only=light) want_theme=1; theme_only=1; variant="${1#*=}" ;;
    --theme=*|--theme-only=*) die "variante desconocida: ${1#*=} (dark o light)" ;;
    --uninstall) want_uninstall=1 ;;
    --ref) [ $# -ge 2 ] || die "--ref necesita un valor"; ref="$2"; shift ;;
    -h|--help) usage; exit 0 ;;
    *) die "opción desconocida: $1 (prueba --help)" ;;
  esac
  shift
done

DESKTOP_FILE="$DATA_HOME/applications/$app.desktop"

[ "$(id -u)" -ne 0 ] || die "ejecútalo como tu usuario, no como root (sudo se pide solo cuando hace falta)"
[ "$(uname -s)" = "Linux" ] || die "pixel-desk solo funciona en Linux (X11)"

tmp="$(mktemp -d)"
cleanup() { rm -rf "$tmp"; }
trap cleanup EXIT

# ¿Se ejecuta desde un clon del repo?
src=""
if [ -n "${BASH_SOURCE[0]:-}" ] && [ -f "${BASH_SOURCE[0]}" ]; then
  d="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
  if [ -f "$d/go.mod" ] && grep -q '^module pixel-desk' "$d/go.mod"; then src="$d"; fi
fi

can_deb() { has apt-get && has dpkg; }
pkg_installed() { dpkg-query -W -f='${Status}' "$app" 2>/dev/null | grep -q 'install ok installed'; }

# Un .desktop es nuestro si lleva la marca (o es de la primera versión del
# instalador, que no la ponía). Los que escribiste a mano no se tocan.
ours() { [ -f "$1" ] && { grep -qx "$MARK" "$1" || grep -qx 'Comment=Escritorio pixel-art 2.5D' "$1"; }; }

# Cierra solo el proceso de esa ruta, nunca uno lanzado desde el repo.
stop_binary() {
  for pid in $(pgrep -x "$app" 2>/dev/null || true); do
    if [ "$(readlink "/proc/$pid/exe" 2>/dev/null)" = "$1" ]; then kill "$pid" 2>/dev/null || true; fi
  done
}

remove_local() {   # lo que deja la instalación compilada
  stop_binary "$BIN_DIR/$app"
  rm -f "$BIN_DIR/$app"
  if [ "$app" = pixel-desk ]; then
    rm -f "$APP_DATA/scripts/spotify-desk.sh"
    rmdir "$APP_DATA/scripts" 2>/dev/null || true
  fi
  if ours "$DESKTOP_FILE"; then rm -f "$DESKTOP_FILE"; fi
}

need_sudo() { has sudo || die "hace falta sudo para $1"; }

pkg_manager() {
  for pm in apt-get dnf pacman zypper; do has "$pm" && { echo "$pm"; return; }; done
}

fetch_src() {   # deja el código en $src si no se ejecuta desde un clon
  [ -z "$src" ] || return 0
  local src_ref="${ref:-main}"
  src="$tmp/pixel-desk"
  say "descargando pixel-desk ($src_ref)"
  if has git; then
    git clone --quiet --depth 1 --branch "$src_ref" "$REPO_URL.git" "$src"
  else
    has curl || die "hace falta git o curl para descargar el código"
    mkdir -p "$src"
    curl -fsSL "$REPO_URL/archive/$src_ref.tar.gz" | tar -xz -C "$src" --strip-components=1
  fi
}

# ── Tema de LXQt (theme/theme.py) ────────────────────────────────────────────
LXQT_CONF="$CONFIG_HOME/lxqt/lxqt.conf"

theme_deps_cmd() {
  case "$1" in
    apt-get) echo "sudo apt-get install -y python3 python3-pil python3-pyqt6 python3-gi gir1.2-gdkpixbuf-2.0 librsvg2-common papirus-icon-theme lxqt-themes xfconf fontconfig git" ;;
    dnf)     echo "sudo dnf install -y python3 python3-pillow python3-pyqt6 python3-gobject librsvg2 papirus-icon-theme lxqt-themes xfconf fontconfig git" ;;
    pacman)  echo "sudo pacman -S --needed --noconfirm python python-pillow python-pyqt6 python-gobject librsvg papirus-icon-theme lxqt-themes xfconf fontconfig git" ;;
    zypper)  echo "sudo zypper install -y python3 python3-Pillow python3-PyQt6 python3-gobject librsvg papirus-icon-theme lxqt-themes xfconf fontconfig git" ;;
  esac
}

in_session() {   # xfwm4 guarda su tema en xfconf, que vive en la sesión
  xfconf-query -l >/dev/null 2>&1 || die "no llego a la configuración de xfwm4: ejecútalo en una terminal de tu sesión gráfica"
}

check_theme() {   # todo lo que puede fallar, antes de tocar nada
  [ -f "$LXQT_CONF" ] || die "el tema es para LXQt y no encuentro $LXQT_CONF"
  if grep -q '^theme=pixel-desk' "$LXQT_CONF" && [ ! -f "$THEME_DIR/theme/backup/lxqt.conf" ]; then
    die "el tema ya está aplicado desde otra copia del proyecto: actualízalo allí con  python3 theme/theme.py apply"
  fi
  local pm cmd missing=()
  pm="$(pkg_manager || true)"
  if [ "$want_deps" -eq 1 ]; then
    [ -n "$pm" ] || die "no reconozco el gestor de paquetes: instala a mano las dependencias del tema"
    cmd="$(theme_deps_cmd "$pm")"
    say "instalando dependencias del tema: $cmd"
    if [ "$pm" = apt-get ]; then sudo apt-get update; fi
    $cmd
  fi
  if has python3; then
    python3 -c 'import PIL.Image' 2>/dev/null || missing+=("Pillow para Python 3")
    python3 -c 'import PyQt6.QtGui' 2>/dev/null || missing+=("PyQt6")
    # El SVG lo lee Qt o, si le falta el lector, GdkPixbuf.
    python3 - 2>/dev/null <<'PY' || missing+=("un lector de SVG (python3-gi y librsvg)")
def qt():
    from PyQt6.QtGui import QImageReader
    return b"svg" in [bytes(f) for f in QImageReader.supportedImageFormats()]
def gtk():
    import gi
    gi.require_version("GdkPixbuf", "2.0")
    from gi.repository import GdkPixbuf
    return "svg" in [f.get_name() for f in GdkPixbuf.Pixbuf.get_formats()]
def ok(f):
    try: return f()
    except Exception: return False
raise SystemExit(not (ok(qt) or ok(gtk)))
PY
  else
    missing+=("Python 3")
  fi
  has xfconf-query || missing+=("xfconf-query (xfconf)")
  has fc-cache || missing+=("fc-cache (fontconfig)")
  [ -d /usr/share/lxqt/themes/dark ] && [ -d /usr/share/lxqt/themes/light ] || missing+=("temas de LXQt (lxqt-themes)")
  [ -d /usr/share/icons/Papirus/64x64 ] || missing+=("iconos Papirus")
  if [ ${#missing[@]} -gt 0 ]; then
    printf '\033[1;31m✗\033[0m al tema le faltan dependencias:\n' >&2
    printf '    - %s\n' "${missing[@]}" >&2
    if [ -n "$pm" ]; then printf '  instálalas con:\n    %s\n  o vuelve a ejecutar con --deps\n' "$(theme_deps_cmd "$pm")" >&2; fi
    exit 1
  fi
  in_session
}

lxqt_variant() {   # dark o light, por el color de las ventanas en LXQt
  local c
  c="$(sed -n 's/^window_color=#\([0-9a-fA-F]\{6\}\).*/\1/p' "$LXQT_CONF" | head -n1)"
  if [ -n "$c" ] && [ $(( 0x${c:0:2} * 299 + 0x${c:2:2} * 587 + 0x${c:4:2} * 114 )) -gt 127500 ]; then echo light; else echo dark; fi
}

install_theme() {
  local flags=()
  [ -n "$variant" ] || variant="$(lxqt_variant)"
  if [ "$variant" = light ]; then flags=(--light); fi
  fetch_src
  mkdir -p "$THEME_DIR/theme" "$THEME_DIR/web/assets/styles" "$DATA_HOME/fonts/pixel-desk"
  cp "$src/theme/theme.py" "$src/theme/icons.py" "$THEME_DIR/theme/"
  cp "$src/web/assets/styles/tokens.css" "$src/web/assets/styles/light.css" "$THEME_DIR/web/assets/styles/"
  cp "$src"/web/assets/fonts/{Silkscreen-Regular,Silkscreen-Bold,VT323-Regular}.ttf "$DATA_HOME/fonts/pixel-desk/"
  fc-cache "$DATA_HOME/fonts" || true
  say "convirtiendo los iconos a pixel-art"
  python3 "$THEME_DIR/theme/icons.py" | tail -n1
  python3 "$THEME_DIR/theme/theme.py" apply ${flags[@]+"${flags[@]}"} >"$tmp/theme.log" || { cat "$tmp/theme.log" >&2; die "no se pudo aplicar el tema"; }
  ok "tema de LXQt aplicado ($variant); cierra la sesión y vuelve a entrar para verlo entero"
  if has pgrep && ! pgrep -u "$(id -u)" -x xfwm4 >/dev/null; then warn "no usas xfwm4: los marcos de las ventanas no cambian"; fi
  echo "   cambiar la variante:    python3 $THEME_DIR/theme/theme.py switch dark   (o light)"
  echo "   volver a tu tema:       install.sh --uninstall --theme-only"
}

remove_theme() {
  local name keep
  # Sin copia de seguridad no lo aplicó este instalador.
  [ -f "$THEME_DIR/theme/backup/lxqt.conf" ] || return 1
  has python3 && has xfconf-query || die "para volver a tu tema hacen falta python3 y xfconf-query"
  in_session
  # Se restaura la configuración de antes; la actual se guarda por si la cambiaste después.
  keep="$APP_DATA/tema-quitado-$(date +%Y%m%d-%H%M%S)"
  mkdir -p "$keep"
  for name in "$CONFIG_HOME"/{lxqt/lxqt.conf,lxqt/panel.conf,rofi/config.rasi,gtk-3.0/settings.ini} "$HOME/.gtkrc-2.0"; do
    if [ -f "$name" ]; then cp "$name" "$keep/"; fi
  done
  python3 "$THEME_DIR/theme/theme.py" revert || die "no se pudo restaurar tu tema: la copia sigue en $THEME_DIR/theme/backup"
  rm -rf "$HOME/.themes/PixelDesk" "$HOME/.themes/PixelDesk-Light" \
    "$DATA_HOME/icons/PixelDesk" "$DATA_HOME/icons/PixelDesk-Light" \
    "$DATA_HOME/lxqt/themes/pixel-desk" "$DATA_HOME/lxqt/themes/pixel-desk-light" \
    "$DATA_HOME/fonts/pixel-desk" "$THEME_DIR/theme" "$THEME_DIR/web"
  rm -f "$CONFIG_HOME/rofi/themes/pixel-desk.rasi" "$CONFIG_HOME/rofi/themes/pixel-desk-light.rasi"
  rmdir "$THEME_DIR" 2>/dev/null || true
  if has fc-cache; then fc-cache "$DATA_HOME/fonts" 2>/dev/null || true; fi
  ok "restaurado tu tema de LXQt; cierra la sesión y vuelve a entrar para verlo entero"
  say "la configuración que tenías con el tema puesto queda en $keep"
}

# ── Desinstalar ──────────────────────────────────────────────────────────────
if [ "$want_uninstall" -eq 1 ]; then
  if [ "$theme_only" -eq 1 ]; then
    remove_theme || say "el tema no está instalado con este instalador: no toco nada"
    exit 0
  fi
  apps="pixel-desk-mini"; [ "$app" = pixel-desk-mini ] || apps="pixel-desk pixel-desk-mini"
  for app in $apps; do
    DESKTOP_FILE="$DATA_HOME/applications/$app.desktop"
    if [ -e "$BIN_DIR/$app" ]; then
      remove_local
      ok "quitado $app compilado de $BIN_DIR"
    fi
    if can_deb && pkg_installed; then
      need_sudo "quitar el paquete"
      stop_binary "/usr/bin/$app"
      say "quitando el paquete $app (sudo apt-get remove)"
      sudo apt-get remove -y "$app"
      ok "paquete $app quitado"
    fi
  done
  # El autoarranque es común: con --mini solo se quita si arranca la mínima.
  if [ "$apps" = pixel-desk-mini ] && ! grep -qs '^Exec=.*pixel-desk-mini' "$AUTOSTART_FILE"; then
    :
  elif ours "$AUTOSTART_FILE"; then
    rm -f "$AUTOSTART_FILE"
    ok "quitado el autoarranque"
  elif [ -f "$AUTOSTART_FILE" ]; then
    warn "no toco $AUTOSTART_FILE: no lo creó este instalador"
  fi
  if [ "$want_theme" -eq 1 ] || [ "$apps" != pixel-desk-mini ]; then remove_theme || true; fi
  ok "desinstalado: $apps"
  say "se conservan tu configuración ($APP_CONFIG) y tus datos ($APP_DATA)"
  exit 0
fi

if [ "$want_theme" -eq 1 ]; then check_theme; fi
if [ "$theme_only" -eq 1 ]; then
  install_theme
  exit 0
fi

# ── Elegir la forma de instalar ──────────────────────────────────────────────
if [ "$mode" = deb ] && ! can_deb; then
  die "--deb necesita apt y dpkg (Debian, Ubuntu o derivadas); usa --source"
fi
if [ -z "$mode" ]; then
  if ! can_deb; then
    mode=source
  else
    default=deb; [ -n "$src" ] && default=source
    needs="Go y las cabeceras de GTK"; [ "$app" = pixel-desk ] || needs="gcc y las cabeceras de GTK"
    if { : </dev/tty; } 2>/dev/null; then
      if [ "$default" = deb ]; then d1=" (por defecto)"; d2=""; else d1=""; d2=" (por defecto)"; fi
      echo "¿Cómo quieres instalar $app?"
      echo "  1) paquete .deb de la última Release: apt pone las dependencias; pide sudo$d1"
      echo "  2) compilar en ~/.local: necesita $needs; sin root$d2"
      printf 'Elige [1/2]: '
      read -r answer </dev/tty || answer=""
      case "$answer" in
        1) mode=deb ;;
        2) mode=source ;;
        "") mode="$default" ;;
        *) die "respuesta no válida: $answer" ;;
      esac
    else
      mode="$default"
      say "sin terminal para preguntar: instalo con $mode (elige con --deb o --source)"
    fi
  fi
fi

# ── Configuración de ejemplo y autoarranque (comunes) ────────────────────────
copy_examples() {   # $1 = carpeta con los *.json; $2 = "patch" para ajustar apps.json
  mkdir -p "$APP_CONFIG"
  for f in "$1"/*.json; do
    name="$(basename "$f")"
    dest="$APP_CONFIG/$name"
    if [ -e "$dest" ]; then
      say "se conserva tu $dest"
      continue
    fi
    if [ "$name" = "apps.json" ] && [ "${2:-}" = patch ]; then
      # Las rutas relativas al repo (./scripts/…) pasan al script instalado.
      sed -e "s#\"\\./scripts/#\"$APP_DATA/scripts/#g" \
          -e '/scripts\//s#, *"cwd": *"[^"]*"##' "$f" > "$dest"
    else
      cp "$f" "$dest"
    fi
    ok "config de ejemplo: $dest"
  done
}

desktop_entry() {   # $1 = ejecutable con argumentos
  cat <<EOF
[Desktop Entry]
Type=Application
Name=$app
Comment=Escritorio pixel-art 2.5D
Exec=$1
Icon=preferences-desktop-wallpaper
Terminal=false
Categories=Utility;
$MARK
EOF
}

desktop_flag() { if [ "$app" = pixel-desk ]; then echo -desktop; else echo --desktop; fi; }

setup_autostart() {   # $1 = ruta del binario
  [ "$want_autostart" -eq 1 ] || return 0
  if [ -f "$AUTOSTART_FILE" ] && ! ours "$AUTOSTART_FILE"; then
    warn "ya tienes $AUTOSTART_FILE (no lo creó este instalador): no lo toco"
    warn "para usar esta instalación, pon en él  Exec=$1 $(desktop_flag)"
    return 0
  fi
  mkdir -p "$(dirname "$AUTOSTART_FILE")"
  { desktop_entry "$1 $(desktop_flag)"; echo "X-GNOME-Autostart-enabled=true"; } > "$AUTOSTART_FILE"
  ok "arrancará como fondo al iniciar sesión: $AUTOSTART_FILE"
}

finish() {   # $1 = ruta del binario
  echo
  ok "$app instalado ($1)"
  local extra=""
  if [ "$app" = pixel-desk ]; then
    echo "   pixel-desk              en una ventana"
    echo "   pixel-desk -desktop     como fondo de escritorio"
    echo "   configuración:          $APP_CONFIG  (apps.json, layout.json, weather.json…)"
  else
    extra=" --mini"
    echo "   pixel-desk-mini             en una ventana"
    echo "   pixel-desk-mini --desktop   como fondo de escritorio"
    echo "   ajustes:                    clic derecho en la pared"
  fi
  if [ -n "$src" ]; then
    echo "   desinstalar:            $src/install.sh --uninstall$extra"
  else
    echo "   desinstalar:            curl -fsSL $REPO_URL/raw/main/install.sh | bash -s -- --uninstall$extra"
  fi
}

# ── Instalar el .deb ─────────────────────────────────────────────────────────
if [ "$mode" = deb ]; then
  has curl || die "hace falta curl para bajar el paquete"
  need_sudo "instalar el paquete"
  arch="$(dpkg --print-architecture)"
  if [[ "$ref" =~ ^v[0-9] ]]; then api="https://api.github.com/repos/$REPO/releases/tags/$ref"
  else api="https://api.github.com/repos/$REPO/releases/latest"; fi
  [ -z "$ref" ] || [[ "$ref" =~ ^v[0-9] ]] || warn "--ref $ref no es una etiqueta vX.Y.Z: uso la última Release"

  say "buscando $app para $arch"
  curl -fsSL -H 'Accept: application/vnd.github+json' "$api" -o "$tmp/release.json" \
    || die "no pude consultar las Releases de $REPO_URL (¿sin red?)"
  # En cada asset, "digest" va antes que "browser_download_url".
  read -r url digest < <(awk -v p="/${app}_" -v a="_${arch}.deb\"" '
    /"digest":/ { d = $2; gsub(/[",]/, "", d) }
    /"browser_download_url":/ && index($0, p) && index($0, a) { u = $2; gsub(/[",]/, "", u); print u, (d == "" ? "-" : d); exit }
    /"browser_download_url":/ { d = "" }' "$tmp/release.json") || true
  [ -n "${url:-}" ] || die "la Release no tiene $app para $arch: usa --source para compilar"

  deb="$tmp/$(basename "$url")"
  say "descargando $(basename "$url")"
  curl -fsSL "$url" -o "$deb"
  case "$digest" in
    sha256:*)
      [ "$(sha256sum "$deb" | cut -d' ' -f1)" = "${digest#sha256:}" ] \
        || die "la suma sha256 del paquete no coincide: descarga corrupta o alterada"
      ok "suma sha256 comprobada" ;;
    *) warn "la Release no publica la suma del paquete: no se puede comprobar" ;;
  esac

  say "instalando con apt (sudo)"
  sudo apt-get install -y "$deb"
  pkg_installed || die "apt no dejó $app instalado"

  # Una versión compilada en ~/.local/bin taparía la del paquete en el PATH.
  if [ -e "$BIN_DIR/$app" ]; then
    remove_local
    ok "quitada la versión compilada anterior de $BIN_DIR (la sustituye el paquete)"
  fi
  if [ "$app" = pixel-desk ]; then copy_examples /usr/share/doc/pixel-desk/examples; fi
  setup_autostart "/usr/bin/$app"
  if [ "$want_theme" -eq 1 ]; then from_clone="$src"; install_theme; src="$from_clone"; fi
  finish "/usr/bin/$app"
  exit 0
fi

# ── Compilar ─────────────────────────────────────────────────────────────────
deps_cmd() {
  if [ "$app" = pixel-desk-mini ]; then
    case "$1" in
      apt-get) echo "sudo apt-get install -y gcc make pkg-config libgtk-3-dev libglib2.0-dev-bin git curl" ;;
      dnf)     echo "sudo dnf install -y gcc make pkgconf-pkg-config gtk3-devel glib2-devel git curl" ;;
      pacman)  echo "sudo pacman -S --needed --noconfirm gcc make pkgconf gtk3 glib2-devel git curl" ;;
      zypper)  echo "sudo zypper install -y gcc make pkg-config gtk3-devel glib2-devel git curl" ;;
    esac
    return
  fi
  case "$1" in
    apt-get) echo "sudo apt-get install -y golang-go gcc pkg-config libgtk-3-dev libwebkit2gtk-4.1-0 git curl" ;;
    dnf)     echo "sudo dnf install -y golang gcc pkgconf-pkg-config gtk3-devel webkit2gtk4.1 git curl" ;;
    pacman)  echo "sudo pacman -S --needed --noconfirm go gcc pkgconf gtk3 webkit2gtk-4.1 git curl" ;;
    zypper)  echo "sudo zypper install -y go gcc pkg-config gtk3-devel libwebkit2gtk-4_1-0 git curl" ;;
  esac
}

pm="$(pkg_manager || true)"
if [ "$want_deps" -eq 1 ]; then
  [ -n "$pm" ] || die "no reconozco el gestor de paquetes: instala las dependencias a mano (vuelve a ejecutar sin --deps para ver cuáles faltan)"
  cmd="$(deps_cmd "$pm")"
  say "instalando dependencias: $cmd"
  if [ "$pm" = "apt-get" ]; then sudo apt-get update; fi
  $cmd
fi

missing=()
if [ "$app" = pixel-desk ]; then
  has go || missing+=("go ≥ $GO_MIN")
else
  has make || missing+=("make")
  has glib-compile-resources || missing+=("glib-compile-resources (herramientas de desarrollo de GLib)")
fi
has gcc || has cc || missing+=("gcc")
has pkg-config || missing+=("pkg-config")
if has pkg-config && ! pkg-config --exists gtk+-3.0; then missing+=("GTK 3 (paquete de desarrollo)"); fi
# Se guarda la salida antes de buscar: con pipefail, grep -q cortaría la
# tubería y ldconfig moriría por SIGPIPE (falso «falta WebKitGTK»).
libs="$(ldconfig -p 2>/dev/null || /sbin/ldconfig -p 2>/dev/null || true)"
if [ "$app" = pixel-desk ] && ! grep -q 'libwebkit2gtk-4\.1\.so\.0' <<<"$libs"; then
  missing+=("WebKitGTK 4.1 (libwebkit2gtk-4.1.so.0)")
fi
if [ ${#missing[@]} -gt 0 ]; then
  printf '\033[1;31m✗\033[0m faltan dependencias:\n' >&2
  printf '    - %s\n' "${missing[@]}" >&2
  if [ -n "$pm" ]; then
    printf '  instálalas con:\n    %s\n  o vuelve a ejecutar con --deps\n' "$(deps_cmd "$pm")" >&2
  fi
  if can_deb; then printf '  o instala el paquete ya compilado con --deb\n' >&2; fi
  exit 1
fi

if [ "$app" = pixel-desk ]; then
  go_ver="$(go env GOVERSION 2>/dev/null | sed 's/^go//')"
  if [ "$(printf '%s\n%s\n' "$GO_MIN" "$go_ver" | sort -V | head -n1)" != "$GO_MIN" ]; then
    die "tu Go es $go_ver y hace falta ≥ $GO_MIN (https://go.dev/dl/)"
  fi
fi

if [ -n "$src" ]; then
  say "compilando desde $src"
else
  fetch_src
fi
from_clone="$src"; [[ "$src" == "$tmp"/* ]] && from_clone=""

mkdir -p "$BIN_DIR"
if [ "$app" = pixel-desk-mini ]; then
  say "compilando (make)"
  make -s -C "$src/mini"
  install -m 0755 "$src/mini/pixel-desk-mini" "$BIN_DIR/$app.new"
  mv -f "$BIN_DIR/$app.new" "$BIN_DIR/$app"
  ok "binario en $BIN_DIR/$app"
else
  # three.js → web/vendor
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
      curl -fsSL "https://registry.npmjs.org/three/-/three-$THREE_VERSION.tgz" -o "$tmp/three.tgz"
      sum="$(openssl dgst -sha512 -binary "$tmp/three.tgz" | base64 -w0)"
      [ "$sum" = "$THREE_SHA512" ] || die "la suma de three.js no coincide: descarga corrupta o alterada"
      tar -xzf "$tmp/three.tgz" -C "$tmp" package/build/three.module.js package/build/three.core.js
      cp "$tmp/package/build/three.module.js" "$tmp/package/build/three.core.js" "$vendor/"
    fi
  fi

  say "compilando (go build)"
  (cd "$src" && CGO_ENABLED=1 go build -trimpath -o "$BIN_DIR/pixel-desk.new" .)
  mv -f "$BIN_DIR/pixel-desk.new" "$BIN_DIR/pixel-desk"
  ok "binario en $BIN_DIR/pixel-desk"

  mkdir -p "$APP_DATA/scripts"
  install -m 0755 "$src/scripts/spotify-desk.sh" "$APP_DATA/scripts/spotify-desk.sh"
  copy_examples "$src/config" patch
fi

if [ -f "$DESKTOP_FILE" ] && ! ours "$DESKTOP_FILE"; then
  warn "ya tienes $DESKTOP_FILE (no lo creó este instalador): no lo toco"
else
  mkdir -p "$(dirname "$DESKTOP_FILE")"
  desktop_entry "$BIN_DIR/$app" > "$DESKTOP_FILE"
  ok "lanzador en el menú: $DESKTOP_FILE"
fi
setup_autostart "$BIN_DIR/$app"
if [ "$want_theme" -eq 1 ]; then install_theme; fi

if can_deb && pkg_installed; then
  warn "también tienes el paquete $app (/usr/bin): la versión de $BIN_DIR tiene prioridad si está antes en el PATH"
fi
case ":$PATH:" in
  *":$BIN_DIR:"*) ;;
  *) say "$BIN_DIR no está en tu PATH: añade  export PATH=\"$BIN_DIR:\$PATH\"  a ~/.profile" ;;
esac
src="$from_clone"
finish "$BIN_DIR/$app"
