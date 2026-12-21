# pixel-desk-mini: solo necesita GTK3 (libgtk-3-dev). No usa Go, npm ni WebKit.
CFLAGS ?= -O2 -g0
PKGS = gtk+-3.0 gdk-x11-3.0 gio-unix-2.0 fontconfig x11
ALL_CFLAGS = $(CFLAGS) -std=gnu11 -Wall -Wextra $(shell pkg-config --cflags $(PKGS))
ASSETS = ../android/app/src/main/assets
FONTS = ../web/assets/fonts
LIBS = $(shell pkg-config --libs $(PKGS)) -lm

pixel-desk-mini: main.c widgets.c widgets.h look.c look.h cats.h ../icons.c ../icons.h ../stack.c ../stack.h scene.h resources.c
	$(CC) $(ALL_CFLAGS) $(LDFLAGS) -o $@ main.c widgets.c look.c ../icons.c ../stack.c resources.c $(LIBS)

resources.c: mini.gresource.xml $(shell find $(ASSETS) -name '*.png')
	glib-compile-resources --sourcedir=$(ASSETS) --sourcedir=$(FONTS) --generate-source --target=$@ $<

clean:
	rm -f pixel-desk-mini resources.c

.PHONY: clean
