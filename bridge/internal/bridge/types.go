package bridge

import "time"

const Version = "2.3.0"

type Options struct {
	Port        int
	Simulate    bool
	OpenBrowser bool
	ConfigDir   string
}

type Mapping struct {
	ClientTable       string `json:"clientTable,omitempty"`
	ClientIDColumn    string `json:"clientIdColumn,omitempty"`
	ClientNameColumn  string `json:"clientNameColumn,omitempty"`
	ClientIPColumn    string `json:"clientIpColumn,omitempty"`
	ClientStateColumn string `json:"clientStateColumn,omitempty"`

	SessionTable         string `json:"sessionTable,omitempty"`
	SessionClientColumn  string `json:"sessionClientColumn,omitempty"`
	SessionStartColumn   string `json:"sessionStartColumn,omitempty"`
	SessionEndColumn     string `json:"sessionEndColumn,omitempty"`
	SessionPackageColumn string `json:"sessionPackageColumn,omitempty"`
	SessionAmountColumn  string `json:"sessionAmountColumn,omitempty"`
	SessionStateColumn   string `json:"sessionStateColumn,omitempty"`

	TransactionTable        string `json:"transactionTable,omitempty"`
	TransactionDateColumn   string `json:"transactionDateColumn,omitempty"`
	TransactionAmountColumn string `json:"transactionAmountColumn,omitempty"`
}

type Device struct {
	ID        string    `json:"id"`
	Name      string    `json:"name"`
	TokenHash string    `json:"tokenHash"`
	CreatedAt time.Time `json:"createdAt"`
	LastSeen  time.Time `json:"lastSeen,omitempty"`
}

type Config struct {
	BridgeID          string   `json:"bridgeId"`
	Name              string   `json:"name"`
	Port              int      `json:"port"`
	SQLHost           string   `json:"sqlHost,omitempty"`
	SQLPort           int      `json:"sqlPort,omitempty"`
	SQLInstance       string   `json:"sqlInstance,omitempty"`
	Database          string   `json:"database,omitempty"`
	SQLUser           string   `json:"sqlUser,omitempty"`
	EncryptedPassword string   `json:"encryptedPassword,omitempty"`
	Mapping           Mapping  `json:"mapping"`
	Devices           []Device `json:"devices,omitempty"`
	AutoStart         bool     `json:"autoStart,omitempty"`
	RelayURL          string   `json:"relayUrl,omitempty"`
	RelayAnonKey      string   `json:"relayAnonKey,omitempty"`
	RelaySecretEnc    string   `json:"relaySecretEnc,omitempty"`
	// CommandsVerified hanya boleh true setelah koneksi dan skema Smart
	// Billing diverifikasi manual di PC kasir. Default false = terkunci.
	CommandsVerified bool `json:"commandsVerified,omitempty"`
}

type PCStatus struct {
	ID               string `json:"id"`
	Name             string `json:"name"`
	IP               string `json:"ip,omitempty"`
	Status           string `json:"status"` // free, active, offline, unknown
	PackageName      string `json:"packageName,omitempty"`
	StartedAt        string `json:"startedAt,omitempty"`
	EndsAt           string `json:"endsAt,omitempty"`
	RemainingSeconds int64  `json:"remainingSeconds,omitempty"`
	Amount           int64  `json:"amount,omitempty"`
}

type Snapshot struct {
	BridgeVersion     string     `json:"bridgeVersion"`
	BridgeID          string     `json:"bridgeId"`
	BridgeName        string     `json:"bridgeName"`
	Source            string     `json:"source"` // smart_billing, simulation, diagnostic
	SmartBillingFound bool       `json:"smartBillingFound"`
	DatabaseStatus    string     `json:"databaseStatus"`
	SchemaRecognized  bool       `json:"schemaRecognized"`
	Diagnostic        string     `json:"diagnostic,omitempty"`
	PCs               []PCStatus `json:"pcs"`
	ActiveSessions    int        `json:"activeSessions"`
	TransactionsToday int        `json:"transactionsToday"`
	RevenueToday      int64      `json:"revenueToday"`
	Timestamp         string     `json:"timestamp"`
	ReadOnly          bool       `json:"readOnly"`
	CommandsEnabled   bool       `json:"commandsEnabled"`
	Health            []PCHealth      `json:"health,omitempty"`
	Internet          *InternetStatus `json:"internet,omitempty"`
}

type PCHealth struct {
	PCID          string  `json:"pcId"`
	Name          string  `json:"name"`
	Online        bool    `json:"online"`
	TemperatureC  float64 `json:"temperatureC"`
	RAMPercent    int     `json:"ramPercent"`
	StorageFreeGB float64 `json:"storageFreeGb"`
	DeviceNote    string  `json:"deviceNote,omitempty"`
	UptimeHours   float64 `json:"uptimeHours"`
	LastSeen      string  `json:"lastSeen,omitempty"`
}

type CommandRequest struct {
	Command  string `json:"command"` // start, extend, stop, move, lock
	PC       string `json:"pc"`
	Minutes  int    `json:"minutes,omitempty"`
	TargetPC string `json:"targetPc,omitempty"`
	Customer string `json:"customer,omitempty"`
}

type TableSchema struct {
	Schema  string   `json:"schema"`
	Name    string   `json:"name"`
	Columns []string `json:"columns"`
	Rows    int64    `json:"rows,omitempty"`
}

type Diagnostics struct {
	BridgeVersion string             `json:"bridgeVersion"`
	GeneratedAt   string             `json:"generatedAt"`
	Database      string             `json:"database,omitempty"`
	Status        string             `json:"status"`
	Mapping       Mapping            `json:"mapping"`
	Tables        []TableSchema      `json:"tables,omitempty"`
	Network       []NetworkCandidate `json:"network,omitempty"`
	SQLInstances  []SQLInstanceInfo  `json:"sqlInstances,omitempty"`
	SQLAttempts   []string           `json:"sqlAttempts,omitempty"`
	Notes         []string           `json:"notes,omitempty"`
}

type NetworkCandidate struct {
	IP        string `json:"ip"`
	Interface string `json:"interface"`
	Score     int    `json:"score"`
	Reason    string `json:"reason"`
}

type SQLInstanceInfo struct {
	Name         string `json:"name"`
	RegistryID   string `json:"registryId,omitempty"`
	ServiceName  string `json:"serviceName,omitempty"`
	ServiceState string `json:"serviceState,omitempty"`
	TCPEnabled   *bool  `json:"tcpEnabled,omitempty"`
	StaticPort   int    `json:"staticPort,omitempty"`
	DynamicPort  int    `json:"dynamicPort,omitempty"`
}

type Status struct {
	Running           bool               `json:"running"`
	Simulate          bool               `json:"simulate"`
	BridgeID          string             `json:"bridgeId"`
	Name              string             `json:"name"`
	Host              string             `json:"host"`
	Hosts             []NetworkCandidate `json:"hosts,omitempty"`
	SQLInstances      []SQLInstanceInfo  `json:"sqlInstances,omitempty"`
	Port              int                `json:"port"`
	PairingCode       string             `json:"pairingCode,omitempty"`
	PairingExpiresAt  string             `json:"pairingExpiresAt,omitempty"`
	SmartBillingFound bool               `json:"smartBillingFound"`
	DatabaseStatus    string             `json:"databaseStatus"`
	SchemaRecognized  bool               `json:"schemaRecognized"`
	Diagnostic        string             `json:"diagnostic,omitempty"`
	Devices           []Device           `json:"devices,omitempty"`
	Logs              []string           `json:"logs,omitempty"`
	AutoStart         bool               `json:"autoStart"`
	RelayConfigured   bool               `json:"relayConfigured"`
	RelayStatus       string             `json:"relayStatus,omitempty"`
}
