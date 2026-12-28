package main

import (
	"flag"
	"fmt"
	"log"
	"os"

	"github.com/Clover-cmd/Otozuku/bridge/internal/bridge"
)

func main() {
	port := flag.Int("port", 8765, "port API lokal")
	simulate := flag.Bool("simulate", false, "mode simulasi eksplisit untuk pengujian")
	noBrowser := flag.Bool("no-browser", false, "jangan buka halaman lokal")
	flag.Parse()

	app, err := bridge.New(bridge.Options{Port: *port, Simulate: *simulate, OpenBrowser: !*noBrowser})
	if err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(1)
	}
	if err := app.Run(); err != nil {
		log.Fatal(err)
	}
}
