package bridge

import (
	"regexp"
	"sort"
	"strings"
)

func normalizeName(s string) string {
	s = strings.ToLower(s)
	replacer := strings.NewReplacer("_", "", "-", "", " ", "", ".", "")
	return replacer.Replace(s)
}

func containsAny(s string, words ...string) bool {
	for _, w := range words {
		if strings.Contains(s, w) {
			return true
		}
	}
	return false
}

func pickColumn(columns []string, exact []string, contains []string) string {
	byNorm := map[string]string{}
	for _, c := range columns {
		byNorm[normalizeName(c)] = c
	}
	for _, want := range exact {
		if got, ok := byNorm[normalizeName(want)]; ok {
			return got
		}
	}
	for _, c := range columns {
		n := normalizeName(c)
		for _, want := range contains {
			if strings.Contains(n, normalizeName(want)) {
				return c
			}
		}
	}
	return ""
}

func tableScore(t TableSchema, words ...string) int {
	name := normalizeName(t.Name)
	score := 0
	for _, w := range words {
		if strings.Contains(name, normalizeName(w)) {
			score += 10
		}
	}
	return score
}

func detectMapping(tables []TableSchema, override Mapping) Mapping {
	m := override
	// Client / PC table.
	if m.ClientTable == "" {
		bestScore := -1
		for _, t := range tables {
			score := tableScore(t, "client", "pc", "computer", "komputer", "workstation", "station")
			if pickColumn(t.Columns, []string{"pc_name", "client_name", "computer_name", "nama_pc"}, []string{"pcname", "clientname"}) != "" {
				score += 8
			}
			if pickColumn(t.Columns, []string{"ip_address", "ipaddress", "ip"}, []string{"ipaddress"}) != "" {
				score += 5
			}
			if score > bestScore && score >= 10 {
				bestScore = score
				m.ClientTable = qualified(t)
				m.ClientIDColumn = pickColumn(t.Columns, []string{"id", "pc_id", "client_id", "computer_id", "no_pc"}, []string{"pcid", "clientid"})
				m.ClientNameColumn = pickColumn(t.Columns, []string{"pc_name", "client_name", "computer_name", "nama_pc", "name", "nama"}, []string{"pcname", "clientname", "computername"})
				m.ClientIPColumn = pickColumn(t.Columns, []string{"ip_address", "ipaddress", "ip"}, []string{"ipaddress"})
				m.ClientStateColumn = pickColumn(t.Columns, []string{"status", "state", "is_active", "active", "online"}, []string{"status", "state"})
			}
		}
	}
	// Session / billing table.
	if m.SessionTable == "" {
		bestScore := -1
		for _, t := range tables {
			score := tableScore(t, "session", "sesi", "billing", "usage", "rental", "sewa", "transaction", "transaksi")
			start := pickColumn(t.Columns, []string{"start_time", "started_at", "start_at", "mulai", "waktu_mulai", "login_time"}, []string{"start", "mulai", "login"})
			end := pickColumn(t.Columns, []string{"end_time", "ended_at", "end_at", "selesai", "waktu_selesai", "logout_time", "expired_at"}, []string{"end", "selesai", "logout", "expired"})
			client := pickColumn(t.Columns, []string{"pc_id", "client_id", "computer_id", "pc_name", "client_name", "no_pc"}, []string{"pcid", "clientid", "pcname", "clientname"})
			if start != "" {
				score += 8
			}
			if end != "" {
				score += 8
			}
			if client != "" {
				score += 8
			}
			if score > bestScore && score >= 24 && start != "" && client != "" {
				bestScore = score
				m.SessionTable = qualified(t)
				m.SessionClientColumn = client
				m.SessionStartColumn = start
				m.SessionEndColumn = end
				m.SessionPackageColumn = pickColumn(t.Columns, []string{"package_name", "package", "paket", "tarif", "price_name"}, []string{"package", "paket", "tarif"})
				m.SessionAmountColumn = pickColumn(t.Columns, []string{"amount", "total", "price", "biaya", "harga", "bayar", "payment"}, []string{"amount", "total", "biaya", "harga"})
				m.SessionStateColumn = pickColumn(t.Columns, []string{"status", "state", "is_active", "active"}, []string{"status", "state"})
			}
		}
	}
	// Transaction table, prefer a different table from session when possible.
	if m.TransactionTable == "" {
		bestScore := -1
		for _, t := range tables {
			score := tableScore(t, "transaction", "transaksi", "payment", "pembayaran", "sales", "penjualan", "report", "laporan", "income", "pendapatan")
			date := pickColumn(t.Columns, []string{"created_at", "transaction_date", "date", "tanggal", "waktu", "paid_at", "payment_date"}, []string{"tanggal", "created", "paymentdate", "transactiondate"})
			amount := pickColumn(t.Columns, []string{"amount", "total", "price", "biaya", "harga", "bayar", "payment", "income"}, []string{"amount", "total", "biaya", "harga", "income"})
			if date != "" {
				score += 8
			}
			if amount != "" {
				score += 8
			}
			if qualified(t) == m.SessionTable {
				score -= 4
			}
			if score > bestScore && score >= 16 && date != "" && amount != "" {
				bestScore = score
				m.TransactionTable = qualified(t)
				m.TransactionDateColumn = date
				m.TransactionAmountColumn = amount
			}
		}
	}
	return m
}

func qualified(t TableSchema) string {
	if t.Schema == "" {
		return t.Name
	}
	return t.Schema + "." + t.Name
}

var identPart = regexp.MustCompile(`^[A-Za-z0-9_ $#@-]+$`)

func quoteIdent(name string) (string, bool) {
	parts := strings.Split(name, ".")
	if len(parts) == 0 || len(parts) > 2 {
		return "", false
	}
	quoted := make([]string, 0, len(parts))
	for _, p := range parts {
		p = strings.TrimSpace(strings.Trim(p, "[]"))
		if p == "" || !identPart.MatchString(p) || strings.ContainsAny(p, "[];'\"") {
			return "", false
		}
		quoted = append(quoted, "["+p+"]")
	}
	return strings.Join(quoted, "."), true
}

func mappingRecognized(m Mapping) bool {
	return (m.ClientTable != "" && (m.ClientNameColumn != "" || m.ClientIDColumn != "")) ||
		(m.SessionTable != "" && m.SessionClientColumn != "" && m.SessionStartColumn != "")
}

func sortedTables(tables []TableSchema) []TableSchema {
	out := append([]TableSchema(nil), tables...)
	sort.Slice(out, func(i, j int) bool { return qualified(out[i]) < qualified(out[j]) })
	return out
}

func databaseScore(name string) int {
	n := normalizeName(name)
	score := 0
	for _, w := range []string{"smartbilling", "smart", "billing", "warnet", "gwarnet", "taiga", "counter", "internetcafe"} {
		if strings.Contains(n, w) {
			score += 10
		}
	}
	return score
}
