package bridge

import (
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

func TestDetectMapping(t *testing.T) {
	tables := []TableSchema{
		{Schema: "dbo", Name: "PC_Client", Columns: []string{"pc_id", "pc_name", "ip_address", "status"}},
		{Schema: "dbo", Name: "Billing_Session", Columns: []string{"pc_id", "start_time", "end_time", "package_name", "amount", "status"}},
		{Schema: "dbo", Name: "Transactions", Columns: []string{"transaction_date", "amount"}},
	}
	m := detectMapping(tables, Mapping{})
	if m.ClientTable != "dbo.PC_Client" || m.SessionTable != "dbo.Billing_Session" || m.TransactionTable != "dbo.Transactions" {
		t.Fatalf("mapping tidak dikenali: %+v", m)
	}
	if !mappingRecognized(m) {
		t.Fatal("mapping seharusnya dikenali")
	}
}

func TestQuoteIdentRejectsInjection(t *testing.T) {
	if _, ok := quoteIdent("dbo.PC; DROP TABLE PC"); ok {
		t.Fatal("identifier berbahaya diterima")
	}
	if got, ok := quoteIdent("dbo.PC_Client"); !ok || got != "[dbo].[PC_Client]" {
		t.Fatalf("quote salah: %s %v", got, ok)
	}
}

func TestPairingAndAuth(t *testing.T) {
	app, err := New(Options{Port: 18765, ConfigDir: t.TempDir()})
	if err != nil {
		t.Fatal(err)
	}
	app.startLocked(true)
	code := app.status().PairingCode
	req := httptest.NewRequest(http.MethodPost, "/api/pair", strings.NewReader(`{"code":"`+code+`","deviceName":"HP Operator"}`))
	req.RemoteAddr = "192.168.1.20:12345"
	rec := httptest.NewRecorder()
	app.handlePair(rec, req)
	if rec.Code != http.StatusOK || !strings.Contains(rec.Body.String(), `"token"`) {
		t.Fatalf("pairing gagal %d %s", rec.Code, rec.Body.String())
	}
	// Code rotates after one successful pairing.
	req2 := httptest.NewRequest(http.MethodPost, "/api/pair", strings.NewReader(`{"code":"`+code+`"}`))
	req2.RemoteAddr = "192.168.1.21:12345"
	rec2 := httptest.NewRecorder()
	app.handlePair(rec2, req2)
	if rec2.Code != http.StatusUnauthorized {
		t.Fatalf("kode lama masih diterima: %d", rec2.Code)
	}
}

func TestSimulationIsLabeled(t *testing.T) {
	snap := simulationSnapshot(Config{BridgeID: "abc", Name: "Bridge"})
	if snap.Source != "simulation" || len(snap.PCs) != 7 || !snap.ReadOnly {
		t.Fatalf("simulasi tidak jelas: %+v", snap)
	}
}

func TestPairingExpiry(t *testing.T) {
	app, err := New(Options{Port: 18766, ConfigDir: t.TempDir()})
	if err != nil {
		t.Fatal(err)
	}
	app.startLocked(true)
	app.mu.Lock()
	code := app.pairingCode
	app.pairingExpires = time.Now().Add(-time.Minute)
	app.mu.Unlock()
	req := httptest.NewRequest(http.MethodPost, "/api/pair", strings.NewReader(`{"code":"`+code+`"}`))
	req.RemoteAddr = "192.168.1.20:12345"
	rec := httptest.NewRecorder()
	app.handlePair(rec, req)
	if rec.Code != http.StatusUnauthorized {
		t.Fatalf("kode kedaluwarsa diterima: %d", rec.Code)
	}
}
