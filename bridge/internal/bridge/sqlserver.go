package bridge

import (
	"context"
	"database/sql"
	"fmt"
	"net"
	"net/url"
	"sort"
	"strconv"
	"strings"
	"time"

	_ "github.com/microsoft/go-mssqldb"
)

type sqlTarget struct {
	Host     string
	Port     int
	Instance string
}

func (a *App) sqlPassword() string {
	if a.config.EncryptedPassword == "" {
		return ""
	}
	plain, err := decryptSecret(a.config.EncryptedPassword)
	if err != nil {
		a.logf("Kredensial SQL tersimpan tidak dapat dibuka di perangkat ini")
		return ""
	}
	return plain
}

func (a *App) openSQL(ctx context.Context, target sqlTarget, database string) (*sql.DB, error) {
	host := target.Host
	if host == "" {
		host = "127.0.0.1"
	}
	port := target.Port
	if port == 0 && target.Instance == "" {
		port = 1433
	}
	// Named instance without a known port: omit the port so the driver
	// resolves it through SQL Browser instead of forcing 1433.
	hostPort := host
	if port != 0 {
		hostPort = net.JoinHostPort(host, strconv.Itoa(port))
	}
	u := &url.URL{Scheme: "sqlserver", Host: hostPort}
	q := url.Values{}
	q.Set("database", database)
	q.Set("connection timeout", "3")
	q.Set("dial timeout", "3")
	q.Set("encrypt", "disable")
	q.Set("app name", "WarnetKu Bridge read-only")
	if target.Instance != "" {
		q.Set("instance", target.Instance)
	}
	if a.config.SQLUser != "" {
		u.User = url.UserPassword(a.config.SQLUser, a.sqlPassword())
	}
	u.RawQuery = q.Encode()
	db, err := sql.Open("sqlserver", u.String())
	if err != nil {
		return nil, err
	}
	db.SetMaxOpenConns(2)
	db.SetConnMaxLifetime(time.Minute)
	pingCtx, cancel := context.WithTimeout(ctx, 4*time.Second)
	defer cancel()
	if err := db.PingContext(pingCtx); err != nil {
		db.Close()
		return nil, err
	}
	return db, nil
}

func sqlBrowserInstances(ctx context.Context) []sqlTarget {
	conn, err := net.DialTimeout("udp", "127.0.0.1:1434", 700*time.Millisecond)
	if err != nil {
		return nil
	}
	defer conn.Close()
	_ = conn.SetDeadline(time.Now().Add(900 * time.Millisecond))
	if _, err := conn.Write([]byte{0x02}); err != nil {
		return nil
	}
	buf := make([]byte, 8192)
	n, err := conn.Read(buf)
	if err != nil || n < 3 {
		return nil
	}
	text := string(buf[3:n])
	var out []sqlTarget
	for _, chunk := range strings.Split(text, ";;") {
		fields := strings.Split(chunk, ";")
		target := sqlTarget{Host: "127.0.0.1", Port: 1433}
		for i := 0; i+1 < len(fields); i += 2 {
			switch strings.ToLower(fields[i]) {
			case "instancename":
				target.Instance = fields[i+1]
			case "tcp":
				if p, err := strconv.Atoi(fields[i+1]); err == nil {
					target.Port = p
				}
			}
		}
		if target.Instance != "" || target.Port != 1433 {
			out = append(out, target)
		}
	}
	return out
}

func (a *App) discoverSQL(ctx context.Context) {
	a.mu.Lock()
	a.smartBillingFound = detectSmartBillingInstall()
	a.mu.Unlock()

	instances := discoverSQLInstances()
	a.mu.Lock()
	a.sqlInstances = instances
	a.sqlAttempts = nil
	a.mu.Unlock()
	if len(instances) > 0 {
		names := []string{}
		for _, in := range instances {
			desc := in.Name
			if in.ServiceState != "" {
				desc += " (" + in.ServiceState + ")"
			}
			if in.StaticPort != 0 {
				desc += " port " + strconv.Itoa(in.StaticPort)
			} else if in.DynamicPort != 0 {
				desc += " port dinamis " + strconv.Itoa(in.DynamicPort)
			}
			names = append(names, desc)
		}
		a.logf("Instance SQL Server terdeteksi: %s", strings.Join(names, ", "))
	}
	targets := []sqlTarget{}
	if a.config.SQLHost != "" || a.config.SQLPort != 0 || a.config.SQLInstance != "" {
		targets = append(targets, sqlTarget{Host: a.config.SQLHost, Port: a.config.SQLPort, Instance: a.config.SQLInstance})
	}
	targets = append(targets, sqlTargetsForInstances(instances, machineHostname())...)
	targets = append(targets, sqlBrowserInstances(ctx)...)
	targets = append(targets, defaultSQLTargets(machineHostname())...)
	seen := map[string]bool{}
	var lastErr error
	for _, target := range targets {
		key := fmt.Sprintf("%s:%d/%s", target.Host, target.Port, target.Instance)
		if seen[key] {
			continue
		}
		seen[key] = true
		db, err := a.openSQL(ctx, target, "master")
		if err != nil {
			lastErr = err
			attempt := fmt.Sprintf("%s:%d/%s — %s", target.Host, target.Port, target.Instance, classifySQLError(err))
			a.mu.Lock()
			a.sqlAttempts = append(a.sqlAttempts, attempt)
			a.mu.Unlock()
			a.logf("Coba SQL %s", attempt)
			continue
		}
		databases, err := listDatabases(ctx, db)
		db.Close()
		if err != nil {
			lastErr = err
			continue
		}
		sort.Slice(databases, func(i, j int) bool {
			if databaseScore(databases[i]) == databaseScore(databases[j]) {
				return databases[i] < databases[j]
			}
			return databaseScore(databases[i]) > databaseScore(databases[j])
		})
		if a.config.Database != "" {
			databases = append([]string{a.config.Database}, databases...)
		}
		for _, database := range databases {
			if isSystemDatabase(database) {
				continue
			}
			candidate, err := a.openSQL(ctx, target, database)
			if err != nil {
				lastErr = err
				continue
			}
			tables, err := listSchema(ctx, candidate)
			if err != nil {
				candidate.Close()
				lastErr = err
				continue
			}
			mapping := detectMapping(tables, a.config.Mapping)
			a.mu.Lock()
			if a.db != nil {
				a.db.Close()
			}
			a.db = candidate
			a.sqlTarget = target
			a.database = database
			a.tables = sortedTables(tables)
			a.mapping = mapping
			a.schemaRecognized = mappingRecognized(mapping)
			a.databaseStatus = "Terhubung read-only ke SQL Server"
			if a.schemaRecognized {
				a.diagnostic = "Skema dikenali otomatis. Verifikasi status PC di Warnet Jemi."
			} else {
				a.diagnostic = "Database ditemukan, tetapi skema Smart Billing belum dikenali. Ekspor diagnostik metadata untuk pemetaan."
			}
			a.config.SQLHost = target.Host
			a.config.SQLPort = target.Port
			a.config.SQLInstance = target.Instance
			a.config.Database = database
			_ = a.saveConfigLocked()
			a.mu.Unlock()
			a.logf("SQL Server ditemukan, database %s, skema dikenali=%v", database, mappingRecognized(mapping))
			return
		}
	}
	a.mu.Lock()
	a.databaseStatus = "SQL Server Smart Billing belum ditemukan"
	a.schemaRecognized = false
	a.diagnostic = sqlDiagnostic(instances, a.smartBillingFound)
	a.mu.Unlock()
	if lastErr != nil {
		a.logf("Discovery SQL belum berhasil: %v", lastErr)
	}
}

func isSystemDatabase(name string) bool {
	switch strings.ToLower(name) {
	case "master", "model", "msdb", "tempdb":
		return true
	default:
		return false
	}
}

func listDatabases(ctx context.Context, db *sql.DB) ([]string, error) {
	ctx, cancel := context.WithTimeout(ctx, 5*time.Second)
	defer cancel()
	rows, err := db.QueryContext(ctx, "SELECT [name] FROM sys.databases WHERE state = 0 ORDER BY [name]")
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []string
	for rows.Next() {
		var name string
		if err := rows.Scan(&name); err == nil {
			out = append(out, name)
		}
	}
	return out, rows.Err()
}

func listSchema(ctx context.Context, db *sql.DB) ([]TableSchema, error) {
	ctx, cancel := context.WithTimeout(ctx, 8*time.Second)
	defer cancel()
	rows, err := db.QueryContext(ctx, `
SELECT TABLE_SCHEMA, TABLE_NAME, COLUMN_NAME
FROM INFORMATION_SCHEMA.COLUMNS
WHERE TABLE_SCHEMA NOT IN ('sys','INFORMATION_SCHEMA')
ORDER BY TABLE_SCHEMA, TABLE_NAME, ORDINAL_POSITION`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	index := map[string]int{}
	var tables []TableSchema
	for rows.Next() {
		var schema, table, column string
		if err := rows.Scan(&schema, &table, &column); err != nil {
			return nil, err
		}
		key := schema + "." + table
		if pos, ok := index[key]; ok {
			tables[pos].Columns = append(tables[pos].Columns, column)
		} else {
			index[key] = len(tables)
			tables = append(tables, TableSchema{Schema: schema, Name: table, Columns: []string{column}})
		}
	}
	return tables, rows.Err()
}

func selectExpr(column, alias string) string {
	if column == "" {
		return "NULL AS [" + alias + "]"
	}
	quoted, ok := quoteIdent(column)
	if !ok {
		return "NULL AS [" + alias + "]"
	}
	return quoted + " AS [" + alias + "]"
}

func valueString(v any) string {
	if v == nil {
		return ""
	}
	switch x := v.(type) {
	case []byte:
		return string(x)
	case time.Time:
		return x.Format(time.RFC3339)
	default:
		return strings.TrimSpace(fmt.Sprint(x))
	}
}

func valueTime(v any) time.Time {
	switch x := v.(type) {
	case time.Time:
		return x
	case []byte:
		return parseTime(string(x))
	case string:
		return parseTime(x)
	default:
		return time.Time{}
	}
}

func parseTime(s string) time.Time {
	s = strings.TrimSpace(s)
	for _, layout := range []string{time.RFC3339, "2006-01-02 15:04:05.9999999", "2006-01-02 15:04:05", "2006-01-02T15:04:05", "02/01/2006 15:04:05", "01/02/2006 15:04:05"} {
		if t, err := time.ParseInLocation(layout, s, time.Local); err == nil {
			return t
		}
	}
	return time.Time{}
}

func valueInt(v any) int64 {
	switch x := v.(type) {
	case int64:
		return x
	case int32:
		return int64(x)
	case float64:
		return int64(x)
	case []byte:
		return valueInt(string(x))
	case string:
		clean := strings.NewReplacer("Rp", "", ".", "", ",", "", " ", "").Replace(x)
		n, _ := strconv.ParseInt(clean, 10, 64)
		return n
	default:
		return 0
	}
}

func (a *App) sqlSnapshot(ctx context.Context) (Snapshot, error) {
	a.mu.Lock()
	db := a.db
	mapping := a.mapping
	database := a.database
	found := a.smartBillingFound
	status := a.databaseStatus
	recognized := a.schemaRecognized
	diagnostic := a.diagnostic
	a.mu.Unlock()

	snap := Snapshot{
		BridgeVersion: Version, BridgeID: a.config.BridgeID, BridgeName: a.config.Name,
		Source: "diagnostic", SmartBillingFound: found, DatabaseStatus: status,
		SchemaRecognized: recognized, Diagnostic: diagnostic, PCs: defaultPCs(),
		Timestamp: time.Now().Format(time.RFC3339), ReadOnly: true,
	}
	if db == nil {
		return snap, nil
	}
	snap.Source = "smart_billing"
	_ = database

	pcByKey := map[string]int{}
	for i, pc := range snap.PCs {
		pcByKey[normalizeName(pc.Name)] = i
		pcByKey[strconv.Itoa(i+1)] = i
	}

	if mapping.ClientTable != "" {
		if table, ok := quoteIdent(mapping.ClientTable); ok {
			query := "SELECT TOP (100) " + strings.Join([]string{
				selectExpr(mapping.ClientIDColumn, "id"),
				selectExpr(mapping.ClientNameColumn, "name"),
				selectExpr(mapping.ClientIPColumn, "ip"),
				selectExpr(mapping.ClientStateColumn, "state"),
			}, ", ") + " FROM " + table
			rows, err := queryReadOnly(ctx, db, query)
			if err == nil {
				for rows.Next() {
					var id, name, ip, state any
					if rows.Scan(&id, &name, &ip, &state) == nil {
						idx := findPCIndex(pcByKey, valueString(name), valueString(id), len(snap.PCs))
						if idx >= len(snap.PCs) {
							snap.PCs = append(snap.PCs, PCStatus{ID: valueString(id), Name: firstNonEmpty(valueString(name), fmt.Sprintf("PC %d", idx+1)), Status: "unknown"})
							pcByKey[normalizeName(snap.PCs[idx].Name)] = idx
						}
						if valueString(id) != "" {
							snap.PCs[idx].ID = valueString(id)
							pcByKey[normalizeName(valueString(id))] = idx
						}
						if valueString(name) != "" {
							snap.PCs[idx].Name = valueString(name)
							pcByKey[normalizeName(valueString(name))] = idx
						}
						snap.PCs[idx].IP = valueString(ip)
						snap.PCs[idx].Status = normalizePCState(valueString(state))
					}
				}
				rows.Close()
			}
		}
	}

	if mapping.SessionTable != "" && mapping.SessionClientColumn != "" && mapping.SessionStartColumn != "" {
		if table, ok := quoteIdent(mapping.SessionTable); ok {
			orderCol, _ := quoteIdent(mapping.SessionStartColumn)
			query := "SELECT TOP (200) " + strings.Join([]string{
				selectExpr(mapping.SessionClientColumn, "client"),
				selectExpr(mapping.SessionStartColumn, "started"),
				selectExpr(mapping.SessionEndColumn, "ended"),
				selectExpr(mapping.SessionPackageColumn, "package"),
				selectExpr(mapping.SessionAmountColumn, "amount"),
				selectExpr(mapping.SessionStateColumn, "state"),
			}, ", ") + " FROM " + table + " ORDER BY " + orderCol + " DESC"
			rows, err := queryReadOnly(ctx, db, query)
			if err == nil {
				seen := map[int]bool{}
				for rows.Next() {
					var client, started, ended, pkg, amount, state any
					if rows.Scan(&client, &started, &ended, &pkg, &amount, &state) != nil {
						continue
					}
					idx := findPCIndex(pcByKey, valueString(client), valueString(client), len(snap.PCs))
					if idx >= len(snap.PCs) || seen[idx] {
						continue
					}
					start := valueTime(started)
					end := valueTime(ended)
					active := isActiveSession(valueString(state), start, end)
					if !active {
						continue
					}
					seen[idx] = true
					snap.PCs[idx].Status = "active"
					snap.PCs[idx].PackageName = valueString(pkg)
					snap.PCs[idx].Amount = valueInt(amount)
					if !start.IsZero() {
						snap.PCs[idx].StartedAt = start.Format(time.RFC3339)
					}
					if !end.IsZero() {
						snap.PCs[idx].EndsAt = end.Format(time.RFC3339)
						snap.PCs[idx].RemainingSeconds = int64(time.Until(end).Seconds())
						if snap.PCs[idx].RemainingSeconds < 0 {
							snap.PCs[idx].RemainingSeconds = 0
						}
					}
				}
				rows.Close()
			}
		}
	}

	if mapping.TransactionTable != "" && mapping.TransactionDateColumn != "" && mapping.TransactionAmountColumn != "" {
		if table, ok := quoteIdent(mapping.TransactionTable); ok {
			dateCol, _ := quoteIdent(mapping.TransactionDateColumn)
			amountCol, _ := quoteIdent(mapping.TransactionAmountColumn)
			query := "SELECT COUNT_BIG(1), COALESCE(SUM(TRY_CONVERT(decimal(19,2), " + amountCol + ")), 0) FROM " + table +
				" WHERE TRY_CONVERT(datetime2, " + dateCol + ") >= CONVERT(date, GETDATE())" +
				" AND TRY_CONVERT(datetime2, " + dateCol + ") < DATEADD(day, 1, CONVERT(date, GETDATE()))"
			var count int64
			var revenue float64
			qctx, cancel := context.WithTimeout(ctx, 5*time.Second)
			err := db.QueryRowContext(qctx, query).Scan(&count, &revenue)
			cancel()
			if err == nil {
				snap.TransactionsToday = int(count)
				snap.RevenueToday = int64(revenue)
			}
		}
	}
	for _, pc := range snap.PCs {
		if pc.Status == "active" {
			snap.ActiveSessions++
		}
	}
	return snap, nil
}

func queryReadOnly(ctx context.Context, db *sql.DB, query string) (*sql.Rows, error) {
	if !strings.HasPrefix(strings.ToUpper(strings.TrimSpace(query)), "SELECT ") {
		return nil, fmt.Errorf("query bukan SELECT")
	}
	qctx, cancel := context.WithTimeout(ctx, 5*time.Second)
	defer cancel()
	return db.QueryContext(qctx, query)
}

func defaultPCs() []PCStatus {
	pcs := make([]PCStatus, 7)
	for i := range pcs {
		pcs[i] = PCStatus{ID: strconv.Itoa(i + 1), Name: fmt.Sprintf("PC %d", i+1), Status: "unknown"}
	}
	return pcs
}

func findPCIndex(index map[string]int, name, id string, count int) int {
	for _, key := range []string{normalizeName(name), normalizeName(id)} {
		if idx, ok := index[key]; ok {
			return idx
		}
	}
	for _, value := range []string{name, id} {
		digits := ""
		for _, r := range value {
			if r >= '0' && r <= '9' {
				digits += string(r)
			}
		}
		if n, err := strconv.Atoi(digits); err == nil && n >= 1 && n <= 100 {
			return n - 1
		}
	}
	return count
}

func normalizePCState(state string) string {
	s := strings.ToLower(strings.TrimSpace(state))
	switch {
	case containsAny(s, "active", "aktif", "used", "terpakai", "online", "login", "1", "true"):
		return "active"
	case containsAny(s, "free", "kosong", "idle", "available", "0", "false"):
		return "free"
	case containsAny(s, "offline", "disconnect", "mati"):
		return "offline"
	default:
		return "unknown"
	}
}

func isActiveSession(state string, start, end time.Time) bool {
	s := strings.ToLower(strings.TrimSpace(state))
	if containsAny(s, "done", "selesai", "finish", "closed", "logout", "inactive", "0", "false") {
		return false
	}
	if containsAny(s, "active", "aktif", "running", "login", "1", "true") {
		return true
	}
	if !end.IsZero() {
		return time.Now().Before(end.Add(2 * time.Minute))
	}
	return !start.IsZero() && time.Since(start) < 24*time.Hour
}

func firstNonEmpty(values ...string) string {
	for _, v := range values {
		if strings.TrimSpace(v) != "" {
			return v
		}
	}
	return ""
}
