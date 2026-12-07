package main

import (
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/tls"
	"crypto/x509"
	"crypto/x509/pkix"
	"encoding/json"
	"math/big"
	"net"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"testing"
	"time"
)

func TestValidHost(t *testing.T) {
	good := []string{"localhost", "127.0.0.1", "example.com", "::1", "fe80::1", "a-b.c"}
	bad := []string{"", "-c", "--help", "a b", "a;b", "a$(x)", "a|b", "a\nb", "ho st", "a/b", "a`b`", strings.Repeat("a", 300)}
	for _, h := range good {
		if !validHost(h) {
			t.Errorf("debería ser válido: %q", h)
		}
	}
	for _, h := range bad {
		if validHost(h) {
			t.Errorf("debería ser inválido: %q", h)
		}
	}
	if validSSH("usuario@host\nrm -rf /") || validSSH("-oProxyCommand=x") || validSSH("a;b") || validSSH("$(x)") {
		t.Error("ssh peligroso aceptado")
	}
	if !validSSH("usuario@host -p 22") {
		t.Error("ssh normal rechazado")
	}
}

func TestParseConfig(t *testing.T) {
	var f rackFile
	if err := json.Unmarshal(defaultRack, &f); err != nil {
		t.Fatal(err)
	}
	racks := normalizeRack(f)
	if len(racks) != 1 || len(racks[0].Nodes) < 4 {
		t.Fatalf("config embebida inesperada: %+v", racks)
	}
	raw := `{"racks":[{"id":"a b","nodes":[
	  {"id":"n","host":"h","interval_s":1,"ssh":"-x","checks":[{"type":"http","url":"https://u:secreto@host.example:8443/ruta?token=zzz"},{"type":"raro"},{"type":"tcp","port":22}]},
	  {"id":"n","checks":[]}]}]}`
	if err := json.Unmarshal([]byte(raw), &f); err != nil {
		t.Fatal(err)
	}
	f.Racks = f.Racks[len(f.Racks)-1:]
	racks = normalizeRack(f)
	n := racks[0].Nodes[0]
	if racks[0].ID != "ab" || n.IntervalS != rackMinSec || n.SSH != "" || len(n.Checks) != 2 {
		t.Fatalf("normalización: %+v", racks[0])
	}
	if racks[0].Nodes[1].ID != "n-2" {
		t.Fatalf("id duplicado sin resolver: %s", racks[0].Nodes[1].ID)
	}
	tg := rackTarget(n, n.Checks[0])
	if tg != "host.example:8443" || strings.Contains(tg, "secreto") || strings.Contains(tg, "token") {
		t.Fatalf("target inseguro: %q", tg)
	}
	if rackTarget(n, n.Checks[1]) != "h:22" {
		t.Fatalf("target tcp: %q", rackTarget(n, n.Checks[1]))
	}
}

func TestCleanErr(t *testing.T) {
	_, err := net.DialTimeout("tcp", "127.0.0.1:1", time.Second)
	if err == nil {
		t.Skip("el puerto 1 está abierto")
	}
	if got := cleanErr(err); got != "conexión rechazada" {
		t.Fatalf("cleanErr = %q (%v)", got, err)
	}
	r := checkHTTP("http://127.0.0.1:1/x?token=secreto", 200, "")
	if r.Level != "bad" || strings.Contains(r.Err, "secreto") || strings.Contains(r.Err, "127.0.0.1") {
		t.Fatalf("error con datos sensibles: %+v", r)
	}
}

func TestTLSDays(t *testing.T) {
	now := time.Now()
	cases := []struct {
		after time.Time
		days  int
		level string
	}{
		{now.Add(30*24*time.Hour + time.Hour), 30, "ok"},
		{now.Add(20*24*time.Hour + time.Hour), 20, "warn"},
		{now.Add(6*24*time.Hour + time.Hour), 6, "bad"},
		{now.Add(-3 * time.Hour), -1, "bad"},
	}
	for _, c := range cases {
		d := tlsDays(c.after, now)
		if d != c.days || tlsLevel(d) != c.level {
			t.Errorf("tlsDays(%v) = %d/%s, quería %d/%s", c.after.Sub(now), d, tlsLevel(d), c.days, c.level)
		}
	}
}

// certServer levanta un servidor TLS local con un certificado autofirmado
// generado aquí que caduca en `valid`.
func certServer(t *testing.T, valid time.Duration) (port int, cert *x509.Certificate) {
	t.Helper()
	key, _ := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	tpl := &x509.Certificate{
		SerialNumber: big.NewInt(1),
		Subject:      pkix.Name{CommonName: "127.0.0.1"},
		NotBefore:    time.Now().Add(-48 * time.Hour),
		NotAfter:     time.Now().Add(valid),
		IPAddresses:  []net.IP{net.ParseIP("127.0.0.1")},
		KeyUsage:     x509.KeyUsageDigitalSignature,
		ExtKeyUsage:  []x509.ExtKeyUsage{x509.ExtKeyUsageServerAuth},
	}
	der, err := x509.CreateCertificate(rand.Reader, tpl, tpl, &key.PublicKey, key)
	if err != nil {
		t.Fatal(err)
	}
	cert, _ = x509.ParseCertificate(der)
	srv := httptest.NewUnstartedServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) { w.Write([]byte("ok")) }))
	srv.TLS = &tls.Config{Certificates: []tls.Certificate{{Certificate: [][]byte{der}, PrivateKey: key}}}
	srv.StartTLS()
	t.Cleanup(srv.Close)
	return srv.Listener.Addr().(*net.TCPAddr).Port, cert
}

func TestCheckTLS(t *testing.T) {
	port, cert := certServer(t, 15*24*time.Hour+time.Hour)

	// Sin confiar en el certificado: inválido, pero con los días leídos.
	r := checkTLS("127.0.0.1", port)
	if r.Level != "bad" || r.Days == nil || *r.Days != 15 || r.Err == "" {
		t.Fatalf("autofirmado: %+v", r)
	}

	// Confiando en él: válido, naranja por quedar < 21 días.
	pool := x509.NewCertPool()
	pool.AddCert(cert)
	rackRootCAs = pool
	t.Cleanup(func() { rackRootCAs = nil })
	r = checkTLS("127.0.0.1", port)
	if r.Level != "warn" || r.Days == nil || *r.Days != 15 || r.Err != "" {
		t.Fatalf("confiable: %+v", r)
	}

	// El HTTP con ese certificado también funciona.
	h := checkHTTP("https://127.0.0.1:"+strconv.Itoa(port)+"/", 200, "")
	if h.Level != "ok" {
		t.Fatalf("http tls: %+v", h)
	}
}

func TestCheckHTTPAndTCP(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path == "/404" {
			http.NotFound(w, r)
			return
		}
		w.Write([]byte("ok"))
	}))
	defer srv.Close()
	if r := checkHTTP(srv.URL, 200, ""); r.Level != "ok" {
		t.Fatalf("http ok: %+v", r)
	}
	if r := checkHTTP(srv.URL+"/404", 200, ""); r.Level != "bad" || r.Err != "estado HTTP 404" {
		t.Fatalf("http 404: %+v", r)
	}
	if r := checkHTTP(srv.URL+"/404", 404, ""); r.Level != "ok" {
		t.Fatalf("expect 404: %+v", r)
	}
	if r := checkHTTP(srv.URL, 200, "ok"); r.Level != "ok" {
		t.Fatalf("keyword presente: %+v", r)
	}
	if r := checkHTTP(srv.URL, 200, "secreto"); r.Level != "bad" || strings.Contains(r.Err, "secreto") {
		t.Fatalf("keyword ausente: %+v", r)
	}
	host, port, _ := net.SplitHostPort(srv.Listener.Addr().String())
	p, _ := net.LookupPort("tcp", port)
	if r := checkTCP(host, p); r.Level != "ok" {
		t.Fatalf("tcp: %+v", r)
	}
	if r := checkTCP("-x", 22); r.Level != "bad" {
		t.Fatalf("host inválido aceptado: %+v", r)
	}
}

func TestCheckDockerSinSocket(t *testing.T) {
	old := dockerSock
	dockerSock = "/ruta/que/no/existe.sock"
	defer func() { dockerSock = old }()
	r := checkDocker("x")
	if r.Level != "bad" || r.Err != "docker.sock no existe" {
		t.Fatalf("docker sin socket: %+v", r)
	}
}

func TestRecargaPorMtime(t *testing.T) {
	dir := t.TempDir()
	p := dir + "/rack.json"
	one := `{"racks":[{"id":"r","nodes":[{"id":"a","checks":[{"type":"tcp","host":"127.0.0.1","port":9}]}]}]}`
	two := `{"racks":[{"id":"r","nodes":[{"id":"a","checks":[{"type":"tcp","host":"127.0.0.1","port":9}]},{"id":"b","checks":[]}]}]}`
	if err := os.WriteFile(p, []byte(one), 0o644); err != nil {
		t.Fatal(err)
	}
	t.Setenv("PIXEL_DESK_RACK", p)
	s := &rackState{chk: map[string]*rackChk{}, forced: map[string]time.Time{}, sem: make(chan struct{}, 2)}
	s.reload()
	if len(s.cfg[0].Nodes) != 1 {
		t.Fatal("primera carga")
	}
	os.WriteFile(p, []byte(two), 0o644)
	future := time.Now().Add(2 * time.Second)
	os.Chtimes(p, future, future)
	s.reload()
	if len(s.cfg[0].Nodes) != 2 {
		t.Fatal("no recargó tras cambiar el mtime")
	}
	os.WriteFile(p, []byte("{roto"), 0o644)
	os.Chtimes(p, future.Add(time.Second), future.Add(time.Second))
	s.reload()
	if len(s.cfg[0].Nodes) != 2 {
		t.Fatal("una config inválida debe conservar la anterior")
	}
}

func TestPingRechazaHostPeligroso(t *testing.T) {
	if r := checkPing("--help"); r.Level != "bad" || r.Err != "host inválido" {
		t.Fatalf("%+v", r)
	}
}

// rackOrdenCfg es una config de prueba: r1 con a, b, c y r2 con d.
func rackOrdenCfg(t *testing.T) []RackCfg {
	t.Helper()
	raw := `{"racks":[
	  {"id":"r1","nodes":[{"id":"a","checks":[]},{"id":"b","checks":[]},{"id":"c","checks":[]}]},
	  {"id":"r2","nodes":[{"id":"d","checks":[]}]}]}`
	var f rackFile
	if err := json.Unmarshal([]byte(raw), &f); err != nil {
		t.Fatal(err)
	}
	return normalizeRack(f)
}

func idsDe(racks []RackCfg) string {
	var parts []string
	for _, r := range racks {
		var ns []string
		for _, n := range r.Nodes {
			ns = append(ns, n.ID)
		}
		parts = append(parts, r.ID+":"+strings.Join(ns, ","))
	}
	return strings.Join(parts, " ")
}

func TestAplicarOrden(t *testing.T) {
	cfg := rackOrdenCfg(t)
	// "a" pertenece a r1, no a r2; "x" no existe; "zz" es un rack que no existe.
	o := rackOrder{
		Racks: []string{"r2", "zz", "r1"},
		Nodes: map[string][]string{"r1": {"c", "x", "a"}, "r2": {"a"}},
	}
	if got, want := idsDe(applyRackOrder(cfg, o)), "r2:d r1:c,a,b"; got != want {
		t.Fatalf("orden = %q, quiero %q", got, want)
	}
	if idsDe(cfg) != "r1:a,b,c r2:d" {
		t.Fatal("applyRackOrder modificó la config original")
	}
	// Un rack que no está en el orden guardado va detrás.
	if got := idsDe(applyRackOrder(cfg, rackOrder{Racks: []string{"r2"}})); got != "r2:d r1:a,b,c" {
		t.Fatalf("rack nuevo detrás: %q", got)
	}
}

func TestLimpiarOrden(t *testing.T) {
	cfg := rackOrdenCfg(t)
	in := rackOrder{
		Racks: []string{"r2", "r2", " r1 ", "nope"},
		Nodes: map[string][]string{"r1": {"c", "d", "c", "zz", " a "}, "r2": {"d"}, "fantasma": {"a"}},
	}
	out := limpiarOrden(cfg, in)
	if strings.Join(out.Racks, ",") != "r2,r1" {
		t.Fatalf("racks = %v", out.Racks)
	}
	if strings.Join(out.Nodes["r1"], ",") != "c,a" {
		t.Fatalf("nodos de r1 = %v", out.Nodes["r1"])
	}
	if strings.Join(out.Nodes["r2"], ",") != "d" {
		t.Fatalf("nodos de r2 = %v", out.Nodes["r2"])
	}
	if _, ok := out.Nodes["fantasma"]; ok {
		t.Fatal("un rack desconocido no debe guardarse")
	}
}

func TestOrdenPOST(t *testing.T) {
	dir := t.TempDir()
	rackPath := filepath.Join(dir, "rack.json")
	raw := `{"racks":[
	  {"id":"r1","nodes":[{"id":"a","checks":[]},{"id":"b","checks":[]},{"id":"c","checks":[]}]},
	  {"id":"r2","nodes":[{"id":"d","checks":[]}]}]}`
	if err := os.WriteFile(rackPath, []byte(raw), 0o644); err != nil {
		t.Fatal(err)
	}
	t.Setenv("PIXEL_DESK_RACK", rackPath)
	t.Setenv("XDG_DATA_HOME", filepath.Join(dir, "share"))
	t.Setenv("XDG_CONFIG_HOME", filepath.Join(dir, "config"))

	mux := http.NewServeMux()
	for _, add := range extraRoutes {
		add(mux, func(h http.HandlerFunc) http.HandlerFunc { return h })
	}
	post := func(body string) int {
		req := httptest.NewRequest(http.MethodPost, "/api/rack/order", strings.NewReader(body))
		rec := httptest.NewRecorder()
		mux.ServeHTTP(rec, req)
		return rec.Code
	}
	config := func() string {
		req := httptest.NewRequest(http.MethodGet, "/api/rack/config", nil)
		rec := httptest.NewRecorder()
		mux.ServeHTTP(rec, req)
		var pub struct {
			Racks []struct {
				ID    string `json:"id"`
				Nodes []struct {
					ID string `json:"id"`
				} `json:"nodes"`
			} `json:"racks"`
		}
		if err := json.Unmarshal(rec.Body.Bytes(), &pub); err != nil {
			t.Fatal(err)
		}
		var parts []string
		for _, r := range pub.Racks {
			var ns []string
			for _, n := range r.Nodes {
				ns = append(ns, n.ID)
			}
			parts = append(parts, r.ID+":"+strings.Join(ns, ","))
		}
		return strings.Join(parts, " ")
	}

	if code := post(`{"racks":["r2","r1"],"nodes":{"r1":["c","fantasma","a"],"r2":["d"]}}`); code != http.StatusNoContent {
		t.Fatalf("POST válido: %d", code)
	}
	if got := config(); got != "r2:d r1:c,a,b" {
		t.Fatalf("config tras POST = %q", got)
	}
	// Guardar otra vez lo mismo no cambia el resultado.
	first := config()
	post(`{"racks":["r2","r1"],"nodes":{"r1":["c","a","b"],"r2":["d"]}}`)
	if config() != first {
		t.Fatal("el orden no es estable tras guardar de nuevo")
	}
	if b, _ := os.ReadFile(rackPath); string(b) != raw {
		t.Fatal("rack.json no debe reescribirse")
	}
	if code := post(`{"racks":["` + strings.Repeat("x", 70<<10) + `"]}`); code != http.StatusBadRequest {
		t.Fatalf("cuerpo demasiado grande: %d", code)
	}
	if code := post(`{roto`); code != http.StatusBadRequest {
		t.Fatalf("JSON inválido: %d", code)
	}
}
