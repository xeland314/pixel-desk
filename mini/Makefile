# pixel-desk-mini: solo necesita GTK3 (libgtk-3-dev). No usa Go, npm ni WebKit.
CFLAGS ?= -O2 -g0
PKGS = gtk+-3.0 gdk-x11-3.0 gio-unix-2.0 fontconfig x11
ALL_CFLAGS = $(CFLAGS) -std=gnu11 -Wall -Wextra $(shell pkg-config --cflags $(PKGS))
LIBS = $(shell pkg-config --libs $(PKGS)) -lm

pixel-desk-mini: main.c ../icons.c ../icons.h scene.h resources.c
	$(CC) $(ALL_CFLAGS) $(LDFLAGS) -o $@ main.c ../icons.c resources.c $(LIBS)

resources.c: mini.gresource.xml $(shell find sprites -name '*.png')
	glib-compile-resources --generate-source --target=$@ $<

clean:
	rm -f pixel-desk-mini resources.c

.PHONY: clean
